package com.mihomo.gateway.ui.domain

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mihomo.gateway.data.catalog.NodeInfo
import com.mihomo.gateway.data.config.ConfigCommit
import com.mihomo.gateway.di.AppContainer
import com.mihomo.gateway.model.ConditionTemplate
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.DomainPolicyCodec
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
    val tags: List<NodeTag> = emptyList(),
    val templates: List<ConditionTemplate> = emptyList(),
    val nodes: List<NodeInfo> = emptyList(),
    val busy: Boolean = false,
    val message: String? = null
)

class DomainPolicyViewModel : ViewModel() {

    private val repo = AppContainer.domainPolicies
    private val settings = AppContainer.settings
    private val catalog = AppContainer.nodeCatalog
    private val tags = AppContainer.nodeTags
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
            val nodes = runCatching { catalog.nodes() }.getOrDefault(emptyList())
            val allTags = runCatching { tags.allTags(nodes) }.getOrDefault(emptyList())
            val targets = runCatching { repo.existingTargets() }.getOrDefault(emptyList())
            _state.value = _state.value.copy(
                nodes = nodes,
                tags = allTags,
                targets = targets
            )
        }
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

    fun clearMessage() {
        _state.value = _state.value.copy(message = null)
    }

    fun newPolicy(): DomainPolicy = DomainPolicy(
        id = UUID.randomUUID().toString(),
        patterns = listOf(com.mihomo.gateway.model.DomainPattern())
    )
}
