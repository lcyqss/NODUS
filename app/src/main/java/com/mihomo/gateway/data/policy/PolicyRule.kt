package com.mihomo.gateway.data.policy

import com.mihomo.gateway.model.CustomRule
import com.mihomo.gateway.model.DomainMatchKind
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.RuleKind

enum class PolicyScope { ALL, NORMAL, DEVICE }

sealed interface PolicyMatch {
    val wire: String
    val value: String
    val noResolve: Boolean

    data class Domain(
        val kind: DomainMatchKind,
        override val value: String
    ) : PolicyMatch {
        override val wire: String get() = kind.wire
        override val noResolve: Boolean get() = false
    }

    data class Ip(
        val kind: RuleKind,
        override val value: String,
        override val noResolve: Boolean
    ) : PolicyMatch {
        override val wire: String get() = kind.wire
    }
}

sealed interface PolicyTarget {
    val wire: String

    data object Direct : PolicyTarget {
        override val wire: String get() = "DIRECT"
    }

    data object Reject : PolicyTarget {
        override val wire: String get() = "REJECT"
    }

    data class Named(val name: String) : PolicyTarget {
        override val wire: String get() = name
    }
}

/**
 * 统一策略规则：所有来源最终都归一为
 * scope + match + target + order。
 */
data class PolicyRule(
    val id: String,
    val scope: PolicyScope,
    val match: PolicyMatch,
    val target: PolicyTarget,
    val enabled: Boolean = true,
    val order: Int = 0
) {
    fun toRuleLine(): String = buildString {
        append(match.wire).append(',').append(match.value).append(',').append(target.wire)
        if (match.noResolve) append(",no-resolve")
    }

    /** 将旧版模板节点别名目标映射回当前规范节点名，保证已保存自定义规则继续命中。 */
    fun withCanonicalTarget(aliases: Map<String, String>): PolicyRule {
        val named = target as? PolicyTarget.Named ?: return this
        val mapped = aliases[named.name] ?: return this
        return copy(target = PolicyTarget.Named(mapped))
    }
}

object PolicyRuleCompiler {
    fun lines(rules: List<PolicyRule>, scope: PolicyScope? = null): List<String> =
        rules.asSequence()
            .filter { it.enabled }
            .filter { scope == null || it.scope == scope }
            .sortedBy { it.order }
            .map { it.toRuleLine() }
            .toList()
}

fun CustomRule.toPolicyRule(): PolicyRule {
    val match = when (kind) {
        RuleKind.DOMAIN -> PolicyMatch.Domain(DomainMatchKind.DOMAIN, value)
        RuleKind.DOMAIN_SUFFIX -> PolicyMatch.Domain(DomainMatchKind.SUFFIX, value)
        RuleKind.DOMAIN_KEYWORD -> PolicyMatch.Domain(DomainMatchKind.KEYWORD, value)
        else -> PolicyMatch.Ip(kind, value, noResolve || kind.needsNoResolve)
    }
    val target = when (target.trim().uppercase()) {
        "DIRECT" -> PolicyTarget.Direct
        "REJECT" -> PolicyTarget.Reject
        else -> PolicyTarget.Named(target.trim())
    }
    return PolicyRule(
        id = id,
        scope = PolicyScope.ALL,
        match = match,
        target = target,
        enabled = enabled
    )
}

fun DomainPolicy.toPolicyRules(targetName: String): List<PolicyRule> =
    patterns.mapIndexedNotNull { index, pattern ->
        val value = pattern.value.trim().trimStart('.')
        if (value.isBlank() || value.contains(',') || value.any { it.isWhitespace() }) {
            return@mapIndexedNotNull null
        }
        PolicyRule(
            id = "$id-$index",
            scope = PolicyScope.NORMAL,
            match = PolicyMatch.Domain(pattern.kind, value),
            target = PolicyTarget.Named(targetName),
            enabled = enabled,
            order = order * 100 + index
        )
    }
