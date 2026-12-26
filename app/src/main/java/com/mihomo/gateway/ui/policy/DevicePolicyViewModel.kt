package com.mihomo.gateway.ui.policy

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mihomo.gateway.data.catalog.DeviceTarget
import com.mihomo.gateway.data.catalog.NodeInfo
import com.mihomo.gateway.data.config.ConfigCommit
import com.mihomo.gateway.data.config.ConfigCoordinator
import com.mihomo.gateway.data.policy.DevicePolicyRepository
import com.mihomo.gateway.data.policy.PolicyBackupService
import com.mihomo.gateway.data.policy.PolicyRuntime
import com.mihomo.gateway.data.policy.ProxyCatalog
import com.mihomo.gateway.data.repo.ProxyRepository
import com.mihomo.gateway.data.store.BranchIds
import com.mihomo.gateway.data.tags.ConditionTemplateRepository
import com.mihomo.gateway.data.tags.NodeTagRepository
import com.mihomo.gateway.di.AppContainer
import com.mihomo.gateway.model.ConditionTemplate
import com.mihomo.gateway.model.DevicePolicy
import com.mihomo.gateway.model.DeviceRoutingMode
import com.mihomo.gateway.model.NodeTag
import com.mihomo.gateway.model.TagExpr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class DevicePolicyViewModel(
    private val repo: DevicePolicyRepository = AppContainer.devicePolicies,
    private val tagRepo: NodeTagRepository = AppContainer.nodeTags,
    private val templateRepo: ConditionTemplateRepository = AppContainer.conditionTemplates,
    private val backupService: PolicyBackupService = AppContainer.policyBackup,
    private val configCoordinator: ConfigCoordinator = AppContainer.configCoordinator,
    private val proxies: ProxyRepository = AppContainer.proxies
) : ViewModel() {

    val policies: StateFlow<List<DevicePolicy>> = repo.policies
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _runtime = MutableStateFlow<List<PolicyRuntime>>(emptyList())
    val runtime: StateFlow<List<PolicyRuntime>> = _runtime.asStateFlow()

    private val _activeNodes = MutableStateFlow<Map<String, String>>(emptyMap())
    val activeNodes: StateFlow<Map<String, String>> = _activeNodes.asStateFlow()

    private val _devices = MutableStateFlow<List<DeviceTarget>>(emptyList())
    val devices: StateFlow<List<DeviceTarget>> = _devices.asStateFlow()

    private val _nodes = MutableStateFlow<List<NodeInfo>>(emptyList())
    val nodes: StateFlow<List<NodeInfo>> = _nodes.asStateFlow()

    private val _tags = MutableStateFlow<List<NodeTag>>(emptyList())
    val tags: StateFlow<List<NodeTag>> = _tags.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    val templates: StateFlow<List<ConditionTemplate>> = templateRepo.templates
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _backupJson = MutableStateFlow("")
    val backupJson: StateFlow<String> = _backupJson.asStateFlow()

    private val _backupMessage = MutableStateFlow<String?>(null)
    val backupMessage: StateFlow<String?> = _backupMessage.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val intervalSec: StateFlow<Int> = AppContainer.settings.settings
        .map { it.policyIntervalSec }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 60)

    val ipIntervalSec: StateFlow<Int> = AppContainer.settings.settings
        .map { it.ipFollowIntervalSec }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 60)

    fun setInterval(seconds: Int) {
        viewModelScope.launch {
            AppContainer.settings.update { it.copy(policyIntervalSec = seconds) }
        }
    }

    fun setIpInterval(seconds: Int) {
        viewModelScope.launch {
            AppContainer.settings.update { it.copy(ipFollowIntervalSec = seconds) }
        }
    }

    init {
        viewModelScope.launch {
            com.mihomo.gateway.di.AppContainer.settings.settings
                .map { it.nodeTags }
                .distinctUntilChanged()
                .collect { refresh() }
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    fun refresh() {
        viewModelScope.launch {
            _busy.value = true
            val nodes = runCatching { repo.nodes() }.getOrDefault(emptyList())
            _nodes.value = nodes
            _tags.value = runCatching { repo.tags() }.getOrDefault(emptyList())
            refreshRuntimeState()
            _busy.value = false
        }
    }

    private suspend fun refreshRuntimeState() {
        val runtime = runCatching { repo.runtime() }.getOrDefault(emptyList())
        _runtime.value = runtime
        _devices.value = runCatching { repo.devices() }.getOrDefault(emptyList())
        _activeNodes.value = loadActiveNodes(runtime)
    }

    /** 解析各设备策略当前实际生效的出口节点（直连策略直接显示“直连”）。 */
    private suspend fun loadActiveNodes(runtime: List<PolicyRuntime>): Map<String, String> {
        if (runtime.isEmpty()) return emptyMap()
        val snapshot = proxies.snapshot().getOrNull()
        return runtime.mapNotNull { rt ->
            val policy = rt.policy
            if (!policy.enabled) return@mapNotNull null
            if (policy.mode == DeviceRoutingMode.DIRECT) {
                policy.id to "直连"
            } else {
                val group = rt.targetGroup ?: return@mapNotNull null
                val resolved = snapshot ?: return@mapNotNull null
                val raw = resolved.resolveNodeFromGroup(group) ?: return@mapNotNull null
                policy.id to resolved.label(raw)
            }
        }.toMap()
    }

    fun save(policy: DevicePolicy) {
        viewModelScope.launch {
            _busy.value = true
            val saved = repo.save(policy)
            if (saved.isFailure) {
                _message.value = "保存失败: ${saved.exceptionOrNull()?.message}"
            } else {
                _message.value = applyPolicies().fold(
                    { commit -> succeeded(commit, "已应用 " + policy.label.ifBlank { policy.mac }) },
                    { "应用失败: ${it.message}" }
                )
                refreshRuntimeState()
            }
            _busy.value = false
        }
    }

    fun delete(id: String) {
        viewModelScope.launch {
            _busy.value = true
            val deleted = repo.delete(id)
            if (deleted.isFailure) {
                _message.value = "删除失败: ${deleted.exceptionOrNull()?.message}"
            } else {
                _message.value = applyPolicies().fold(
                    { commit -> succeeded(commit, "已删除设备策略") },
                    { "应用失败: ${it.message}" }
                )
                refreshRuntimeState()
            }
            _busy.value = false
        }
    }

    private suspend fun applyPolicies(): Result<ConfigCommit> =
        configCoordinator.apply("设备策略")

    private fun succeeded(commit: ConfigCommit, text: String): String = when (commit) {
        is ConfigCommit.Applied ->
            if (commit.reloaded) text else "$text（已写入配置，网关启动后生效）"
        ConfigCommit.Unchanged -> text
    }

    /** 重新解析设备 IP 并重新应用（设备离线/上线后手动刷新）。 */
    fun reapply() {
        viewModelScope.launch {
            _busy.value = true
            val applied = applyPolicies()
            _message.value = applied.fold(
                { commit -> succeeded(commit, "设备策略已生效") },
                { "应用失败: ${it.message}" }
            )
            if (applied.isSuccess) refreshRuntimeState()
            _busy.value = false
        }
    }

    /** 手动只刷新指定策略的枝干节点快照，再重新应用配置，不影响其他策略快照。 */
    fun refreshBranch(policyId: String) {
        viewModelScope.launch {
            _busy.value = true
            val refreshed = repo.refreshBranchSnapshot(policyId)
            if (refreshed.isFailure) {
                _message.value = "刷新节点失败: ${refreshed.exceptionOrNull()?.message}"
            } else {
                val count = refreshed.getOrDefault(0)
                val applied = applyPolicies()
                val baseMessage = applied.fold(
                    { commit -> succeeded(commit, "已刷新节点候选（$count 个）") },
                    { "刷新节点后应用失败: ${it.message}" }
                )
                val probe = if (applied.isSuccess) {
                    AppContainer.policyRefresh.probeBranchNow(BranchIds.device(policyId))
                } else {
                    null
                }
                _message.value = baseMessage + when (probe) {
                    true -> " · 探测正常"
                    false -> " · 当前无可用节点"
                    null -> ""
                }
                refreshRuntimeState()
            }
            _busy.value = false
        }
    }

    fun saveTag(tag: NodeTag) {
        viewModelScope.launch {
            tagRepo.save(tag)
                .onSuccess {
                    _tags.value = repo.tags()
                    _message.value = applyPolicies().fold(
                        { commit -> succeeded(commit, "标签已保存，策略已重建") },
                        { "标签已保存，但策略重建失败: ${it.message}" }
                    )
                }
                .onFailure { _message.value = "标签保存失败: ${it.message}" }
        }
    }

    fun deleteTag(id: String) {
        viewModelScope.launch {
            tagRepo.delete(id)
            _tags.value = repo.tags()
            _message.value = applyPolicies().fold(
                { commit -> succeeded(commit, "标签已删除，策略已重建") },
                { "标签已删除，但策略重建失败: ${it.message}" }
            )
        }
    }

    fun restoreRegions() {
        viewModelScope.launch {
            tagRepo.restoreRegions()
                .onSuccess {
                    _tags.value = repo.tags()
                    _message.value = applyPolicies().fold(
                        { commit -> succeeded(commit, "已恢复默认地区标签，策略已重建") },
                        { "已恢复标签，但策略重建失败: ${it.message}" }
                    )
                }
                .onFailure { _message.value = "恢复失败: ${it.message}" }
        }
    }

    /** 条件命中的节点数，用于 UI 预览（与运行期一致，排除信息伪节点）。 */
    fun matchCount(expr: TagExpr?): Int =
        _nodes.value.count { node ->
            !ProxyCatalog.isInfoNode(node.name) && tagRepo.matches(_tags.value, expr, node)
        }

    fun countTag(tag: NodeTag): Int =
        _nodes.value.count { node ->
            !ProxyCatalog.isInfoNode(node.name) &&
                tagRepo.matches(_tags.value, TagExpr.Ref(tag.id), node)
        }

    fun saveTemplate(name: String, expr: TagExpr) {
        viewModelScope.launch {
            templateRepo.save(name, expr)
                .onSuccess { _message.value = "模板已保存" }
                .onFailure { _message.value = "模板保存失败: ${it.message}" }
        }
    }

    fun deleteTemplate(id: String) {
        viewModelScope.launch { templateRepo.delete(id) }
    }

    fun renameTemplate(id: String, name: String) {
        viewModelScope.launch {
            templateRepo.rename(id, name)
                .onSuccess { _message.value = "模板已重命名" }
                .onFailure { _message.value = "重命名失败: ${it.message}" }
        }
    }

    fun moveTemplate(id: String, up: Boolean) {
        viewModelScope.launch { templateRepo.move(id, up) }
    }

    fun exportBackup() {
        viewModelScope.launch {
            runCatching { backupService.export() }
                .onSuccess {
                    _backupJson.value = it
                    _backupMessage.value = null
                }
                .onFailure { _backupMessage.value = "导出失败: ${it.message}" }
        }
    }

    fun importBackup(raw: String, merge: Boolean) {
        viewModelScope.launch {
            _busy.value = true
            _backupMessage.value = if (merge) "正在合并导入…" else "正在覆盖导入…"
            backupService.import(raw, merge)
                .onSuccess { summary ->
                    refresh()
                    val applied = applyPolicies()
                    _backupMessage.value = applied.fold(
                        onSuccess = {
                            "已导入 ${summary.policies} 条策略、${summary.tags} 个标签、${summary.templates} 个模板"
                        },
                        onFailure = {
                            "已导入 ${summary.policies} 条策略，但应用失败: ${it.message}"
                        }
                    )
                }
                .onFailure { _backupMessage.value = "导入失败: ${it.message}" }
            _busy.value = false
        }
    }

    fun matchNodes(expr: TagExpr?): List<NodeInfo> =
        _nodes.value.filter { node ->
            !ProxyCatalog.isInfoNode(node.name) && tagRepo.matches(_tags.value, expr, node)
        }
}
