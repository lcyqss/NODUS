package com.mihomo.gateway.ui.settings

import com.mihomo.gateway.core.AppConfig
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mihomo.gateway.core.GatewayHealthChecker
import com.mihomo.gateway.core.HealthReport
import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.backup.BackupCodec
import com.mihomo.gateway.data.repo.GatewayController
import com.mihomo.gateway.data.repo.ProfileRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import com.mihomo.gateway.data.repo.RuleRepository
import com.mihomo.gateway.data.store.HealthHistoryRecord
import com.mihomo.gateway.data.store.SettingsStore
import com.mihomo.gateway.data.store.UpdateHistoryRecord
import com.mihomo.gateway.di.AppContainer
import com.mihomo.gateway.model.AppSettings
import com.mihomo.gateway.model.IpMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val store: SettingsStore = AppContainer.settings,
    private val gateway: GatewayController = AppContainer.gateway,
    private val profiles: ProfileRepository = AppContainer.profiles,
    private val api: MihomoApi = AppContainer.api,
    private val ruleRepository: RuleRepository = AppContainer.rules,
    private val configCoordinator: com.mihomo.gateway.data.config.ConfigCoordinator =
        AppContainer.configCoordinator,
    private val healthChecker: GatewayHealthChecker = AppContainer.health
) : ViewModel() {

    val settings: StateFlow<AppSettings> = store.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _missingRestored = MutableStateFlow<List<String>>(emptyList())
    val missingRestored: StateFlow<List<String>> = _missingRestored.asStateFlow()

    fun dismissMissingRestored() {
        _missingRestored.value = emptyList()
    }

    /** 恢复备份后，一键重新下载缺失缓存的订阅并重新应用配置。 */
    fun redownloadMissingRestored() {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            val before = runCatching { profiles.missingCacheProfiles() }.getOrDefault(emptyList())
            if (before.isEmpty()) {
                _missingRestored.value = emptyList()
                _message.value = "当前没有缺失缓存的订阅"
                _busy.value = false
                return@launch
            }
            val result = runCatching { profiles.redownloadMissingCaches() }.getOrNull()
            val restored = result?.getOrNull() ?: 0
            if (restored > 0) {
                runCatching { configCoordinator.apply("恢复缺失订阅") }
            }
            val remaining = runCatching { profiles.missingCacheProfiles() }.getOrDefault(emptyList())
            _missingRestored.value = remaining.map { it.name }
            _message.value = when {
                result?.isFailure == true ->
                    "重新下载失败: ${result.exceptionOrNull()?.message}"
                remaining.isEmpty() -> "已重新下载 $restored 个缺失订阅"
                else -> "已重新下载 $restored 个订阅，仍有 ${remaining.size} 个缺失缓存"
            }
            _busy.value = false
        }
    }

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _ipv6RaBlocked = MutableStateFlow(false)
    private val _health = MutableStateFlow<HealthReport?>(null)
    val health: StateFlow<HealthReport?> = _health.asStateFlow()
    val appUpdate: StateFlow<com.mihomo.gateway.model.AppUpdateInfo?> =
        AppContainer.appUpdates.available
    val appUpdateChecking: StateFlow<Boolean> = AppContainer.appUpdates.checking
    val appUpdateError: StateFlow<String?> = AppContainer.appUpdates.error
    val ipv6RaBlocked: StateFlow<Boolean> = _ipv6RaBlocked.asStateFlow()

    fun refreshIpv6Capability() {
        viewModelScope.launch {
            _ipv6RaBlocked.value = gateway.detectUpstreamRa()
        }
        viewModelScope.launch { syncFromConf() }
        viewModelScope.launch {
            _availableIfaces.value = runCatching { gateway.availableInterfaces() }.getOrDefault(emptyList())
        }
    }

    fun setGatewayInterface(iface: String) {
        viewModelScope.launch {
            _busy.value = true
            val result = gateway.setGatewayInterface(iface)
            if (result.isSuccess) {
                _gatewayIface.value = iface.trim()
                _message.value = "网关接口: ${iface.ifBlank { "自动" }}${stoppedSuffix()}"
            } else {
                _message.value = "设置失败: ${result.exceptionOrNull()?.message}"
            }
            _busy.value = false
        }
    }

    /** 以 gateway.conf 为准同步设置，避免界面显示的开关与实际防火墙状态不一致。 */
    private suspend fun syncFromConf() {
        val conf = runCatching { gateway.readConfOrNull() }.getOrNull() ?: return
        _gatewayIface.value = conf.iface
        store.update { s ->
            val next = s.copy(
                ipMode = conf.mode,
                ipv6Gateway = conf.ipv6Gateway,
                blockIpv6 = conf.blockIpv6,
                directPrivateLan = conf.directPrivateLan,
                udpProxy = conf.udpProxy,
                udpProxyAll = conf.udpProxyAll
            )
            if (next == s) s else next
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    fun showMessage(text: String) {
        _message.value = text
    }

    private fun stoppedSuffix(): String =
        if (gateway.state.value.running) "" else "（网关未运行，启动后生效）"

    private val _runtimeMode = MutableStateFlow("rule")
    val runtimeMode: StateFlow<String> = _runtimeMode.asStateFlow()

    private val _gatewayIface = MutableStateFlow("")
    val gatewayIface: StateFlow<String> = _gatewayIface.asStateFlow()

    private val _availableIfaces = MutableStateFlow<List<String>>(emptyList())
    val availableIfaces: StateFlow<List<String>> = _availableIfaces.asStateFlow()

    private val _history = MutableStateFlow<List<UpdateHistoryRecord>>(emptyList())
    val history: StateFlow<List<UpdateHistoryRecord>> = _history.asStateFlow()

    fun refreshHistory() {
        _history.value = runCatching { AppContainer.updateHistory.all() }.getOrDefault(emptyList())
    }

    private val _healthHistory = MutableStateFlow<List<HealthHistoryRecord>>(emptyList())
    val healthHistory: StateFlow<List<HealthHistoryRecord>> = _healthHistory.asStateFlow()

    fun refreshHealthHistory() {
        _healthHistory.value = runCatching { AppContainer.healthHistory.all() }.getOrDefault(emptyList())
    }

    init {
        refreshHistory()
        viewModelScope.launch {
            _availableIfaces.value = runCatching { gateway.availableInterfaces() }.getOrDefault(emptyList())
        }
        viewModelScope.launch {
            val saved = runCatching { store.settings.first().runtimeMode }.getOrDefault("rule")
            if (_runtimeMode.value != saved) _runtimeMode.value = saved
            api.configs().onSuccess { info ->
                _runtimeMode.value = info.mode
                store.update { if (it.runtimeMode == info.mode) it else it.copy(runtimeMode = info.mode) }
            }
        }
        viewModelScope.launch {
            store.settings.map { it.runtimeMode }.collect { mode ->
                if (_runtimeMode.value != mode) _runtimeMode.value = mode
            }
        }
        viewModelScope.launch {
            _ipv6RaBlocked.value = gateway.detectUpstreamRa()
        }
        viewModelScope.launch { syncFromConf() }
    }

    fun refreshHealth() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            if (!gateway.state.value.running) {
                val report = HealthReport(
                    dns = false,
                    ports = false,
                    proxy = false,
                    ipv6 = false,
                    tproxy = false,
                    dnsDomains = false,
                    rules = false,
                    detail = "网关未运行"
                )
                _health.value = report
                store.update {
                    it.copy(
                        lastHealthAt = now,
                        lastHealthOk = false,
                        lastHealthHasGateway = true,
                        lastHealthDetail = report.detail
                    )
                }
                AppContainer.healthHistory.add(
                    HealthHistoryRecord(now, ok = false, hasGateway = true, detail = report.detail)
                )
                refreshHealthHistory()
                return@launch
            }
            val report = healthChecker.check(settings.value.ipv6Gateway, settings.value.udpProxy)
            _health.value = report
            store.update {
                it.copy(
                    lastHealthAt = now,
                    lastHealthOk = report.ok,
                    lastHealthHasGateway = report.hasGateway,
                    lastHealthDetail = report.detail.take(200)
                )
            }
            AppContainer.healthHistory.add(
                HealthHistoryRecord(
                    now,
                    ok = report.ok,
                    hasGateway = report.hasGateway,
                    detail = report.detail.take(200)
                )
            )
            refreshHealthHistory()
        }
    }

    fun setRuntimeMode(mode: String) {
        viewModelScope.launch {
            _busy.value = true
            gateway.setRuntimeMode(mode)
                .onSuccess {
                    _runtimeMode.value = mode
                    store.update { if (it.runtimeMode == mode) it else it.copy(runtimeMode = mode) }
                    _message.value = "运行模式: ${modeLabel(mode)}${stoppedSuffix()}"
                }
                .onFailure { _message.value = "切换失败: ${it.message}" }
            _busy.value = false
        }
    }

    fun setMode(mode: IpMode) {
        viewModelScope.launch {
            _busy.value = true
            val result = gateway.setIpMode(mode)
            if (result.isSuccess) {
                store.update { it.copy(ipMode = mode) }
            }
            _message.value = if (result.isSuccess) "已切换: ${mode.label}${stoppedSuffix()}"
            else "切换失败: ${result.exceptionOrNull()?.message}"
            _busy.value = false
        }
    }

    fun setIpv6Gateway(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled && _ipv6RaBlocked.value) {
                _message.value = "检测到主路由 RA，旁路由下不能开启 IPv6 代理"
                return@launch
            }
            _busy.value = true
            val result = gateway.setIpv6Gateway(enabled)
            if (result.isSuccess) {
                store.update {
                    it.copy(
                        ipv6Gateway = enabled,
                        blockIpv6 = if (enabled) false else true
                    )
                }
            }
            _message.value = if (result.isSuccess) {
                (if (enabled) "局域网 IPv6 代理已开启" else "局域网 IPv6 代理已关闭") + stoppedSuffix()
            } else {
                "设置失败: ${result.exceptionOrNull()?.message}"
            }
            _ipv6RaBlocked.value = gateway.detectUpstreamRa()
            _busy.value = false
        }
    }

    fun setBlockIpv6(enabled: Boolean) {
        viewModelScope.launch {
            _busy.value = true
            val result = gateway.setBlockIpv6(enabled)
            if (result.isSuccess) {
                store.update { it.copy(blockIpv6 = enabled) }
            }
            _message.value = if (result.isSuccess) "IPv6 拦截: ${if (enabled) "开" else "关"}${stoppedSuffix()}"
            else "设置失败: ${result.exceptionOrNull()?.message}"
            _busy.value = false
        }
    }

    fun setDirectPrivateLan(enabled: Boolean) {
        viewModelScope.launch {
            _busy.value = true
            val result = gateway.setDirectPrivateLan(enabled)
            if (result.isSuccess) {
                store.update { it.copy(directPrivateLan = enabled) }
            }
            _message.value = if (result.isSuccess) {
                (if (enabled) "内网直连已开启" else "内网直连已关闭") + stoppedSuffix()
            } else {
                "设置失败: ${result.exceptionOrNull()?.message}"
            }
            _busy.value = false
        }
    }

    fun setUdpProxy(enabled: Boolean) {
        viewModelScope.launch {
            _busy.value = true
            val result = gateway.setUdpProxy(enabled)
            if (result.isSuccess) {
                store.update {
                    if (enabled) it.copy(udpProxy = true)
                    else it.copy(udpProxy = false, udpProxyAll = false)
                }
            }
            _message.value = if (result.isSuccess) {
                (if (enabled) "UDP/QUIC 代理已开启" else "UDP/QUIC 代理已关闭") + stoppedSuffix()
            } else {
                "设置失败: ${result.exceptionOrNull()?.message}"
            }
            _busy.value = false
        }
    }

    fun setUdpProxyAll(enabled: Boolean) {
        viewModelScope.launch {
            _busy.value = true
            val result = gateway.setUdpProxyAll(enabled)
            if (result.isSuccess) {
                store.update { it.copy(udpProxyAll = enabled) }
            }
            _message.value = if (result.isSuccess) {
                (if (enabled) "UDP 全量代理已开启" else "UDP 全量代理已关闭") + stoppedSuffix()
            } else {
                "设置失败: ${result.exceptionOrNull()?.message}"
            }
            _busy.value = false
        }
    }

    fun setAutoStart(enabled: Boolean) {
        viewModelScope.launch {
            store.update { it.copy(autoStart = enabled) }
            _message.value = if (enabled) "开机自启: 开" else "开机自启: 关"
        }
    }

    fun cleanup() {
        viewModelScope.launch {
            _busy.value = true
            val result = gateway.cleanup()
            if (result.isSuccess) {
                store.update { it.copy(desiredRunning = false) }
                runCatching {
                    AppContainer.appContext.stopService(
                        android.content.Intent(
                            AppContainer.appContext,
                            com.mihomo.gateway.service.GatewayService::class.java
                        )
                    )
                }
            }
            _message.value = result.fold(
                onSuccess = { "已停止网关并清理 ${AppConfig.BASE_DIR}，可以卸载 App 了" },
                onFailure = { "清理失败: ${it.message}" }
            )
            _busy.value = false
        }
    }

    fun buildBackup(): String =
        BackupCodec.encode(settings.value, ruleRepository.rules.value, _runtimeMode.value)

    fun restoreBackup(json: String) {
        viewModelScope.launch {
            _busy.value = true
            val result = runCatching {
                val backup = BackupCodec.decode(json)
                    .getOrElse { throw IllegalArgumentException(it.message) }

                backup.settings?.let { s ->
                    val current = settings.value
                    val restoredSubs = s.subscriptions ?: current.subscriptions
                    val restoredIds = com.mihomo.gateway.model.SubscriptionCodec
                        .decode(restoredSubs)
                        .map { it.id }
                        .toSet()
                    val activeId = (s.templateSubId ?: s.activeSubId ?: current.templateId)
                        .takeIf { it.isNotBlank() && it in restoredIds }
                        ?: current.templateId.takeIf { it in restoredIds }
                        ?: restoredIds.firstOrNull().orEmpty()
                    val fallbackId = (s.fallbackSubId ?: current.fallbackSubId)
                        .takeIf { it.isNotBlank() && it != activeId && it in restoredIds }
                        .orEmpty()
                    val activeName = BackupCodec.activeSubName(
                        restoredSubs,
                        activeId,
                        s.subName ?: current.subName
                    )
                    store.update { c ->
                        val nextUdpProxy = s.udpProxy ?: c.udpProxy
                        val nextUdpAll = if (nextUdpProxy) {
                            s.udpProxyAll ?: c.udpProxyAll
                        } else {
                            false
                        }
                        c.copy(
                            subscriptionUrl = s.subscriptionUrl ?: c.subscriptionUrl,
                            subName = activeName,
                            subscriptions = restoredSubs,
                            activeSubId = activeId,
                            templateSubId = activeId,
                            fallbackSubId = fallbackId,
                            autoFailover = s.autoFailover ?: c.autoFailover,
                            ipMode = s.ipMode
                                ?.let { raw -> runCatching { IpMode.valueOf(raw) }.getOrNull() }
                                ?: c.ipMode,
                            runtimeMode = s.runtimeMode
                                ?.takeIf { it in setOf("rule", "global", "direct") }
                                ?: c.runtimeMode,
                            blockIpv6 = if (s.ipv6Gateway == true) false
                            else (s.blockIpv6 ?: c.blockIpv6),
                            ipv6Gateway = s.ipv6Gateway ?: c.ipv6Gateway,
                            updateIntervalHours = s.updateIntervalHours ?: c.updateIntervalHours,
                            autoStart = s.autoStart ?: c.autoStart,
                            geoAutoUpdate = s.geoAutoUpdate ?: c.geoAutoUpdate,
                            geoUpdateIntervalDays = s.geoUpdateIntervalDays ?: c.geoUpdateIntervalDays,
                            favoriteNodes = s.favoriteNodes ?: c.favoriteNodes,
                            devicePolicies = s.devicePolicies ?: c.devicePolicies,
                            domainPolicies = s.domainPolicies ?: c.domainPolicies,
                            nodeTags = s.nodeTags ?: c.nodeTags,
                            conditionTemplates = s.conditionTemplates ?: c.conditionTemplates,
                            policyIntervalSec = s.policyIntervalSec ?: c.policyIntervalSec,
                            ipFollowIntervalSec = s.ipFollowIntervalSec ?: c.ipFollowIntervalSec,
                            directPrivateLan = s.directPrivateLan ?: c.directPrivateLan,
                            udpProxy = nextUdpProxy,
                            udpProxyAll = nextUdpAll,
                            autoCleanIdle = s.autoCleanIdle ?: c.autoCleanIdle,
                            autoCleanThreshold = s.autoCleanThreshold ?: c.autoCleanThreshold
                        )
                    }
                }

                if (backup.rulesPresent) {
                    val restoredRules = backup.rules.map { rule ->
                        com.mihomo.gateway.model.CustomRule(
                            id = java.util.UUID.randomUUID().toString(),
                            kind = rule.kind,
                            value = rule.value,
                            target = rule.target,
                            enabled = rule.enabled,
                            noResolve = rule.noResolve
                        )
                    }
                    ruleRepository.replaceAll(restoredRules)
                        .onFailure { throw IllegalStateException("规则恢复失败: ${it.message}") }
                }

                // 恢复后把地址族 / IPv6 拦截真正应用到网关
                // 注意：settings 是 stateIn 镜像，store.update 后立刻读 settings.value 可能仍是旧值；
                // 这里直接从 SettingsStore 读取刚写入的状态，否则会用旧订阅/旧开关覆盖恢复结果。
                val restored = store.settings.first()
                val activeProfile = com.mihomo.gateway.model.SubscriptionCodec
                    .decode(restored.subscriptions)
                    .firstOrNull { it.id == restored.templateId }
                if (activeProfile != null) {
                    profiles.switchTo(activeProfile)
                        .onFailure { throw IllegalStateException("订阅恢复失败: ${it.message}") }
                    ensureActiveNodes(activeProfile)
                }
                gateway.setIpMode(restored.ipMode).onFailure {
                    throw IllegalStateException("地址族恢复失败: ${it.message}")
                }
                // 先恢复 IPv6 代理、再恢复拦截：关闭代理会强制打开拦截，
                // 顺序反了会把备份里的「拦截=关」覆盖成「开」。
                gateway.setIpv6Gateway(restored.ipv6Gateway).onFailure {
                    throw IllegalStateException("IPv6 代理恢复失败: ${it.message}")
                }
                if (!restored.ipv6Gateway) {
                    gateway.setBlockIpv6(restored.blockIpv6).onFailure {
                        throw IllegalStateException("IPv6 拦截恢复失败: ${it.message}")
                    }
                }
                backup.settings?.directPrivateLan?.let { enabled ->
                    gateway.setDirectPrivateLan(enabled).onFailure {
                        throw IllegalStateException("内网直连恢复失败: ${it.message}")
                    }
                }
                if (backup.settings?.udpProxy != null || backup.settings?.udpProxyAll != null) {
                    gateway.setUdpProxy(restored.udpProxy).onFailure {
                        throw IllegalStateException("UDP 代理恢复失败: ${it.message}")
                    }
                    if (restored.udpProxy) {
                        gateway.setUdpProxyAll(restored.udpProxyAll).onFailure {
                            throw IllegalStateException("UDP 全量代理恢复失败: ${it.message}")
                        }
                    }
                }
                backup.settings?.runtimeMode?.let { mode ->
                    gateway.setRuntimeMode(mode)
                        .onFailure { throw IllegalStateException("运行模式恢复失败: ${it.message}") }
                    _runtimeMode.value = mode
                }
                if (backup.settings?.runtimeMode == null) {
                    _runtimeMode.value = restored.runtimeMode
                }
                runCatching { AppContainer.policyRefresh.pruneOrphanSnapshots() }
                configCoordinator.apply("配置恢复")
                    .onFailure { throw IllegalStateException("配置恢复后应用失败: ${it.message}") }
            }
            if (result.isFailure) {
                // 失败时以实际 gateway.conf 为准同步回来，避免界面显示已恢复但实际未生效
                syncFromConf()
                _message.value = "恢复失败: ${result.exceptionOrNull()?.message}"
            } else {
                val missing = runCatching { profiles.missingCacheProfiles() }.getOrDefault(emptyList())
                _missingRestored.value = missing.map { it.name }
                val subCount = runCatching {
                    com.mihomo.gateway.model.SubscriptionCodec
                        .decode(store.settings.first().subscriptions).size
                }.getOrDefault(0)
                val ruleCount = runCatching { ruleRepository.rules.value.size }.getOrDefault(0)
                _message.value = "配置已恢复：$subCount 个订阅 / $ruleCount 条自定义规则" +
                    if (missing.isNotEmpty()) "；${missing.size} 个订阅缺少缓存，可立即重新下载"
                    else "；订阅缓存完整"
            }
            _busy.value = false
        }
    }
    /**
     * 备份只保存订阅元数据，缓存文件可能在删除订阅时被清掉。
     * 恢复后如果节点目录为空，重新下载一次；仍然为空则明确报错，
     * 避免设备策略把「节点未加载」误显示成「引用的标签已被删除」。
     */
    private suspend fun ensureActiveNodes(profile: com.mihomo.gateway.model.SubscriptionProfile) {
        if (AppContainer.nodeCatalog.nodes().isNotEmpty()) return
        val fetched = profiles.fetchToCache(profile).getOrElse {
            throw IllegalStateException("订阅节点缺失且重新下载失败: ${it.message}")
        }
        if (fetched.nodeCount == 0 && fetched.providers.isEmpty()) {
            throw IllegalStateException("订阅没有返回任何节点，请检查订阅链接")
        }
        profiles.installFromCache(profile).onFailure {
            throw IllegalStateException("订阅缓存安装失败: ${it.message}")
        }
    }

    private fun modeLabel(mode: String): String = when (mode) {
        "global" -> "全局"
        "direct" -> "直连"
        else -> "规则"
    }
}
