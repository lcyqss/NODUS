package com.mihomo.gateway.data.policy

import com.mihomo.gateway.data.config.DomainContribution
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.DomainTargetMode

/** 域名策略解析后、交给编译器的目标。 */
data class ResolvedDomainTarget(
    val policy: DomainPolicy,
    val targetName: String,
    val members: List<String> = emptyList()
)

/**
 * 域名策略 IR 编译器：把已解析的域名目标编译为
 * 组 / domain_policy 子规则。
 */
object DomainPolicyCompiler {

    fun compile(targets: List<ResolvedDomainTarget>): DomainContribution {
        val groups = mutableListOf<String>()
        val rules = mutableListOf<String>()

        targets.forEach { resolved ->
            val policy = resolved.policy
            if (!policy.enabled) return@forEach
            if (policy.mode == DomainTargetMode.SELECTOR) {
                if (resolved.members.isEmpty()) return@forEach
                groups += GroupFactory.render(
                    GroupFactory.domainFallback(resolved.targetName, resolved.members)
                )
            }
            val policyRules = policy.toPolicyRules(resolved.targetName).map { it.toRuleLine() }
            if (policyRules.isEmpty()) return@forEach
            rules += policyRules
        }

        return DomainContribution(groups = groups, rules = rules)
    }
}
