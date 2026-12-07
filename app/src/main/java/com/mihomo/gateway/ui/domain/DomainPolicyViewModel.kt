package com.mihomo.gateway.ui.domain

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mihomo.gateway.data.catalog.NodeInfo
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
                !it.name.startsWith("剩余流量") &&
                !it.name.startsWith("套餐到期") &&
                tags.matches(s.tags, expr, it)
        }
    }

    fun save(policy: DomainPolicy) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true, message = null)
            val result = repo.save(policy)
            _state.value = _state.value.copy(
                busy = false,
                message = result.fold({ it }, { it.message })
            )
            refresh()
        }
    }

    fun delete(policy: DomainPolicy) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            val result = repo.delete(policy.id)
            _state.value = _state.value.copy(
                busy = false,
                message = result.fold({ it }, { it.message })
            )
        }
    }

    fun setEnabled(policy: DomainPolicy, enabled: Boolean) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            val result = repo.setEnabled(policy.id, enabled)
            _state.value = _state.value.copy(
                busy = false,
                message = result.fold({ it }, { it.message })
            )
        }
    }

    fun move(policy: DomainPolicy, up: Boolean) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            val result = repo.move(policy.id, up)
            _state.value = _state.value.copy(
                busy = false,
                message = result.fold({ it }, { it.message })
            )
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
