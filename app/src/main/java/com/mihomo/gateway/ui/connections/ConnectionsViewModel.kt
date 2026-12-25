package com.mihomo.gateway.ui.connections

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mihomo.gateway.core.NeighborInfo
import com.mihomo.gateway.core.NeighborResolver
import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.config.ConfigCommit
import com.mihomo.gateway.data.config.ConfigCoordinator
import com.mihomo.gateway.data.policy.DevicePolicyRepository
import com.mihomo.gateway.data.policy.PolicySourceResolver
import com.mihomo.gateway.data.repo.RuleRepository
import com.mihomo.gateway.data.store.DeviceHistoryStore
import com.mihomo.gateway.data.store.PersistedDevice
import com.mihomo.gateway.data.store.SettingsStore
import com.mihomo.gateway.di.AppContainer
import com.mihomo.gateway.model.ConnectionInfo
import com.mihomo.gateway.model.DevicePolicy
import com.mihomo.gateway.model.DevicePolicyCodec
import com.mihomo.gateway.model.DeviceRoutingMode
import com.mihomo.gateway.model.DomainPolicyCodec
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
    private val configCoordinator: ConfigCoordinator = AppContainer.configCoordinator,
    private val devicePolicies: DevicePolicyRepository = AppContainer.devicePolicies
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

    /** 当前启用的直连设备 MAC 集合，用于连接页显示「取消直连」入口。 */
    val directMacs: StateFlow<Set<String>> = devicePolicies.policies
        .map { list ->
            list.filter { it.enabled && it.mode == DeviceRoutingMode.DIRECT }
                .map { it.mac.lowercase() }
                .toSet()
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    init {
        _aliases.value = runCatching { historyStore.loadAliases() }.getOrDefault(emptyMap())
        _deviceHistory.value = runCatching {
            historyStore.loadDevices()
                .filter { it.ip.isNotBlank() }
                .associate { d ->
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

    /** 将当前客户端设备写入设备策略并设为「直连」（适合 SSH、局域网管理、本机服务等场景）。 */
    fun makeDeviceDirect(ip: String, mac: String) {
        val cleanMac = mac.trim().lowercase()
        if (!cleanMac.matches(Regex("^([0-9a-f]{2}:){5}[0-9a-f]{2}$"))) {
            _message.value = "未获取到设备 MAC，无法设为直连设备"
            return
        }
        viewModelScope.launch {
            val label = _deviceHistory.value[ip]?.label?.takeIf { it.isNotBlank() && it != ip } ?: ip
            val current = runCatching { settings.settings.first().devicePolicies }.getOrDefault("")
            val existing = DevicePolicyCodec.decode(current)
                .firstOrNull { it.mac.equals(cleanMac, true) }
            if (existing?.mode == DeviceRoutingMode.DIRECT && existing.enabled) {
                _message.value = "${existing.label.ifBlank { label }} 已是直连设备"
                return@launch
            }
            val policy = existing?.copy(
                mode = DeviceRoutingMode.DIRECT,
                enabled = true,
                label = existing.label.ifBlank { label }
            ) ?: DevicePolicy(
                id = java.util.UUID.randomUUID().toString(),
                mac = cleanMac,
                label = label,
                mode = DeviceRoutingMode.DIRECT,
                enabled = true
            )
            val saved = devicePolicies.save(policy)
            if (saved.isFailure) {
                _message.value = "保存直连设备失败: ${saved.exceptionOrNull()?.message}"
                return@launch
            }
            val applied = configCoordinator.apply("设备直连")
            _message.value = applied.fold(
                onSuccess = { commit ->
                    when (commit) {
                        ConfigCommit.Unchanged -> "${policy.label} 直连策略无变化"
                        is ConfigCommit.Applied ->
                            if (commit.reloaded) "已将 ${policy.label} 设为直连设备"
                            else "已将 ${policy.label} 设为直连设备（网关启动后生效）"
                    }
                },
                onFailure = { "直连策略已保存，但应用失败: ${it.message}" }
            )
            runCatching { refreshPolicySources() }
        }
    }

    /** 取消设备直连：保留原设备策略的节点条件，把模式恢复为规则模式。 */
    fun clearDeviceDirect(ip: String, mac: String) {
        val cleanMac = mac.trim().lowercase()
        if (!cleanMac.matches(Regex("^([0-9a-f]{2}:){5}[0-9a-f]{2}$"))) {
            _message.value = "未获取到设备 MAC，无法取消直连"
            return
        }
        viewModelScope.launch {
            val current = runCatching { settings.settings.first().devicePolicies }.getOrDefault("")
            val existing = DevicePolicyCodec.decode(current)
                .firstOrNull { it.mac.equals(cleanMac, true) }
            if (existing == null) {
                _message.value = "该设备没有设备策略记录"
                return@launch
            }
            if (existing.mode != DeviceRoutingMode.DIRECT) {
                _message.value = "${existing.label.ifBlank { ip }} 当前不是直连策略"
                return@launch
            }
            val policy = existing.copy(mode = DeviceRoutingMode.RULE, enabled = true)
            val saved = devicePolicies.save(policy)
            if (saved.isFailure) {
                _message.value = "恢复设备策略失败: ${saved.exceptionOrNull()?.message}"
                return@launch
            }
            val applied = configCoordinator.apply("取消设备直连")
            _message.value = applied.fold(
                onSuccess = { commit ->
                    when (commit) {
                        ConfigCommit.Unchanged -> "${policy.label.ifBlank { ip }} 已是规则模式"
                        is ConfigCommit.Applied ->
                            if (commit.reloaded) "已取消 ${policy.label.ifBlank { ip }} 直连，恢复规则模式"
                            else "已取消直连（网关启动后生效）"
                    }
                },
                onFailure = { "策略已保存，但应用失败: ${it.message}" }
            )
            runCatching { refreshPolicySources() }
        }
    }

    /** 根据源 MAC、设备策略和域名策略，为连接推断当前生效的策略来源。 */
    private suspend fun annotatePolicySource(list: List<ConnectionInfo>): List<ConnectionInfo> {
        val current = runCatching { settings.settings.first() }.getOrNull()
        val devicePolicies = current?.let { DevicePolicyCodec.decode(it.devicePolicies) }.orEmpty()
        val domainPolicies = current?.let { DomainPolicyCodec.decode(it.domainPolicies) }.orEmpty()
        val neighbors = _neighbors.value
        val history = _deviceHistory.value
        return list.map { conn ->
            if (conn.sourceIP.isBlank()) {
                return@map conn.copy(policySource = "未知来源")
            }
            val mac = neighbors[conn.sourceIP]?.mac?.takeIf { it.isNotBlank() }
                ?: history[conn.sourceIP]?.mac.orEmpty()
            val source = PolicySourceResolver.resolve(conn.host, mac, devicePolicies, domainPolicies)
            conn.copy(policySource = source.label)
        }
    }

    /** 邻居、策略变更后立即重新标注当前已有连接的策略来源，无需等待下一次轮询。 */
    private suspend fun refreshPolicySources() {
        val current = _state.value
        if (!current.loaded) return
        val refreshed = annotatePolicySource(current.connections)
        if (refreshed != current.connections) {
            _state.value = current.copy(connections = refreshed)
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
                    if (_neighbors.value.isEmpty()) {
                        runCatching { neighbors.resolve() }.onSuccess { map ->
                            _neighbors.value = map
                            relabelHistory()
                        }
                    }
                    val annotated = annotatePolicySource(
                        AppContainer.connectionActivity.annotate(list)
                    )
                    _state.value = ConnectionsUiState(connections = annotated, loaded = true)
                    updateHistory(annotated)
                    runCatching { maybeAutoClean(annotated) }
                }.onFailure {
                    _state.value = _state.value.copy(error = it.message, loaded = true)
                }

                if (tick % 10 == 0) {
                    val before = _neighbors.value
                    runCatching { neighbors.resolve() }.onSuccess { map ->
                        _neighbors.value = map
                        relabelHistory()
                        if (map != before) runCatching { refreshPolicySources() }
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
                    connections = annotatePolicySource(
                        AppContainer.connectionActivity.annotate(list)
                    ),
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
        // 内核偶发返回无 sourceIP 的内部连接（如本机 DNS），不能把它们记成一台空地址设备
        val totals = list.filter { it.sourceIP.isNotBlank() }
            .groupBy { it.sourceIP }
            .mapValues { entry -> entry.value.sumOf { it.upload + it.download } }
        _deviceHistory.update { old ->
            val next = old.toMutableMap()
            next.remove("")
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
