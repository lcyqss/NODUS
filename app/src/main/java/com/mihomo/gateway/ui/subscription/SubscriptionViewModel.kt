package com.mihomo.gateway.ui.subscription

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.catalog.NodeCatalogRepository
import com.mihomo.gateway.data.catalog.ProviderCacheCodec
import com.mihomo.gateway.data.config.ConfigCoordinator
import com.mihomo.gateway.data.repo.ProfileRepository
import com.mihomo.gateway.data.store.BranchSnapshotStore
import com.mihomo.gateway.data.store.SettingsStore
import com.mihomo.gateway.di.AppContainer
import com.mihomo.gateway.model.AppSettings
import com.mihomo.gateway.model.ProviderMeta
import com.mihomo.gateway.model.SubscriptionCodec
import com.mihomo.gateway.model.SubscriptionContribution
import com.mihomo.gateway.model.SubscriptionFailover
import com.mihomo.gateway.model.SubscriptionNodeCounts
import com.mihomo.gateway.model.SubscriptionProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * 订阅列表与切换逻辑。节点页（切换条 / 弹层）和订阅管理页共用一个实例，
 * 避免两处各自维护 busy / message。
 */
class SubscriptionViewModel(
    private val store: SettingsStore = AppContainer.settings,
    private val profiles: ProfileRepository = AppContainer.profiles,
    private val api: MihomoApi = AppContainer.api,
    private val branchSnapshots: BranchSnapshotStore = AppContainer.branchSnapshots,
    private val configCoordinator: ConfigCoordinator = AppContainer.configCoordinator,
    private val nodeCatalog: NodeCatalogRepository = AppContainer.nodeCatalog
) : ViewModel() {

    val settings: StateFlow<AppSettings> = store.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val subscriptions: StateFlow<List<SubscriptionProfile>> = store.settings
        .map { SubscriptionCodec.decode(it.subscriptions) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** 正在切换/更新的订阅 id（用于行内进度）。 */
    private val _switchingId = MutableStateFlow<String?>(null)
    val switchingId: StateFlow<String?> = _switchingId.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _providerChecking = MutableStateFlow<String?>(null)
    val providerChecking: StateFlow<String?> = _providerChecking.asStateFlow()

    fun healthCheckProvider(name: String) {
        viewModelScope.launch {
            _providerChecking.value = name
            val result = api.providerHealthCheck(name)
            _message.value = result.fold(
                onSuccess = { "已触发 Provider 健康检查：$name" },
                onFailure = { "Provider 健康检查失败: ${it.message}" }
            )
            _providerChecking.value = null
        }
    }

    /** 每次成功切换/更新后自增，节点页据此刷新代理列表。 */
    private val _providerRefreshTick = MutableStateFlow(0)
    val providerRefreshTick: StateFlow<Int> = _providerRefreshTick.asStateFlow()

    private val _providerRefreshing = MutableStateFlow<String?>(null)
    val providerRefreshing: StateFlow<String?> = _providerRefreshing.asStateFlow()

    private val _providerRefreshingName = MutableStateFlow<String?>(null)
    val providerRefreshingName: StateFlow<String?> = _providerRefreshingName.asStateFlow()

    fun refreshProviders(profile: SubscriptionProfile) {
        if (_busy.value || _providerRefreshing.value != null) return
        viewModelScope.launch {
            _busy.value = true
            _switchingId.value = profile.id
            _providerRefreshing.value = profile.id
            _providerRefreshingName.value = null
            val result = profiles.refreshProvidersNow(profile)
            _message.value = result.fold(
                onSuccess = { providerError ->
                    val applied = configCoordinator.apply("Provider 手动刷新")
                    if (applied.isFailure) {
                        "Provider 已刷新，但应用失败: ${applied.exceptionOrNull()?.message}"
                    } else if (providerError.isBlank()) {
                        "已刷新「${profile.name}」的 Provider 缓存"
                    } else {
                        "Provider 刷新完成：$providerError"
                    }
                },
                onFailure = { "Provider 刷新失败: ${it.message}" }
            )
            _providerRefreshTick.value += 1
            _refreshTick.value += 1
            _providerRefreshingName.value = null
            _providerRefreshing.value = null
            _switchingId.value = null
            _busy.value = false
        }
    }

    fun refreshProvider(profile: SubscriptionProfile, providerName: String) {
        if (_busy.value || _providerRefreshing.value != null) return
        viewModelScope.launch {
            _busy.value = true
            _switchingId.value = profile.id
            _providerRefreshing.value = profile.id
            _providerRefreshingName.value = providerName
            val result = profiles.refreshProviderNow(profile, providerName)
            _message.value = result.fold(
                onSuccess = { providerError ->
                    val applied = configCoordinator.apply("Provider 手动刷新")
                    if (applied.isFailure) {
                        "Provider 已刷新，但应用失败: ${applied.exceptionOrNull()?.message}"
                    } else if (providerError.isBlank()) {
                        "已刷新 Provider「$providerName」"
                    } else {
                        "Provider「$providerName」刷新完成：$providerError"
                    }
                },
                onFailure = { "Provider 刷新失败: ${it.message}" }
            )
            _providerRefreshTick.value += 1
            _refreshTick.value += 1
            _providerRefreshingName.value = null
            _providerRefreshing.value = null
            _switchingId.value = null
            _busy.value = false
        }
    }

    private val _refreshTick = MutableStateFlow(0)
    val refreshTick: StateFlow<Int> = _refreshTick.asStateFlow()

    fun clearMessage() {
        _message.value = null
    }

    fun activeProfile(): SubscriptionProfile? {
        val current = settings.value
        return subscriptions.value.firstOrNull { it.id == current.templateId }
    }

    fun add(name: String, url: String) {
        if (_busy.value) return
        val trimmed = url.trim()
        if (trimmed.isBlank()) {
            _message.value = "订阅链接不能为空"
            return
        }
        viewModelScope.launch {
            _busy.value = true
            val hadTemplate = store.settings.first().templateId.isNotBlank()
            val draft = SubscriptionProfile(
                id = UUID.randomUUID().toString(),
                name = name.ifBlank { "订阅 ${subscriptions.value.size + 1}" },
                url = trimmed
            )
            profiles.fetchToCache(draft).onSuccess { meta ->
                val profile = draft.copy(
                    lastUpdateAt = System.currentTimeMillis(),
                    nodeCount = meta.nodeCount,
                    providerError = meta.providerError
                )
                val list = subscriptions.value.toMutableList().apply { add(profile) }
                store.update {
                    it.copy(subscriptions = SubscriptionCodec.encode(list))
                }
                if (!hadTemplate) {
                    // 第一个订阅自动成为规则模板
                    profiles.installFromCache(profile).onSuccess {
                        _message.value = "已添加并设为模板：「${profile.name}」"
                        _refreshTick.value += 1
                    }.onFailure {
                        _message.value = "已添加，但应用失败: ${it.message}"
                    }
                } else {
                    // 已有模板时，新订阅只作为节点源加入节点池，不替换现有规则骨架
                    val applied = runCatching { configCoordinator.apply("添加节点源") }.getOrNull()
                    val error = applied?.exceptionOrNull()
                    _message.value = "已添加节点源「${profile.name}」" +
                        if (error != null) "（应用策略失败: ${error.message}）" else ""
                    _refreshTick.value += 1
                }
            }.onFailure { _message.value = "添加失败: ${it.message}" }
            _busy.value = false
        }
    }

    fun switchTo(profile: SubscriptionProfile) {
        if (_busy.value) return
        if (profile.id == settings.value.templateId) return
        viewModelScope.launch {
            _busy.value = true
            _switchingId.value = profile.id
            val wasNodeSource = profile.enabledAsNodeSource
            if (!wasNodeSource) {
                updateList { list ->
                    list.map { if (it.id == profile.id) it.copy(enabledAsNodeSource = true) else it }
                }
            }
            profiles.switchTo(profile).onSuccess {
                store.update {
                    it.copy(
                        activeSubId = profile.id,
                        templateSubId = profile.id,
                        subName = profile.name,
                        fallbackSubId = it.fallbackSubId.takeUnless { fallback -> fallback == profile.id } ?: ""
                    )
                }
                _message.value = "已设为模板：「${profile.name}」"
                _refreshTick.value += 1
            }.onFailure {
                if (!wasNodeSource) {
                    updateList { list ->
                        list.map { if (it.id == profile.id) it.copy(enabledAsNodeSource = false) else it }
                    }
                }
                _message.value = "设为模板失败: ${it.message}"
            }
            _switchingId.value = null
            _busy.value = false
        }
    }

    /** 重新按最新节点池解析所有引用了该订阅节点的设备/域名策略枝干。 */
    fun refreshReferencedBranches(profile: SubscriptionProfile) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            val affected = runCatching { branchSnapshots.removeReferencingSubscription(profile.id) }
                .getOrDefault(emptySet())
            if (affected.isEmpty()) {
                _message.value = "没有设备/域名策略引用「${profile.name}」的节点"
                _busy.value = false
                return@launch
            }
            val applied = runCatching { configCoordinator.apply("刷新引用策略") }.getOrNull()
            val error = applied?.exceptionOrNull()
            _refreshTick.value += 1
            _message.value = "已刷新 ${affected.size} 个引用策略" +
                if (error != null) "（应用失败: ${error.message}）" else ""
            _busy.value = false
        }
    }

    /** 暂停/恢复某个非模板订阅的节点池贡献。 */
    fun setNodeSourceEnabled(profile: SubscriptionProfile, enabled: Boolean) {
        if (_busy.value) return
        if (profile.id == settings.value.templateId) {
            _message.value = "模板订阅始终提供规则与基础节点来源"
            return
        }
        viewModelScope.launch {
            _busy.value = true
            updateList { list ->
                list.map { if (it.id == profile.id) it.copy(enabledAsNodeSource = enabled) else it }
            }
            if (!enabled) {
                runCatching { branchSnapshots.removeReferencingSubscription(profile.id) }
            }
            val applied = runCatching { configCoordinator.apply("节点源切换") }.getOrNull()
            val error = applied?.exceptionOrNull()
            _refreshTick.value += 1
            _message.value = (if (enabled) "已恢复「${profile.name}」的节点池贡献" else "已暂停「${profile.name}」的节点池贡献") +
                if (error != null) "（应用策略失败: ${error.message}）" else ""
            _busy.value = false
        }
    }

    /** 指定删除当前订阅时优先切换到的备用订阅（再次调用取消）。 */
    fun toggleFallback(profile: SubscriptionProfile) {
        if (_busy.value) return
        if (profile.id == settings.value.templateId) {
            _message.value = "当前订阅无需设为备用"
            return
        }
        viewModelScope.launch {
            val current = store.settings.first()
            val next = if (current.fallbackSubId == profile.id) "" else profile.id
            store.update { it.copy(fallbackSubId = next) }
            _message.value = if (next.isBlank()) {
                "已取消「${profile.name}」的默认备用"
            } else {
                "已将「${profile.name}」设为默认备用"
            }
        }
    }

    fun move(profile: SubscriptionProfile, up: Boolean) {
        if (_busy.value) return
        val list = subscriptions.value.toMutableList()
        val index = list.indexOfFirst { it.id == profile.id }
        val target = if (up) index - 1 else index + 1
        if (index < 0 || target !in list.indices) return
        viewModelScope.launch {
            val moved = list.removeAt(index)
            list.add(target, moved)
            updateList { list }
            _message.value = "已调整「${profile.name}」的订阅顺序"
        }
    }

    /** 显式开启/关闭当前订阅更新失败后的自动故障切换。 */
    fun setAutoFailover(enabled: Boolean) {
        if (_busy.value) return
        viewModelScope.launch {
            val current = store.settings.first()
            store.update { it.copy(autoFailover = enabled) }
            val hasFallback = current.fallbackSubId.isNotBlank() &&
                current.fallbackSubId != current.templateId
            _message.value = when {
                !enabled -> "已关闭自动故障切换"
                !hasFallback -> "已开启自动故障切换；请先将其它订阅设为默认备用"
                else -> "已开启自动故障切换"
            }
        }
    }

    /** 当前订阅更新失败后按需切换到默认备用；原订阅保留为备用便于手动回滚。 */
    private suspend fun failoverSuffix(failed: SubscriptionProfile): String {
        val current = store.settings.first()
        if (!current.autoFailover || current.templateId != failed.id) return ""
        val target = SubscriptionFailover.select(current, failed.id)
            ?: return "；已开启自动故障切换，但默认备用不可用"
        return profiles.switchTo(target).fold(
            onSuccess = {
                store.update {
                    it.copy(
                        activeSubId = target.id,
                        templateSubId = target.id,
                        subName = target.name,
                        fallbackSubId = failed.id
                    )
                }
                _refreshTick.value += 1
                "；已自动切换到备用「${target.name}」（「${failed.name}」保留为备用）"
            },
            onFailure = { "；备用「${target.name}」切换失败: ${it.message}" }
        )
    }

    /** 更新单个订阅；当前订阅会热重载，非当前订阅只更新缓存。 */
    fun update(profile: SubscriptionProfile) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            _switchingId.value = profile.id
            val active = profile.id == store.settings.first().templateId
            profiles.fetchToCache(profile).onSuccess { meta ->
                val updated = profile.copy(
                    lastUpdateAt = System.currentTimeMillis(),
                    nodeCount = meta.nodeCount
                )
                if (active) {
                    profiles.installFromCache(updated).onSuccess {
                        _message.value = "「${profile.name}」已更新并生效"
                        _refreshTick.value += 1
                    }.onFailure {
                        val suffix = failoverSuffix(updated)
                        _message.value = "更新失败: ${it.message}$suffix"
                    }
                } else {
                    _message.value = "「${profile.name}」已更新缓存"
                }
            }.onFailure {
                val suffix = if (active) failoverSuffix(profile) else ""
                _message.value = "更新失败: ${it.message}$suffix"
            }
            _switchingId.value = null
            _busy.value = false
        }
    }

    fun setInterval(profile: SubscriptionProfile, minutes: Int) {
        viewModelScope.launch {
            updateList { list ->
                list.map { if (it.id == profile.id) it.copy(autoUpdateMinutes = minutes) else it }
            }
            _message.value = if (minutes <= 0) {
                "已关闭「${profile.name}」的自动更新"
            } else {
                "「${profile.name}」每 $minutes 分钟自动更新"
            }
        }
    }

    /** 保存名称/链接；链接变化会让缓存失效并清空节点统计。 */
    fun save(profile: SubscriptionProfile, name: String, url: String) {
        val trimmed = url.trim()
        if (trimmed.isBlank()) {
            _message.value = "订阅链接不能为空"
            return
        }
        val urlChanged = trimmed != profile.url
        val savedName = name.ifBlank { profile.name }
        viewModelScope.launch {
            if (urlChanged) profiles.deleteCache(profile)
            updateList { list ->
                list.map {
                    if (it.id == profile.id) {
                        it.copy(
                            name = savedName,
                            url = trimmed,
                            lastUpdateAt = if (urlChanged) 0L else it.lastUpdateAt,
                            nodeCount = if (urlChanged) 0 else it.nodeCount,
                            lastError = if (urlChanged) "" else it.lastError,
                            providerError = if (urlChanged) "" else it.providerError,
                            lastAttemptAt = if (urlChanged) 0L else it.lastAttemptAt,
                            updateFailures = if (urlChanged) 0 else it.updateFailures
                        )
                    } else {
                        it
                    }
                }
            }
            // 兼容字段：当前模板改链接/改名后同步，备份与旧版本读取保持一致
            if (profile.id == store.settings.first().templateId) {
                store.update { it.copy(subName = savedName, subscriptionUrl = trimmed) }
            }
            _message.value = if (urlChanged) "已保存，链接已变更，请重新更新" else "已保存"
        }
    }

    fun delete(profile: SubscriptionProfile) {
        if (_busy.value) {
            _message.value = "正在处理，请稍候"
            return
        }
        viewModelScope.launch {
            val current = settings.value
            val wasActive = profile.id == current.templateId
            val remaining = subscriptions.value.filterNot { it.id == profile.id }
            updateList { remaining }
            profiles.deleteCache(profile)
            runCatching { branchSnapshots.removeReferencingSubscription(profile.id) }
            val validFallbackId = current.fallbackSubId.takeIf { id ->
                id.isNotBlank() && remaining.any { it.id == id }
            }.orEmpty()
            if (!wasActive) {
                if (validFallbackId != current.fallbackSubId) {
                    store.update { it.copy(fallbackSubId = validFallbackId) }
                }
                val applyError = runCatching { configCoordinator.apply("删除订阅").exceptionOrNull() }
                    .getOrNull()
                _refreshTick.value += 1
                _message.value = "已删除「${profile.name}」" +
                    if (applyError != null) "（重新应用策略失败: ${applyError.message}）" else ""
                return@launch
            }
            if (remaining.isEmpty()) {
                store.update {
                    it.copy(
                        activeSubId = "",
                        templateSubId = "",
                        subName = "",
                        subscriptionUrl = "",
                        fallbackSubId = ""
                    )
                }
                _message.value = "已删除当前订阅；节点仍是旧配置，导入新订阅后才会改变"
                return@launch
            }
            val fallback = remaining.firstOrNull { it.id == validFallbackId } ?: remaining.first()
            val usingConfiguredFallback = fallback.id == validFallbackId
            profiles.switchTo(fallback).onSuccess {
                store.update {
                    it.copy(
                        activeSubId = fallback.id,
                        templateSubId = fallback.id,
                        subName = fallback.name,
                        fallbackSubId = validFallbackId.takeUnless { id -> id == fallback.id } ?: ""
                    )
                }
                _message.value = "已删除当前订阅，并切换到「${fallback.name}」" +
                    if (usingConfiguredFallback) "（默认备用）" else ""
                _refreshTick.value += 1
            }.onFailure {
                store.update {
                    it.copy(
                        activeSubId = "",
                        templateSubId = "",
                        subName = "",
                        fallbackSubId = validFallbackId
                    )
                }
                _message.value = "已删除当前订阅；切换「${fallback.name}」失败: ${it.message}"
            }
        }
    }

    /** 手动全部更新：不区分是否开启自动更新，串行执行。 */
    fun updateAll() {
        if (_busy.value) {
            _message.value = "正在更新，请稍候"
            return
        }
        val list = subscriptions.value
        if (list.isEmpty()) {
            _message.value = "没有可更新的订阅"
            return
        }
        viewModelScope.launch {
            _busy.value = true
            var done = 0
            var failed = 0
            var failedActive: SubscriptionProfile? = null
            val activeId = store.settings.first().templateId
            list.forEachIndexed { index, profile ->
                _switchingId.value = profile.id
                _message.value = "更新中… ${index + 1}/${list.size}"
                val fetched = profiles.fetchToCache(profile)
                if (fetched.isFailure) {
                    failed++
                    if (profile.id == activeId) failedActive = profile
                    return@forEachIndexed
                }
                val installFailed = if (profile.id == activeId) {
                    profiles.installFromCache(profile).isFailure
                } else {
                    false
                }
                if (installFailed) {
                    failed++
                    if (profile.id == activeId) failedActive = profile
                } else {
                    done++
                }
            }
            val failover = failedActive?.let { failoverSuffix(it) }.orEmpty()
            _switchingId.value = null
            _busy.value = false
            if (done > 0 || failover.isNotEmpty()) _refreshTick.value += 1
            _message.value = if (failed == 0) {
                "已更新 $done 个订阅"
            } else {
                "更新完成：成功 $done，失败 $failed$failover"
            }
        }
    }

    /** 保存名称/链接并立即更新（链接变化会先清空缓存）。 */
    fun saveAndUpdate(profile: SubscriptionProfile, name: String, url: String) {
        if (_busy.value) return
        val trimmed = url.trim()
        if (trimmed.isBlank()) {
            _message.value = "订阅链接不能为空"
            return
        }
        viewModelScope.launch {
            _busy.value = true
            val active = profile.id == store.settings.first().templateId
            val urlChanged = trimmed != profile.url
            if (urlChanged) profiles.deleteCache(profile)
            val draft = profile.copy(
                name = name.ifBlank { profile.name },
                url = trimmed,
                lastUpdateAt = if (urlChanged) 0L else profile.lastUpdateAt,
                nodeCount = if (urlChanged) 0 else profile.nodeCount,
                lastError = if (urlChanged) "" else profile.lastError,
                providerError = if (urlChanged) "" else profile.providerError,
                lastAttemptAt = if (urlChanged) 0L else profile.lastAttemptAt,
                updateFailures = if (urlChanged) 0 else profile.updateFailures
            )
            updateList { list -> list.map { if (it.id == draft.id) draft else it } }
            if (active) {
                store.update { it.copy(subName = draft.name, subscriptionUrl = trimmed) }
            }
            _switchingId.value = draft.id
            profiles.fetchToCache(draft).onSuccess { meta ->
                val updated = draft.copy(
                    lastUpdateAt = System.currentTimeMillis(),
                    nodeCount = meta.nodeCount,
                    lastError = "",
                    providerError = meta.providerError
                )
                updateList { list -> list.map { if (it.id == updated.id) updated else it } }
                if (active) {
                    profiles.installFromCache(updated).onSuccess {
                        _message.value = "已保存并更新生效"
                        _refreshTick.value += 1
                    }.onFailure {
                        val suffix = failoverSuffix(updated)
                        _message.value = "已保存，但应用失败: ${it.message}$suffix"
                    }
                } else {
                    _message.value = "已保存并更新缓存"
                }
            }.onFailure {
                val suffix = if (active) failoverSuffix(draft) else ""
                _message.value = "已保存，但更新失败: ${it.message}$suffix"
            }
            _switchingId.value = null
            _busy.value = false
        }
    }

    /** 订阅缓存里的 Provider 元数据；当前订阅额外合并运行中内核的节点数，并补充侧车状态。 */
    suspend fun providers(profile: SubscriptionProfile): List<ProviderMeta> {
        var cached = profiles.readProviders(profile)
        val entries = runCatching { profiles.providerCacheEntries(profile) }.getOrDefault(emptyList())
        if (cached.isEmpty()) return cached
        if (profile.id == settings.value.templateId) {
            val live = api.providers().getOrNull().orEmpty().associateBy { it.name }
            cached = cached.map { meta ->
                val info = live[meta.name]
                if (info != null) meta.copy(nodeCount = info.nodeCount) else meta
            }
        }
        if (entries.isNotEmpty()) {
            cached = cached.map { meta ->
                val entry = entries.firstOrNull { it.name.isNotBlank() && it.name == meta.name }
                    ?: entries.firstOrNull { it.key == meta.name }
                if (entry != null) {
                    meta.copy(
                        nodeCount = if (meta.nodeCount >= 0 && entry.definitions.isEmpty()) {
                            meta.nodeCount
                        } else {
                            entry.definitions.size
                        },
                        updatedAt = entry.updatedAt,
                        intervalSec = if (entry.intervalSec > 0) entry.intervalSec else meta.intervalSec,
                        error = entry.lastError,
                        cacheBytes = runCatching {
                            ProviderCacheCodec.encodeEntries(listOf(entry))
                                .toByteArray(Charsets.UTF_8).size.toLong()
                        }.getOrDefault(0L)
                    )
                } else {
                    meta
                }
            }
        }
        // 只有一个远程 Provider 节点数未知时，可用侧车总节点数安全补齐（兼容旧版侧车）
        val unknown = cached.indices.filter { cached[it].nodeCount < 0 }
        if (unknown.size == 1) {
            val extra = runCatching { profiles.providerCacheNodeCount(profile) }.getOrDefault(0)
            if (extra > 0) {
                cached = cached.mapIndexed { index, meta ->
                    if (index == unknown.single()) meta.copy(nodeCount = extra) else meta
                }
            }
        }
        return cached
    }

    /** 订阅节点总数（本地 + Provider）；Provider 节点数未知时仅返回本地数，供列表/详情展示。 */
    suspend fun nodeCount(profile: SubscriptionProfile): Int? {
        val list = providers(profile)
        val extra = runCatching { profiles.providerCacheNodeCount(profile) }.getOrDefault(0)
        return SubscriptionNodeCounts.total(profile.nodeCount, list, extra)
    }

    /** 该订阅对节点池的贡献：本地节点 / Provider 节点 / 被多少策略枝干引用。 */
    suspend fun contribution(profile: SubscriptionProfile): SubscriptionContribution {
        val poolNodes = runCatching {
            nodeCatalog.snapshot().nodes.filter { it.subscriptionId == profile.id }
        }.getOrDefault(emptyList())
        val referenced = runCatching {
            branchSnapshots.all().count { snapshot ->
                snapshot.nodes.any { it.subscriptionId == profile.id }
            }
        }.getOrDefault(0)
        return SubscriptionContribution(
            localNodes = poolNodes.count { !it.fromProvider },
            providerNodes = poolNodes.count { it.fromProvider },
            referencedBranches = referenced
        )
    }

    private suspend fun updateList(block: (List<SubscriptionProfile>) -> List<SubscriptionProfile>) {
        store.update { current ->
            current.copy(
                subscriptions = SubscriptionCodec.encode(
                    block(SubscriptionCodec.decode(current.subscriptions))
                )
            )
        }
    }
}
