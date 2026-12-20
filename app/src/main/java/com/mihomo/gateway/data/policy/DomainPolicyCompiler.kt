package com.mihomo.gateway.data.policy

import com.mihomo.gateway.data.config.DomainContribution
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.DomainTargetMode

/** 域名策略解析后、交给编译器的目标。 */
data class ResolvedDomainTarget(
    val policy: DomainPolicy,
    val targetName: String,
    val primaryNodes: List<String> = emptyList(),
    val fallbackNodes: List<String> = emptyList()
)

/**
 * 域名策略 IR 编译器：使用与设备策略相同的 SelectorCompiler。
 */
object DomainPolicyCompiler {

    fun compile(targets: List<ResolvedDomainTarget>): DomainContribution {
        val groups = mutableListOf<String>()
        val rules = mutableListOf<String>()

        targets.forEach { resolved ->
            val policy = resolved.policy
            if (!policy.enabled) return@forEach

            var newGroups: List<String> = emptyList()
            val targetName = if (policy.mode == DomainTargetMode.SELECTOR) {
                val compiled = SelectorCompiler.compile(
                    SelectorPlan(
                        prefix = policy.groupName,
                        primaryNodes = resolved.primaryNodes,
                        fallbackNodes = resolved.fallbackNodes,
                        maxDelayMs = policy.maxDelayMs
                    )
                )
                newGroups = GroupFactory.renderAll(compiled.groups)
                compiled.target ?: return@forEach
            } else {
                resolved.targetName
            }

            val policyRules = policy.toPolicyRules(targetName).map { it.toRuleLine() }
            if (policyRules.isEmpty()) return@forEach
            // 只有真正产出规则时才写入内部组，避免非法 pattern 留下孤立组
            groups += newGroups
            rules += policyRules
        }

        return DomainContribution(groups = groups, rules = rules)
    }
}
