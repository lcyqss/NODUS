package com.mihomo.gateway.data.repo

import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.store.RuleSnapshotStore
import com.mihomo.gateway.data.store.RuleStore
import com.mihomo.gateway.model.CustomRule
import com.mihomo.gateway.model.RuleInfo
import com.mihomo.gateway.model.RuleKind
import com.mihomo.gateway.model.displayRuleType
import com.mihomo.gateway.model.ruleMatchKey
import com.mihomo.gateway.model.validateRuleInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** 最近一次成功应用时的规则快照；generation 变化表示外部完成了 apply。 */
data class RulesApplyState(
    val generation: Long = 0L,
    val rules: List<CustomRule> = emptyList()
)

interface RuleRepository {
    val rules: StateFlow<List<CustomRule>>

    /** 供规则页之外的调用方（恢复备份、订阅切换）同步「已应用」状态。 */
    val applyState: StateFlow<RulesApplyState>
    fun add(kind: RuleKind, value: String, target: String, noResolve: Boolean): Result<Unit>
    fun update(rule: CustomRule): Result<Unit>
    /** 用备份中的规则整体替换现有规则（保留顺序与 enabled/noResolve）。 */
    fun replaceAll(rules: List<CustomRule>): Result<Unit>
    fun delete(id: String): Result<Unit>
    fun move(id: String, up: Boolean): Result<Unit>

    /** 读取 config.yaml 中当前已注入的自定义规则行（不含标记）。 */
    suspend fun appliedRuleLines(): List<String>

    /** 与订阅自带规则重复（同类型同内容）的规则 key 集合。 */
    suspend fun conflicts(): Set<String>

    /** 与订阅规则重复的规则 key → 匹配到的订阅规则描述。 */
    suspend fun conflictDetails(): Map<String, String> = emptyMap()

    /** 由统一 ConfigCoordinator 写入后，同步「已应用」快照。 */
    fun markApplied()
}

class RuleRepositoryImpl(
    private val api: MihomoApi,
    private val store: RuleStore,
    private val snapshot: RuleSnapshotStore
) : RuleRepository {

    override val rules: StateFlow<List<CustomRule>> = store.rules

    private val _applyState = MutableStateFlow(RulesApplyState())
    override val applyState: StateFlow<RulesApplyState> = _applyState

    override fun add(kind: RuleKind, value: String, target: String, noResolve: Boolean): Result<Unit> {
        val trimmed = value.trim()
        validateRuleInput(kind, trimmed, target)?.let { return Result.failure(IllegalArgumentException(it)) }
        return store.add(store.newRule(kind, trimmed, target.trim(), noResolve)).map { Unit }
    }

    override fun update(rule: CustomRule): Result<Unit> {
        validateRuleInput(rule.kind, rule.value.trim(), rule.target)?.let {
            return Result.failure(IllegalArgumentException(it))
        }
        return store.update(rule.copy(value = rule.value.trim(), target = rule.target.trim()))
            .map { Unit }
    }

    override fun replaceAll(rules: List<CustomRule>): Result<Unit> {
        rules.forEachIndexed { index, rule ->
            validateRuleInput(rule.kind, rule.value.trim(), rule.target.trim())?.let {
                return Result.failure(IllegalArgumentException("第 ${index + 1} 条规则无效: $it"))
            }
        }
        return store.replace(rules.map { it.copy(value = it.value.trim(), target = it.target.trim()) })
            .map { Unit }
    }

    override fun delete(id: String): Result<Unit> = store.delete(id).map { Unit }

    override fun move(id: String, up: Boolean): Result<Unit> = store.move(id, up).map { Unit }

    override suspend fun appliedRuleLines(): List<String> = snapshot.read()

    override fun markApplied() {
        _applyState.value = RulesApplyState(
            generation = _applyState.value.generation + 1,
            rules = store.rules.value
        )
    }

    override suspend fun conflictDetails(): Map<String, String> =
        computeRuleConflicts(
            finalRules = api.rules().getOrNull().orEmpty(),
            appliedRuleLines = snapshot.read(),
            customRules = store.rules.value
        )

    override suspend fun conflicts(): Set<String> = conflictDetails().keys

}

/**
 * 计算自定义规则与订阅/域名策略规则的重复项：
 * 最终规则包含已应用自定义规则本身，先按已应用快照逐条扣除，剩余匹配才来自订阅或域名策略。
 */
internal fun computeRuleConflicts(
    finalRules: List<RuleInfo>,
    appliedRuleLines: List<String>,
    customRules: List<CustomRule>
): Map<String, String> {
    val remaining = finalRules.toMutableList()
    appliedRuleLines.forEach { line ->
        val parts = line.split(',', limit = 3)
        if (parts.size >= 2) {
            val key = ruleMatchKey(parts[0], parts[1])
            val index = remaining.indexOfFirst { ruleMatchKey(it.type, it.payload) == key }
            if (index >= 0) remaining.removeAt(index)
        }
    }
    return customRules.mapNotNull { rule ->
        val key = rule.key()
        val matched = remaining.firstOrNull { ruleMatchKey(it.type, it.payload) == key }
            ?: return@mapNotNull null
        key to "${displayRuleType(matched.type)},${matched.payload} → ${matched.proxy}"
    }.toMap()
}

