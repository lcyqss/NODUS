package com.mihomo.gateway.data.policy

import com.mihomo.gateway.core.AppConfig
import com.mihomo.gateway.data.repo.ProxyRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class SelectorPlan(
    val prefix: String,
    val primaryNodes: List<String>,
    val fallbackNodes: List<String>,
    val maxDelayMs: Int = 0
)

data class SelectorGroups(
    val groups: List<PolicyGroup>,
    val target: String?,
    val primaryGroup: String?,
    val fallbackGroup: String?,
    val rootGroup: String?
)

/**
 * 设备策略/域名策略共用的主组、回落组、根组生成器。
 */
object SelectorCompiler {

    const val PRIMARY_SUFFIX = "_p"
    const val FALLBACK_SUFFIX = "_f"

    fun compile(plan: SelectorPlan): SelectorGroups {
        val primary = plan.primaryNodes.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val fallback = plan.fallbackNodes.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val groups = mutableListOf<PolicyGroup>()

        val primaryGroup = if (primary.isNotEmpty()) "${plan.prefix}$PRIMARY_SUFFIX" else null
        val fallbackGroup = if (fallback.isNotEmpty()) "${plan.prefix}$FALLBACK_SUFFIX" else null

        if (primaryGroup != null) {
            groups += PolicyGroup(primaryGroup, PolicyGroupType.URL_TEST, primary)
        }
        if (fallbackGroup != null) {
            groups += PolicyGroup(fallbackGroup, PolicyGroupType.URL_TEST, fallback)
        }

        val both = primaryGroup != null && fallbackGroup != null
        val rootGroup = if (both) plan.prefix else null
        if (both) {
            groups += PolicyGroup(
                rootGroup!!,
                if (plan.maxDelayMs > 0) PolicyGroupType.SELECT else PolicyGroupType.FALLBACK,
                listOf(primaryGroup!!, fallbackGroup!!),
                60
            )
        }

        val target = when {
            both -> rootGroup
            primaryGroup != null -> primaryGroup
            fallbackGroup != null -> fallbackGroup
            else -> null
        }

        return SelectorGroups(
            groups = groups,
            target = target,
            primaryGroup = primaryGroup,
            fallbackGroup = fallbackGroup,
            rootGroup = rootGroup
        )
    }
}

data class SelectorTarget(
    val key: String,
    val rootGroup: String,
    val primaryGroup: String,
    val fallbackGroup: String,
    val maxDelayMs: Int,
    val intervalSec: Int
)

/**
 * 设备/域名共用的延迟切换器：只处理 strategy=LATENCY 的策略。
 */
class SelectorEvaluator(
    private val proxies: ProxyRepository
) {

    private val lastEvaluated = mutableMapOf<String, Long>()
    private val lastSwitched = mutableMapOf<String, Long>()

    suspend fun evaluate(
        targets: List<SelectorTarget>,
        defaultIntervalSec: Int,
        now: Long = System.currentTimeMillis()
    ): Int = withContext(Dispatchers.IO) {
        var changed = 0
        val activeTargets = targets.filter {
            it.maxDelayMs > 0 && it.primaryGroup.isNotBlank() && it.fallbackGroup.isNotBlank()
        }
        if (activeTargets.isEmpty()) return@withContext 0
        val currentSelection = proxies.snapshot().getOrNull()
            ?.nodes
            ?.associate { it.name to it.now }
        activeTargets.forEach { target ->
            val interval = target.intervalSec.takeIf { it > 0 }
                ?: defaultIntervalSec.coerceIn(30, 300)
            if (now - (lastEvaluated[target.key] ?: 0L) < interval * 1000L) {
                return@forEach
            }
            lastEvaluated[target.key] = now

            // 延迟探测失败时保持现状，不能把瞬时 API 错误误判为“主组不可用”
            val delayResult = proxies.groupDelay(target.primaryGroup)
            if (delayResult.isFailure) return@forEach
            val delays = delayResult.getOrThrow()
            val best = delays.values.filter { it > 0 }.minOrNull() ?: -1
            val desired = if (best in 1..target.maxDelayMs) target.primaryGroup else target.fallbackGroup

            // 已经选中目标组时不重复调用 select，也不重置防抖计时
            val current = currentSelection?.get(target.rootGroup)
            if (current != null && current == desired) return@forEach

            // 防抖：同一策略 60 秒内最多切换一次
            if (now - (lastSwitched[target.key] ?: 0L) < 60_000L) {
                return@forEach
            }
            if (proxies.select(target.rootGroup, desired).isSuccess) {
                lastSwitched[target.key] = now
                changed++
            }
        }
        changed
    }

    fun invalidate() {
        lastEvaluated.clear()
        lastSwitched.clear()
    }
}
