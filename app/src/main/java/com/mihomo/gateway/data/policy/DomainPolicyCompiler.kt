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

            val targetName = if (policy.mode == DomainTargetMode.SELECTOR) {
                val compiled = SelectorCompiler.compile(
                    SelectorPlan(
                        prefix = policy.groupName,
                        primaryNodes = resolved.primaryNodes,
                        fallbackNodes = resolved.fallbackNodes,
                        maxDelayMs = policy.maxDelayMs
                    )
                )
                groups += GroupFactory.renderAll(compiled.groups)
                compiled.target ?: return@forEach
            } else {
                resolved.targetName
            }

            val policyRules = policy.toPolicyRules(targetName).map { it.toRuleLine() }
            if (policyRules.isEmpty()) return@forEach
            rules += policyRules
        }

        return DomainContribution(groups = groups, rules = rules)
    }
}
