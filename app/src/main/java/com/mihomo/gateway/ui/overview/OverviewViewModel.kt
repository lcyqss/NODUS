package com.mihomo.gateway.ui.overview

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.policy.ProxyCatalog
import com.mihomo.gateway.data.repo.GatewayController
import com.mihomo.gateway.data.store.BranchSnapshotStore
import com.mihomo.gateway.data.store.SettingsStore
import com.mihomo.gateway.di.AppContainer
import com.mihomo.gateway.model.AppSettings
import com.mihomo.gateway.model.AppUpdateInfo
import com.mihomo.gateway.model.GatewayState
import com.mihomo.gateway.model.ProxyNames
import com.mihomo.gateway.model.SubscriptionCodec
import com.mihomo.gateway.model.Traffic
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class OverviewStats(
    val connections: Int = 0,
    val activeConnections: Int = 0,
    val idleConnections: Int = 0,
    val uploadTotal: Long = 0,
    val downloadTotal: Long = 0
)

enum class OverviewIssueTarget { NODES, RULES, SETTINGS }

data class OverviewIssue(
    val id: String,
    val title: String,
    val detail: String,
    val target: OverviewIssueTarget
)

class OverviewViewModel(
    private val gateway: GatewayController = AppContainer.gateway,
    private val api: MihomoApi = AppContainer.api,
    private val settings: SettingsStore = AppContainer.settings,
    private val branchSnapshots: BranchSnapshotStore = AppContainer.branchSnapshots
) : ViewModel() {

    val state: StateFlow<GatewayState> = gateway.state

    val appUpdate: StateFlow<AppUpdateInfo?> = AppContainer.appUpdates.available

    val appSettings: StateFlow<AppSettings> = settings.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private val _traffic = MutableStateFlow(Traffic(0, 0))
    val traffic: StateFlow<Traffic> = _traffic.asStateFlow()

    private val _upHistory = MutableStateFlow<List<Long>>(emptyList())
    val upHistory: StateFlow<List<Long>> = _upHistory.asStateFlow()

    private val _downHistory = MutableStateFlow<List<Long>>(emptyList())
    val downHistory: StateFlow<List<Long>> = _downHistory.asStateFlow()

    private val _memory = MutableStateFlow(0L)
    val memory: StateFlow<Long> = _memory.asStateFlow()

    private val _today = MutableStateFlow(Traffic(0, 0))
    val today: StateFlow<Traffic> = _today.asStateFlow()

    private var lastPersistAt = 0L

    private fun todayKey(): String =
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
            .format(java.util.Date())

    private var trackedDay: String = todayKey()

    private val _stats = MutableStateFlow(OverviewStats())
    val stats: StateFlow<OverviewStats> = _stats.asStateFlow()

    /** 页面是否在前台可见：隐藏时暂停 5 秒一次的连接列表轮询（响应体很大）。 */
    private var visible = false

    fun setVisible(value: Boolean) {
        if (visible == value) return
        visible = value
        if (value) {
            viewModelScope.launch {
                updateConnectionsStats()
                loadCurrentNode()
                refreshIssues()
            }
        }
    }

    private val _currentGroup = MutableStateFlow<String?>(null)
    val currentGroup: StateFlow<String?> = _currentGroup.asStateFlow()

    private val _currentNode = MutableStateFlow<String?>(null)
    val currentNode: StateFlow<String?> = _currentNode.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _runtimeMode = MutableStateFlow("rule")
    val runtimeMode: StateFlow<String> = _runtimeMode.asStateFlow()

    private val _modeBusy = MutableStateFlow(false)
    val modeBusy: StateFlow<Boolean> = _modeBusy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _issues = MutableStateFlow<List<OverviewIssue>>(emptyList())
    val issues: StateFlow<List<OverviewIssue>> = _issues.asStateFlow()

    fun clearMessage() {
        _message.value = null
    }

    fun setRuntimeMode(mode: String) {
        if (mode !in setOf("rule", "global", "direct")) return
        if (_modeBusy.value) return
        viewModelScope.launch {
            _modeBusy.value = true
            gateway.setRuntimeMode(mode)
                .onSuccess {
                    updateRuntimeMode(mode)
                    val label = when (mode) {
                        "global" -> "全局"
                        "direct" -> "直连"
                        else -> "规则"
                    }
                    val suffix = if (gateway.state.value.running) "" else "（网关未运行，启动后生效）"
                    _message.value = "运行模式: $label$suffix"
                }
                .onFailure { _message.value = "切换失败: ${it.message}" }
            _modeBusy.value = false
        }
    }

    init {
        viewModelScope.launch { gateway.refresh() }
        viewModelScope.launch {
            api.configs().onSuccess { updateRuntimeMode(it.mode) }
        }
        viewModelScope.launch {
            val s = settings.settings.first()
            _runtimeMode.value = s.runtimeMode
            trackedDay = todayKey()
            if (s.todayDate == trackedDay) {
                _today.value = Traffic(s.todayUp, s.todayDown)
            }
            refreshIssues()
        }
        viewModelScope.launch { loadCurrentNode() }
        viewModelScope.launch {
            api.trafficFlow().collectWithBackoff { traffic ->
                val day = todayKey()
                if (day != trackedDay) {
                    trackedDay = day
                    _today.value = Traffic(0, 0)
                }
                _traffic.value = traffic
                _upHistory.update { list -> (list + traffic.up).takeLast(60) }
                _downHistory.update { list -> (list + traffic.down).takeLast(60) }
                _today.update { current -> Traffic(current.up + traffic.up, current.down + traffic.down) }
                val now = System.currentTimeMillis()
                if (now - lastPersistAt >= 60_000L) {
                    lastPersistAt = now
                    val snapshot = _today.value
                    settings.update {
                        it.copy(
                            todayDate = trackedDay,
                            todayUp = snapshot.up,
                            todayDown = snapshot.down
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            api.memoryFlow().collectWithBackoff { _memory.value = it }
        }
        // 启动/重装核心后，内核可能晚于界面就绪：在前 30 秒内自动重试刷新
        viewModelScope.launch {
            repeat(10) {
                delay(3000)
                if (visible && !gateway.state.value.running) {
                    val desired = runCatching { settings.settings.first().desiredRunning }.getOrDefault(true)
                    if (desired) gateway.refresh()
                }
            }
        }
        viewModelScope.launch {
            while (isActive) {
                if (visible) {
                    updateConnectionsStats()
                    refreshIssues()
                }
                delay(5000)
            }
        }
    }

    /** 汇总订阅、Provider 与策略枝干问题，供首页问题中心展示。 */
    private suspend fun refreshIssues() {
        val current = runCatching { settings.settings.first() }.getOrNull() ?: return
        val profiles = SubscriptionCodec.decode(current.subscriptions)
        val list = mutableListOf<OverviewIssue>()
        val failedSubs = profiles.filter { it.lastError.isNotBlank() }
        if (failedSubs.isNotEmpty()) {
            list += OverviewIssue(
                id = "sub-update",
                title = "${failedSubs.size} 个订阅更新失败",
                detail = "${failedSubs.first().name}：${failedSubs.first().lastError.take(60)}",
                target = OverviewIssueTarget.NODES
            )
        }
        val providerFailed = profiles.filter { it.providerError.isNotBlank() }
        if (providerFailed.isNotEmpty()) {
            list += OverviewIssue(
                id = "provider",
                title = "${providerFailed.size} 个订阅的 Provider 缓存异常",
                detail = "${providerFailed.first().name}：${providerFailed.first().providerError.take(60)}",
                target = OverviewIssueTarget.NODES
            )
        }
        val now = System.currentTimeMillis()
        val snapshots = runCatching { branchSnapshots.all() }.getOrDefault(emptyList())
        val cooling = snapshots.filter { it.cooldownUntil > now }
        if (cooling.isNotEmpty()) {
            val first = cooling.first()
            val kind = if (first.branchId.startsWith("dev:")) "设备策略" else "域名策略"
            val title = when {
                cooling.all { it.branchId.startsWith("dev:") } -> "${cooling.size} 个设备策略处于冷却"
                cooling.all { it.branchId.startsWith("dom:") } -> "${cooling.size} 个域名策略处于冷却"
                else -> "${cooling.size} 个策略枝干处于冷却"
            }
            list += OverviewIssue(
                id = "branch-cooldown",
                title = title,
                detail = "${kind}刷新后仍无可用节点：${first.lastError.take(60)}",
                target = OverviewIssueTarget.RULES
            )
        }
        val pausedSources = profiles.count { !it.enabledAsNodeSource && it.id != current.templateId }
        if (pausedSources > 0) {
            list += OverviewIssue(
                id = "paused-source",
                title = "$pausedSources 个订阅已暂停节点池贡献",
                detail = "可在订阅管理恢复节点源或保持暂停",
                target = OverviewIssueTarget.NODES
            )
        }
        val hasValidFallback = current.fallbackSubId.isNotBlank() &&
            current.fallbackSubId != current.templateId &&
            profiles.any { it.id == current.fallbackSubId }
        if (current.autoFailover && profiles.isNotEmpty() && !hasValidFallback) {
            list += OverviewIssue(
                id = "failover-no-fallback",
                title = "自动故障切换已开启但未设置默认备用",
                detail = "请在订阅管理中将其它订阅设为默认备用，否则切换不会生效",
                target = OverviewIssueTarget.NODES
            )
        }
        _issues.value = list
    }

    private suspend fun updateConnectionsStats() {
        api.connections().onSuccess { list ->
            val annotated = AppContainer.connectionActivity.annotate(list)
            _stats.value = OverviewStats(
                connections = annotated.size,
                activeConnections = annotated.count { !it.inactive },
                idleConnections = annotated.count { it.inactive },
                uploadTotal = annotated.sumOf { it.upload },
                downloadTotal = annotated.sumOf { it.download }
            )
        }
    }

    fun toggle() {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            val running = gateway.state.value.running
            settings.update { it.copy(desiredRunning = !running) }
            if (running) gateway.stop() else gateway.start()
            _busy.value = false
            loadCurrentNode()
        }
    }

    fun refresh() {
        viewModelScope.launch {
            gateway.refresh()
            api.configs().onSuccess { updateRuntimeMode(it.mode) }
            loadCurrentNode()
        }
    }

    /** 从设置页切回首页时刷新运行模式，避免展示旧的 rule/global/direct。 */
    fun refreshRuntimeMode() {
        viewModelScope.launch {
            api.configs().onSuccess { updateRuntimeMode(it.mode) }
        }
    }

    private fun updateRuntimeMode(mode: String) {
        _runtimeMode.value = mode
        viewModelScope.launch {
            settings.update { if (it.runtimeMode == mode) it else it.copy(runtimeMode = mode) }
        }
    }

    private suspend fun <T> Flow<T>.collectWithBackoff(onValue: suspend (T) -> Unit) {
        var backoff = 2_000L
        while (currentCoroutineContext().isActive) {
            var received = false
            try {
                collect {
                    received = true
                    onValue(it)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // reconnect below
            }
            if (received) backoff = 2_000L
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(30_000L)
        }
    }

    private suspend fun loadCurrentNode() {
        api.proxies().onSuccess { nodes ->
                val byName = nodes.associateBy { it.name }
                // 设备策略的 __dev_ 组是按设备的隐藏出口，不代表首页展示的主链路
                val groups = nodes.filter {
                    it.isGroup && !it.now.isNullOrBlank() && !it.name.startsWith("__dev_") &&
                        !it.name.startsWith("__dom_")
                }
                val nested = groups.filter { it.name != "GLOBAL" }.flatMap { it.all }.toSet()
                // 顶层策略组：不被其他组引用的组（GLOBAL 除外）；优先顶层手动选择组
                val topLevel = groups.filter { it.name !in nested && it.name != "GLOBAL" }
                val start = ProxyCatalog.primaryGroupName(groups)?.let { byName[it] }
                    ?: topLevel.firstOrNull { !ProxyNames.isInfoNode(it.now.orEmpty()) }
                    ?: topLevel.firstOrNull()
                    ?: groups.firstOrNull { it.name == "自动选择" }
                    ?: groups.firstOrNull { it.name != "GLOBAL" }
                    ?: groups.firstOrNull()
                // 顶层组可能委托给子组，顺着 now 链找到最终节点
                var current = start?.now
                val seen = mutableSetOf<String>()
                while (current != null && seen.add(current)) {
                    val next = byName[current]
                    if (next?.isGroup == true) current = next.now else break
                }
                _currentGroup.value = start?.name
                _currentNode.value = current?.takeUnless { ProxyNames.isInfoNode(it) }
            }
    }
}
