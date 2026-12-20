package com.mihomo.gateway.ui.connections

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mihomo.gateway.core.NeighborInfo
import com.mihomo.gateway.core.NeighborResolver
import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.config.ConfigCommit
import com.mihomo.gateway.data.config.ConfigCoordinator
import com.mihomo.gateway.data.repo.RuleRepository
import com.mihomo.gateway.data.store.DeviceHistoryStore
import com.mihomo.gateway.data.store.PersistedDevice
import com.mihomo.gateway.data.store.SettingsStore
import com.mihomo.gateway.di.AppContainer
import com.mihomo.gateway.model.ConnectionInfo
import com.mihomo.gateway.model.ProxyNames
import com.mihomo.gateway.model.RuleKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val MAX_DEVICES = 200

data class DeviceSeen(
    val ip: String,
    val label: String,
    val lastSeen: Long,
    val traffic: Long,
    val mac: String = ""
)

data class ConnectionsUiState(
    val connections: List<ConnectionInfo> = emptyList(),
    val error: String? = null,
    val loaded: Boolean = false
)

enum class QuickRuleAction { DIRECT, PROXY, REJECT }

class ConnectionsViewModel(
    private val api: MihomoApi = AppContainer.api,
    private val neighbors: NeighborResolver = AppContainer.neighbors,
    private val settings: SettingsStore = AppContainer.settings,
    private val historyStore: DeviceHistoryStore = AppContainer.deviceHistory,
    private val rules: RuleRepository = AppContainer.rules,
    private val configCoordinator: ConfigCoordinator = AppContainer.configCoordinator
) : ViewModel() {

    private var lastAutoCleanAt = 0L
    private var lastHistoryPersistAt = 0L

    private val _state = MutableStateFlow(ConnectionsUiState())
    val state: StateFlow<ConnectionsUiState> = _state.asStateFlow()

    private val _neighbors = MutableStateFlow<Map<String, NeighborInfo>>(emptyMap())
    val neighborMap: StateFlow<Map<String, NeighborInfo>> = _neighbors.asStateFlow()

    private val _aliases = MutableStateFlow<Map<String, String>>(emptyMap())

    private val _deviceHistory = MutableStateFlow<Map<String, DeviceSeen>>(emptyMap())
    val deviceHistory: StateFlow<Map<String, DeviceSeen>> = _deviceHistory.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        _aliases.value = runCatching { historyStore.loadAliases() }.getOrDefault(emptyMap())
        _deviceHistory.value = runCatching {
            historyStore.loadDevices().associate { d ->
                d.ip to DeviceSeen(
                    ip = d.ip,
                    label = d.label.ifBlank { d.ip },
                    lastSeen = d.lastSeen,
                    traffic = d.traffic,
                    mac = d.mac
                )
            }
        }.getOrDefault(emptyMap())
    }

    fun clearMessage() {
        _message.value = null
    }

    fun aliasOf(device: DeviceSeen): String = _aliases.value[aliasKey(device)].orEmpty()

    fun setAlias(device: DeviceSeen, alias: String) {
        val trimmed = alias.trim()
        val key = aliasKey(device)
        val ipKey = "ip:${device.ip}"
        val map = _aliases.value.toMutableMap()
        if (trimmed.isBlank()) {
            map.remove(key)
            map.remove(ipKey)
        } else {
            map[key] = trimmed
            if (key != ipKey) map.remove(ipKey)
        }
        _aliases.value = map
        runCatching { historyStore.saveAliases(map) }
        _deviceHistory.update { old ->
            old.mapValues { (ip, item) ->
                if (ip == device.ip || (device.mac.isNotBlank() && item.mac.equals(device.mac, true))) {
                    item.copy(label = labelFor(ip, item.mac.ifBlank { device.mac }))
                } else {
                    item
                }
            }
        }
        persistHistory(_deviceHistory.value)
    }

    /** 从当前连接直接生成一条快捷规则并应用。 */
    fun addQuickRule(host: String, action: QuickRuleAction) {
        viewModelScope.launch {
            val raw = host.trim().lowercase()
            if (raw.isBlank()) return@launch
            val target = when (action) {
                QuickRuleAction.DIRECT -> "DIRECT"
                QuickRuleAction.REJECT -> "REJECT"
                QuickRuleAction.PROXY -> resolveDefaultProxyGroup() ?: run {
                    _message.value = "未找到可用代理组，请先在代理页确认订阅已加载"
                    return@launch
                }
            }
            val (kind, value) = when {
                raw.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")) -> RuleKind.IP_CIDR to "$raw/32"
                raw.contains(':') -> RuleKind.IP_CIDR6 to "$raw/128"
                else -> RuleKind.DOMAIN_SUFFIX to raw.removePrefix(".")
            }
            val added = rules.add(kind, value, target, kind.needsNoResolve)
            if (added.isFailure) {
                _message.value = "添加规则失败: ${added.exceptionOrNull()?.message}"
                return@launch
            }
            val applied = configCoordinator.apply("快捷规则")
            _message.value = applied.fold(
                onSuccess = { commit ->
                    when (commit) {
                        ConfigCommit.Unchanged -> "规则已存在或配置无变化：$value → $target"
                        is ConfigCommit.Applied ->
                            if (commit.reloaded) "已添加规则：$value → $target"
                            else "已添加规则（网关启动后生效）：$value → $target"
                    }
                },
                onFailure = { "规则已保存，但应用失败: ${it.message}" }
            )
        }
    }

    private suspend fun resolveDefaultProxyGroup(): String? {
        val proxies = api.proxies().getOrNull() ?: return null
        val groups = proxies.filter {
            it.isGroup && !it.now.isNullOrBlank() &&
                !it.name.startsWith("__dev_") && !it.name.startsWith("__dom_") &&
                it.name != "GLOBAL"
        }
        val nested = groups.flatMap { it.all }.toSet()
        val topLevel = groups.filter { it.name !in nested }
        val start = topLevel.firstOrNull { !ProxyNames.isInfoNode(it.now.orEmpty()) }
            ?: topLevel.firstOrNull()
            ?: groups.firstOrNull { it.name == "自动选择" }
            ?: groups.firstOrNull()
        return start?.name?.takeUnless { it.equals("DIRECT", true) || it.equals("REJECT", true) }
    }

    /** 自动清理配置：开关 + 触发阈值（连接数）。 */
    val autoCleanConfig: StateFlow<Pair<Boolean, Int>> = settings.settings
        .map { it.autoCleanIdle to it.autoCleanThreshold }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false to 800)

    fun setAutoClean(enabled: Boolean, threshold: Int) {
        viewModelScope.launch {
            settings.update {
                it.copy(
                    autoCleanIdle = enabled,
                    autoCleanThreshold = threshold.coerceIn(200, 10_000)
                )
            }
        }
    }

    private var pollJob: Job? = null

    fun startPolling() {
        if (pollJob != null) return
        pollJob = viewModelScope.launch {
            var tick = 0
            var backoff = 2_000L
            while (isActive) {
                val result = api.connections()
                var ok = false
                result.onSuccess { list ->
                    ok = true
                    val annotated = AppContainer.connectionActivity.annotate(list)
                    _state.value = ConnectionsUiState(connections = annotated, loaded = true)
                    updateHistory(annotated)
                    runCatching { maybeAutoClean(annotated) }
                }.onFailure {
                    _state.value = _state.value.copy(error = it.message, loaded = true)
                }

                if (tick % 10 == 0) {
                    runCatching { neighbors.resolve() }.onSuccess { map ->
                        _neighbors.value = map
                        relabelHistory()
                    }
                }
                tick++
                backoff = if (ok) 2_000L else (backoff * 2).coerceAtMost(30_000L)
                delay(backoff)
            }
        }
    }

    fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    fun close(id: String) {
        viewModelScope.launch { api.closeConnection(id) }
    }

    fun closeAll() {
        viewModelScope.launch { api.closeAllConnections() }
    }

    /** 当前可清理的空闲连接（供确认弹窗展示数量）；按设备过滤时只统计该设备。 */
    fun cleanCandidates(sourceIP: String? = null): List<ConnectionInfo> =
        AppContainer.connectionActivity.cleanCandidates(_state.value.connections)
            .filter { sourceIP == null || it.sourceIP == sourceIP }

    /** 手动清理：关闭空闲超过 10 分钟且零流量的连接。 */
    fun cleanIdle(sourceIP: String? = null) {
        viewModelScope.launch {
            val candidates = cleanCandidates(sourceIP)
            if (candidates.isEmpty()) return@launch
            candidates.forEach { api.closeConnection(it.id) }
            api.connections().onSuccess { list ->
                _state.value = ConnectionsUiState(
                    connections = AppContainer.connectionActivity.annotate(list),
                    loaded = true
                )
            }
        }
    }

    /** 自动清理：仅在设置开启且连接数超过阈值时，关闭空闲超过 30 分钟且零流量的连接。 */
    private suspend fun maybeAutoClean(list: List<ConnectionInfo>) {
        val cfg = runCatching { settings.settings.first() }.getOrNull() ?: return
        if (!cfg.autoCleanIdle || list.size <= cfg.autoCleanThreshold) return
        val now = System.currentTimeMillis()
        if (now - lastAutoCleanAt < 60_000L) return
        val candidates = AppContainer.connectionActivity.autoCleanCandidates(list)
        if (candidates.isEmpty()) return
        lastAutoCleanAt = now
        candidates.forEach { api.closeConnection(it.id) }
    }

    private fun deviceKey(mac: String, ip: String): String =
        if (mac.isNotBlank()) "mac:${mac.lowercase()}" else "ip:$ip"

    private fun aliasKey(device: DeviceSeen): String =
        deviceKey(device.mac.ifBlank { _neighbors.value[device.ip]?.mac.orEmpty() }, device.ip)

    private fun labelFor(ip: String, mac: String? = null): String {
        val info = _neighbors.value[ip]
        val resolvedMac = (mac ?: info?.mac).orEmpty()
        val alias = _aliases.value[deviceKey(resolvedMac, ip)]
            ?: _aliases.value["ip:$ip"]
        if (!alias.isNullOrBlank()) return alias
        return info?.hostname?.takeIf { it.isNotBlank() } ?: ip
    }

    private fun updateHistory(list: List<ConnectionInfo>) {
        val now = System.currentTimeMillis()
        val totals = list.groupBy { it.sourceIP }
            .mapValues { entry -> entry.value.sumOf { it.upload + it.download } }
        _deviceHistory.update { old ->
            val next = old.toMutableMap()
            totals.forEach { (ip, traffic) ->
                val previous = next[ip]
                val mac = _neighbors.value[ip]?.mac?.takeIf { it.isNotBlank() }
                    ?: previous?.mac.orEmpty()
                next[ip] = DeviceSeen(
                    ip = ip,
                    label = labelFor(ip, mac.ifBlank { null }),
                    lastSeen = now,
                    traffic = maxOf(previous?.traffic ?: 0L, traffic),
                    mac = mac
                )
            }
            val relabeled = next.mapValues { (ip, device) ->
                device.copy(label = labelFor(ip, device.mac.ifBlank { null }))
            }.entries
                .sortedByDescending { it.value.lastSeen }
                .take(MAX_DEVICES)
                .associate { it.key to it.value }
            if (now - lastHistoryPersistAt >= 10_000L) {
                lastHistoryPersistAt = now
                persistHistory(relabeled)
            }
            relabeled
        }
    }

    private fun relabelHistory() {
        _deviceHistory.update { old ->
            old.mapValues { (ip, device) ->
                device.copy(label = labelFor(ip, device.mac.ifBlank { null }))
            }
        }
    }

    private fun persistHistory(map: Map<String, DeviceSeen> = _deviceHistory.value) {
        runCatching {
            historyStore.saveDevices(
                map.values.map {
                    PersistedDevice(it.ip, it.mac, it.label, it.lastSeen, it.traffic)
                }
            )
        }
    }
}
