package com.mihomo.gateway.ui.rules

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.policy.DevicePolicyRepository
import com.mihomo.gateway.data.repo.RuleRepository
import com.mihomo.gateway.di.AppContainer
import com.mihomo.gateway.model.CustomRule
import com.mihomo.gateway.model.DeviceRoutingMode
import com.mihomo.gateway.model.RuleInfo
import com.mihomo.gateway.model.RuleKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val HIDDEN_TARGETS = setOf("COMPATIBLE", "PASS", "PASS-RULE", "REJECT-DROP")

data class RulesUiState(
    val builtIn: List<RuleInfo> = emptyList(),
    val custom: List<CustomRule> = emptyList(),
    val conflicts: Set<String> = emptySet(),
    val targets: List<String> = emptyList(),
    val mode: String = "rule",
    val loading: Boolean = true,
    val applying: Boolean = false,
    /** 当前规则与上一次成功应用时的快照是否不同。 */
    val dirty: Boolean = false,
    val error: String? = null,
    val message: String? = null
)

class RulesViewModel(
    private val api: MihomoApi = AppContainer.api,
    private val ruleRepository: RuleRepository = AppContainer.rules,
    private val devicePolicies: DevicePolicyRepository = AppContainer.devicePolicies
) : ViewModel() {

    private val _state = MutableStateFlow(RulesUiState())
    val state: StateFlow<RulesUiState> = _state.asStateFlow()

    /** 上一次成功应用时的规则快照，用于判断「有无未应用的改动」。 */
    private var appliedSnapshot: List<CustomRule> = ruleRepository.rules.value

    /** 已处理的 apply 序号，避免初始值为 0 的首次发射误清空 dirty。 */
    private var seenApplyGeneration: Long = 0L

    init {
        viewModelScope.launch {
            ruleRepository.applyState.collect { applied ->
                if (applied.generation == seenApplyGeneration) return@collect
                seenApplyGeneration = applied.generation
                appliedSnapshot = applied.rules
                _state.value = _state.value.copy(
                    dirty = _state.value.custom != appliedSnapshot
                )
            }
        }
        viewModelScope.launch {
            ruleRepository.rules.collect { list ->
                _state.value = _state.value.copy(
                    custom = list,
                    dirty = list != appliedSnapshot
                )
            }
        }
        load()
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null)
    }

    fun load() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            val builtIn = api.rules().getOrElse {
                _state.value = _state.value.copy(loading = false, error = it.message)
                return@launch
            }
            val proxies = api.proxies().getOrNull().orEmpty()
            val targets = buildList {
                add("DIRECT")
                add("REJECT")
                // __dev_* 是设备策略生成的内部出口组（根组 / 优先 / 回落），
                // 按设备 MAC 生效，不应该出现在域名规则的“目标策略”里。
                proxies.filter {
                    it.isGroup &&
                        it.name !in HIDDEN_TARGETS &&
                        !it.name.startsWith("__dev_") &&
                        !it.name.startsWith("__dom_")
                }.forEach { add(it.name) }
                proxies.filter {
                    !it.isGroup &&
                        !it.name.startsWith("剩余流量") &&
                        !it.name.startsWith("套餐到期")
                }.take(80).forEach { add(it.name) }
            }.distinct()
            val mode = api.configs().getOrNull()?.mode ?: "rule"
            val conflicts = ruleRepository.conflicts()
            val appliedLines = ruleRepository.appliedRuleLines()
            val enabledLines = ruleRepository.rules.value
                .filter { it.enabled }
                .map { it.toRuleLine() }
            val applied = appliedLines == enabledLines
            appliedSnapshot = if (applied) ruleRepository.rules.value else emptyList()
            _state.value = RulesUiState(
                builtIn = builtIn,
                custom = ruleRepository.rules.value,
                conflicts = conflicts,
                targets = targets,
                mode = mode,
                loading = false,
                dirty = !applied
            )
        }
    }

    fun add(kind: RuleKind, value: String, target: String, noResolve: Boolean): Result<Unit> =
        ruleRepository.add(kind, value, target, noResolve)
            .onSuccess { _state.value = _state.value.copy(message = "已添加，记得点右上角「应用」") }
            .onFailure { _state.value = _state.value.copy(message = "添加失败: ${it.message}") }

    fun addTemplate(name: String) {
        val items = TEMPLATES[name] ?: return
        val failures = mutableListOf<String>()
        items.forEach { (kind, value, target) ->
            ruleRepository.add(kind, value, target, kind.needsNoResolve)
                .onFailure { failures += "$value: ${it.message}" }
        }
        val added = items.size - failures.size
        _state.value = _state.value.copy(
            message = buildString {
                append("已添加模板「$name」$added 条，记得点右上角「应用」")
                if (failures.isNotEmpty()) append("；失败 ${failures.size} 条: ").append(failures.first())
            }
        )
    }

    companion object {
        val TEMPLATE_NAMES = listOf("绕过局域网", "广告拦截", "常用直连")

        private val TEMPLATE_DESCRIPTIONS = mapOf(
            "绕过局域网" to "私有网段与 .local / .lan 域名直连",
            "广告拦截" to "常见广告域名走 REJECT",
            "常用直连" to "国内常用站点直连"
        )

        fun templateDescription(name: String): String = TEMPLATE_DESCRIPTIONS[name].orEmpty()

        fun templateCount(name: String): Int = TEMPLATES[name]?.size ?: 0

        private val TEMPLATES: Map<String, List<Triple<RuleKind, String, String>>> = mapOf(
            "绕过局域网" to listOf(
                Triple(RuleKind.SRC_IP_CIDR, "192.168.0.0/16", "DIRECT"),
                Triple(RuleKind.SRC_IP_CIDR, "10.0.0.0/8", "DIRECT"),
                Triple(RuleKind.SRC_IP_CIDR, "172.16.0.0/12", "DIRECT"),
                Triple(RuleKind.DOMAIN_SUFFIX, "local", "DIRECT"),
                Triple(RuleKind.DOMAIN_SUFFIX, "lan", "DIRECT")
            ),
            "广告拦截" to listOf(
                Triple(RuleKind.DOMAIN_KEYWORD, "doubleclick", "REJECT"),
                Triple(RuleKind.DOMAIN_SUFFIX, "googlesyndication.com", "REJECT"),
                Triple(RuleKind.DOMAIN_SUFFIX, "adservice.google.com", "REJECT"),
                Triple(RuleKind.DOMAIN_SUFFIX, "ads.youtube.com", "REJECT")
            ),
            "常用直连" to listOf(
                Triple(RuleKind.DOMAIN_SUFFIX, "cn", "DIRECT"),
                Triple(RuleKind.DOMAIN_SUFFIX, "qq.com", "DIRECT"),
                Triple(RuleKind.DOMAIN_SUFFIX, "taobao.com", "DIRECT"),
                Triple(RuleKind.DOMAIN_SUFFIX, "bilibili.com", "DIRECT")
            )
        )
    }

    fun setEnabled(rule: CustomRule, enabled: Boolean) {
        ruleRepository.update(rule.copy(enabled = enabled))
    }

    fun update(rule: CustomRule): Result<Unit> =
        ruleRepository.update(rule)
            .onSuccess { _state.value = _state.value.copy(message = "已修改，记得点右上角「应用」") }
            .onFailure { _state.value = _state.value.copy(message = "修改失败: ${it.message}") }

    fun delete(id: String) {
        ruleRepository.delete(id)
        _state.value = _state.value.copy(message = "已删除，记得点右上角「应用」")
    }

    fun move(id: String, up: Boolean) {
        ruleRepository.move(id, up)
    }

    fun apply() {
        if (_state.value.applying) return
        viewModelScope.launch {
            _state.value = _state.value.copy(applying = true, message = null)
            val result = ruleRepository.apply()
            var policyNote = ""
            if (result.isSuccess) {
                appliedSnapshot = ruleRepository.rules.value
                // RULE 模式策略设备的子规则是从全局规则生成的，
                // 自定义规则变化后必须一起重建，否则策略设备仍走旧规则。
                val hasRulePolicies = runCatching {
                    devicePolicies.policies.first().any {
                        it.enabled && it.mode == DeviceRoutingMode.RULE
                    }
                }.getOrDefault(false)
                if (hasRulePolicies) {
                    runCatching { devicePolicies.apply() }
                        .onFailure { policyNote = "；策略子规则更新失败: ${it.message}" }
                }
            }
            val conflicts = ruleRepository.conflicts()
            val ok = result.isSuccess
            _state.value = _state.value.copy(
                applying = false,
                dirty = if (ok) false else _state.value.dirty,
                message = result.getOrElse { "应用失败: ${it.message}" } + policyNote,
                conflicts = conflicts
            )
        }
    }
}
