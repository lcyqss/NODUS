package com.mihomo.gateway.ui.rules

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.backup.RuleExportCodec
import com.mihomo.gateway.data.config.ConfigCoordinator
import com.mihomo.gateway.data.policy.ProxyCatalog
import com.mihomo.gateway.data.repo.RuleRepository
import com.mihomo.gateway.di.AppContainer
import com.mihomo.gateway.model.CustomRule
import com.mihomo.gateway.model.RuleInfo
import com.mihomo.gateway.model.RuleKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private val HIDDEN_TARGETS = setOf("COMPATIBLE", "PASS", "PASS-RULE", "REJECT-DROP")

data class RulesUiState(
    val builtIn: List<RuleInfo> = emptyList(),
    val custom: List<CustomRule> = emptyList(),
    val conflicts: Set<String> = emptySet(),
    val targets: List<String> = emptyList(),
    /** 当前订阅实际可用的全部策略目标（含未进入选择器截断列表的节点）；内核不可用时为空。 */
    val knownTargets: Set<String> = emptySet(),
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
    private val configCoordinator: ConfigCoordinator = AppContainer.configCoordinator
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
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null)
    }

    fun load() {
        if (_state.value.applying) return
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            val builtIn = api.rules().getOrElse {
                _state.value = _state.value.copy(loading = false, error = it.message)
                return@launch
            }
            val proxiesResult = api.proxies().getOrNull()
            val proxies = proxiesResult.orEmpty()
            val targets = ProxyCatalog.targetNames(proxies)
            val knownTargets = if (proxiesResult == null) {
                emptySet()
            } else {
                buildSet {
                    addAll(targets)
                    proxies.forEach { if (!it.isGroup && it.name.isNotBlank()) add(it.name) }
                }
            }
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
                knownTargets = knownTargets,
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

    fun exportRules(): String = RuleExportCodec.encode(ruleRepository.rules.value)

    fun importRules(raw: String, replace: Boolean) {
        val decoded = RuleExportCodec.decode(raw).getOrElse {
            _state.value = _state.value.copy(message = "导入失败: ${it.message}")
            return
        }
        val imported = decoded.items.map { item ->
            CustomRule(
                id = java.util.UUID.randomUUID().toString(),
                kind = item.kind,
                value = item.value.trim(),
                target = item.target.trim(),
                enabled = item.enabled,
                noResolve = item.noResolve
            )
        }
        val existing = ruleRepository.rules.value
        val next = if (replace) {
            imported
        } else {
            val keys = existing
                .map { Triple(it.kind, it.value.trim(), it.target.trim()) }
                .toMutableSet()
            existing + imported.filter { keys.add(Triple(it.kind, it.value.trim(), it.target.trim())) }
        }
        val result = ruleRepository.replaceAll(next)
        if (result.isFailure) {
            _state.value = _state.value.copy(message = "导入失败: ${result.exceptionOrNull()?.message}")
            return
        }
        val added = if (replace) imported.size else next.size - existing.size
        val known = _state.value.knownTargets
        val invalid = if (known.isEmpty()) 0 else imported.count { it.target !in known }
        _state.value = _state.value.copy(
            message = buildString {
                append(if (replace) "已覆盖导入 $added 条规则" else "已追加导入 $added 条规则")
                if (decoded.skipped > 0) append("，跳过无效 ${decoded.skipped} 条")
                if (invalid > 0) append("；$invalid 条目标策略当前不存在")
                append("，记得点右上角「应用」")
            }
        )
    }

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
            .onFailure { _state.value = _state.value.copy(message = "保存失败: ${it.message}") }
    }

    fun update(rule: CustomRule): Result<Unit> =
        ruleRepository.update(rule)
            .onSuccess { _state.value = _state.value.copy(message = "已修改，记得点右上角「应用」") }
            .onFailure { _state.value = _state.value.copy(message = "修改失败: ${it.message}") }

    fun delete(id: String) {
        ruleRepository.delete(id)
            .onSuccess { _state.value = _state.value.copy(message = "已删除，记得点右上角「应用」") }
            .onFailure { _state.value = _state.value.copy(message = "删除失败: ${it.message}") }
    }

    fun move(id: String, up: Boolean) {
        ruleRepository.move(id, up)
            .onFailure { _state.value = _state.value.copy(message = "移动失败: ${it.message}") }
    }

    fun apply() {
        if (_state.value.applying) return
        viewModelScope.launch {
            _state.value = _state.value.copy(applying = true, message = null)
            // 规则、设备子规则、域名策略一次编译/写入/reload
            val result = configCoordinator.apply("自定义规则")
            if (result.isSuccess) {
                appliedSnapshot = ruleRepository.rules.value
            }
            val conflicts = ruleRepository.conflicts()
            val ok = result.isSuccess
            val message = if (ok) {
                val count = appliedSnapshot.count { it.enabled }
                val commit = result.getOrNull()
                when (commit) {
                    is com.mihomo.gateway.data.config.ConfigCommit.Applied ->
                        if (commit.reloaded) "已应用 $count 条自定义规则"
                        else "已写入配置，网关启动后生效（$count 条）"
                    com.mihomo.gateway.data.config.ConfigCommit.Unchanged -> "规则配置无变化"
                    null -> "已应用 $count 条自定义规则"
                }
            } else {
                "应用失败: ${result.exceptionOrNull()?.message}"
            }
            _state.value = _state.value.copy(
                applying = false,
                dirty = if (ok) false else _state.value.dirty,
                message = message,
                conflicts = conflicts
            )
        }
    }
}
