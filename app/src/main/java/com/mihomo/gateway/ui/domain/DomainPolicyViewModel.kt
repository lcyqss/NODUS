package com.mihomo.gateway.ui.domain

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mihomo.gateway.data.catalog.NodeInfo
import com.mihomo.gateway.data.config.ConfigCommit
import com.mihomo.gateway.data.policy.SelectorCompiler
import com.mihomo.gateway.data.store.BranchSnapshot
import com.mihomo.gateway.di.AppContainer
import com.mihomo.gateway.data.store.BranchIds
import com.mihomo.gateway.model.ConditionTemplate
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.DomainPolicyCodec
import com.mihomo.gateway.model.DomainTargetMode
import com.mihomo.gateway.model.NodeTag
import com.mihomo.gateway.model.TagExpr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID

data class DomainPolicyUiState(
    val policies: List<DomainPolicy> = emptyList(),
    val targets: List<String> = emptyList(),
    val targetLabels: Map<String, String> = emptyMap(),
    val tags: List<NodeTag> = emptyList(),
    val templates: List<ConditionTemplate> = emptyList(),
    val nodes: List<NodeInfo> = emptyList(),
    val activeNodes: Map<String, String> = emptyMap(),
    val branchStatuses: Map<String, BranchSnapshot> = emptyMap(),
    val busy: Boolean = false,
    val message: String? = null
)

class DomainPolicyViewModel : ViewModel() {

    private val repo = AppContainer.domainPolicies
    private val settings = AppContainer.settings
    private val proxies = AppContainer.proxies
    private val catalog = AppContainer.nodeCatalog
    private val tags = AppContainer.nodeTags
    private val branchSnapshots = AppContainer.branchSnapshots
    private val conditionTemplates = AppContainer.conditionTemplates
    private val configCoordinator = AppContainer.configCoordinator

    private val _state = MutableStateFlow(DomainPolicyUiState())
    val state: StateFlow<DomainPolicyUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            settings.settings.collect { s ->
                _state.value = _state.value.copy(
                    policies = DomainPolicyCodec.decode(s.domainPolicies).sortedBy { it.order }
                )
            }
        }
        viewModelScope.launch {
            conditionTemplates.templates.collect { list ->
                _state.value = _state.value.copy(templates = list)
            }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val pool = runCatching { catalog.snapshot() }
                .getOrDefault(com.mihomo.gateway.data.catalog.NodePoolSnapshot())
            val nodes = pool.nodes
            val allTags = runCatching { tags.allTags(nodes) }.getOrDefault(emptyList())
            val targets = runCatching { repo.existingTargets() }.getOrDefault(emptyList())
            val targetLabels = proxies.snapshot().getOrNull()?.displayNames.orEmpty()
            val policies = DomainPolicyCodec.decode(settings.settings.first().domainPolicies)
                .sortedBy { it.order }
                .map { policy ->
                    if (policy.mode == DomainTargetMode.EXISTING) {
                        policy.copy(existingTarget = pool.canonicalName(policy.existingTarget))
                    } else {
                        policy
                    }
                }
            _state.value = _state.value.copy(
                policies = policies,
                nodes = nodes,
                tags = allTags,
                targets = targets,
                targetLabels = targetLabels,
                activeNodes = loadActiveNodes(policies),
                branchStatuses = loadBranchStatuses()
            )
        }
    }

    /** 解析每条启用策略当前实际生效的出口节点，供策略卡片展示。 */
    private suspend fun loadActiveNodes(policies: List<DomainPolicy>): Map<String, String> {
        if (policies.isEmpty()) return emptyMap()
        val snapshot = proxies.snapshot().getOrNull() ?: return emptyMap()
        return policies.mapNotNull { policy ->
            if (!policy.enabled) return@mapNotNull null
            val candidates = when (policy.mode) {
                DomainTargetMode.EXISTING -> listOf(policy.existingTarget)
                DomainTargetMode.SELECTOR -> listOf(
                    policy.groupName,
                    policy.groupName + SelectorCompiler.PRIMARY_SUFFIX,
                    policy.groupName + SelectorCompiler.FALLBACK_SUFFIX
                )
            }
            val raw = candidates.firstNotNullOfOrNull { snapshot.resolveNodeFromGroup(it) }
                ?: return@mapNotNull null
            policy.id to snapshot.label(raw)
        }.toMap()
    }

    fun matchNodes(expr: TagExpr?): List<NodeInfo> {
        val s = _state.value
        return s.nodes.filter {
            it.name.isNotBlank() &&
                !com.mihomo.gateway.data.policy.ProxyCatalog.isInfoNode(it.name) &&
                tags.matches(s.tags, expr, it)
        }
    }

    fun save(policy: DomainPolicy) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, message = null)
            val saved = repo.save(policy)
            _state.value = _state.value.copy(
                busy = false,
                message = if (saved.isFailure) "保存失败: ${saved.exceptionOrNull()?.message}"
                else applyPolicies()
            )
            refresh()
        }
    }

    fun delete(policy: DomainPolicy) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            val deleted = repo.delete(policy.id)
            _state.value = _state.value.copy(
                busy = false,
                message = if (deleted.isFailure) "删除失败: ${deleted.exceptionOrNull()?.message}"
                else applyPolicies()
            )
            refresh()
        }
    }

    fun setEnabled(policy: DomainPolicy, enabled: Boolean) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            val saved = repo.setEnabled(policy.id, enabled)
            _state.value = _state.value.copy(
                busy = false,
                message = if (saved.isFailure) "保存失败: ${saved.exceptionOrNull()?.message}"
                else applyPolicies()
            )
            refresh()
        }
    }

    fun move(policy: DomainPolicy, up: Boolean) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            val moved = repo.move(policy.id, up)
            _state.value = _state.value.copy(
                busy = false,
                message = if (moved.isFailure) "保存失败: ${moved.exceptionOrNull()?.message}"
                else applyPolicies()
            )
            refresh()
        }
    }

    private suspend fun applyPolicies(): String {
        val result = configCoordinator.apply("域名策略")
        return result.fold(
            onSuccess = { commit ->
                when (commit) {
                    ConfigCommit.Unchanged -> "域名策略未变化"
                    is ConfigCommit.Applied ->
                        if (commit.reloaded) "域名策略已生效" else "已写入配置（内核未运行）"
                }
            },
            onFailure = { "应用失败: ${it.message}" }
        )
    }

    fun saveTemplate(name: String, expr: TagExpr) {
        viewModelScope.launch {
            conditionTemplates.save(name, expr)
                .onSuccess { _state.value = _state.value.copy(message = "模板已保存") }
                .onFailure { _state.value = _state.value.copy(message = "模板保存失败: ${it.message}") }
        }
    }

    fun deleteTemplate(id: String) {
        viewModelScope.launch {
            conditionTemplates.delete(id)
            _state.value = _state.value.copy(message = "模板已删除")
        }
    }

    fun refreshBranch(id: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, message = null)
            val refreshed = repo.refreshBranchSnapshot(id)
            val message = if (refreshed.isFailure) {
                "刷新节点失败: ${refreshed.exceptionOrNull()?.message}"
            } else {
                val count = refreshed.getOrDefault(0)
                val applied = configCoordinator.apply("域名策略节点刷新")
                val base = applied.fold(
                    onSuccess = { commit ->
                        when (commit) {
                            ConfigCommit.Unchanged -> "节点候选未变化（$count 个）"
                            is ConfigCommit.Applied ->
                                if (commit.reloaded) "已刷新节点候选（$count 个）"
                                else "节点候选已写入配置，内核未运行（$count 个）"
                        }
                    },
                    onFailure = { "刷新节点后应用失败: ${it.message}" }
                )
                val probe = if (applied.isSuccess) {
                    AppContainer.policyRefresh.probeBranchNow(BranchIds.domain(id))
                } else {
                    null
                }
                base + when (probe) {
                    true -> " · 探测正常"
                    false -> " · 当前无可用节点"
                    null -> ""
                }
            }
            _state.value = _state.value.copy(
                busy = false,
                message = message,
                branchStatuses = loadBranchStatuses()
            )
            refresh()
        }
    }

    private fun loadBranchStatuses(): Map<String, BranchSnapshot> =
        runCatching { branchSnapshots.all().associateBy { it.branchId } }.getOrDefault(emptyMap())

    fun clearMessage() {
        _state.value = _state.value.copy(message = null)
    }

    fun newPolicy(): DomainPolicy = DomainPolicy(
        id = UUID.randomUUID().toString(),
        patterns = listOf(com.mihomo.gateway.model.DomainPattern())
    )
}
