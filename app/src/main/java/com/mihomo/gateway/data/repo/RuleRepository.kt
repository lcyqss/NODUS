package com.mihomo.gateway.data.repo

import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.store.RuleSnapshotStore
import com.mihomo.gateway.data.store.RuleStore
import com.mihomo.gateway.model.CustomRule
import com.mihomo.gateway.model.RuleKind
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
        validate(kind, trimmed, target)?.let { return Result.failure(IllegalArgumentException(it)) }
        return store.add(store.newRule(kind, trimmed, target.trim(), noResolve)).map { Unit }
    }

    override fun update(rule: CustomRule): Result<Unit> {
        validate(rule.kind, rule.value.trim(), rule.target)?.let {
            return Result.failure(IllegalArgumentException(it))
        }
        return store.update(rule.copy(value = rule.value.trim(), target = rule.target.trim()))
            .map { Unit }
    }

    override fun replaceAll(rules: List<CustomRule>): Result<Unit> {
        rules.forEachIndexed { index, rule ->
            validate(rule.kind, rule.value.trim(), rule.target.trim())?.let {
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

    override suspend fun conflicts(): Set<String> {
        val builtIn = api.rules().getOrNull().orEmpty()
            .map { it.type.uppercase() + "|" + it.payload }
            .toSet()
        return store.rules.value
            .map { it.key().uppercase() }
            .filter { builtIn.contains(it) }
            .toSet()
    }

    private fun validate(kind: RuleKind, value: String, target: String): String? {
        if (value.isBlank()) return "内容不能为空"
        if (target.isBlank()) return "目标策略不能为空"
        return when (kind) {
            RuleKind.IP_CIDR, RuleKind.SRC_IP_CIDR ->
                if (!value.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}/\\d{1,2}$"))) {
                    "IPv4 网段格式不正确"
                } else {
                    null
                }
            RuleKind.IP_CIDR6 ->
                if (!value.contains(":") || !value.contains("/")) "IPv6 网段格式不正确" else null
            RuleKind.DOMAIN, RuleKind.DOMAIN_SUFFIX ->
                if (value.contains(" ")) "域名不能包含空格" else null
            else -> null
        }
    }

}

