package com.mihomo.gateway.data.policy

import com.mihomo.gateway.model.DevicePolicy
import com.mihomo.gateway.model.DeviceRoutingMode
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.DomainTargetMode
import com.mihomo.gateway.model.RuleInfo
import com.mihomo.gateway.model.matchesHost
import com.mihomo.gateway.model.matchingPattern
import com.mihomo.gateway.model.normalizeRuleType

/** 一次完整策略路径模拟结果：策略来源、路径步骤、规则命中与实际去向。 */
data class PolicyPathResult(
    val source: PolicySource,
    val steps: List<String>,
    val matchedPattern: String = "",
    val matchedRule: RuleInfo? = null,
    val matchedIndex: Int = -1,
    val skipped: List<RuleInfo> = emptyList(),
    val effectiveTarget: String = "",
    val targetRewritten: Boolean = false,
    val rulesEvaluated: Boolean = false
) {
    val uncertain: Boolean get() = skipped.isNotEmpty()
}

/**
 * 在纯规则命中模拟之上补齐设备策略 / 域名策略路径：
 * - 设备直连：绕过 NODUS；
 * - 设备全局：直接走设备策略组，不匹配规则；
 * - 设备规则：使用设备独立规则副本（不含域名策略），目标改写为设备策略组；
 * - 普通设备命中域名策略：域名策略规则位于最终规则最前，直接给出目标或选择器组；
 * - 普通设备无域名策略：按已加载的最终规则顺序匹配。
 */
object PolicyPathSimulator {

    private val KEEP_TARGETS = setOf(
        "DIRECT", "REJECT", "PASS", "REJECT-DROP", "REJECT-TINYGIF", "RETURN"
    )

    fun simulate(
        query: String,
        clientIp: String = "",
        clientMac: String = "",
        rules: List<RuleInfo>,
        devicePolicies: List<DevicePolicy> = emptyList(),
        domainPolicies: List<DomainPolicy> = emptyList()
    ): PolicyPathResult {
        val host = RuleHitSimulator.normalizeHost(query)
        val cleanMac = clientMac.trim().lowercase()
        val source = PolicySourceResolver.resolve(host, cleanMac, devicePolicies, domainPolicies)
        val device = if (cleanMac.isNotEmpty()) {
            devicePolicies.firstOrNull { it.enabled && it.mac.trim().lowercase() == cleanMac }
        } else {
            null
        }

        return when (source.kind) {
            PolicySourceKind.DEVICE_DIRECT -> {
                val label = policyLabel(device)
                PolicyPathResult(
                    source = source,
                    steps = listOf(
                        "命中$label：直连模式",
                        "该设备流量绕过 NODUS 透明代理，不经过规则与策略组。"
                    ),
                    effectiveTarget = "DIRECT"
                )
            }

            PolicySourceKind.DEVICE_POLICY -> {
                val label = policyLabel(device)
                if (device?.mode == DeviceRoutingMode.GLOBAL) {
                    PolicyPathResult(
                        source = source,
                        steps = listOf(
                            "命中$label：全局模式",
                            "所有流量直接交给该设备的策略组，不经过规则匹配。"
                        ),
                        effectiveTarget = "设备策略组"
                    )
                } else {
                    simulateDeviceRuleBranch(query, clientIp, source, label, rules, domainPolicies)
                }
            }

            PolicySourceKind.DOMAIN_POLICY -> {
                val domain = domainPolicies.sortedBy { it.order }
                    .firstOrNull { it.enabled && it.matchesHost(host) }
                if (domain == null) {
                    simulateOrdinary(query, clientIp, rules, source)
                } else {
                    val pattern = domain.matchingPattern(host)?.let {
                        "${it.kind.wire},${it.value.trim().trimStart('.')}"
                    }.orEmpty()
                    val name = domain.displayName
                    if (domain.mode == DomainTargetMode.SELECTOR) {
                        PolicyPathResult(
                            source = source,
                            steps = listOf(
                                "普通设备 → 命中域名策略「$name」：选择器模式",
                                "该规则位于最终规则最前，优先于自定义规则与订阅规则；由域名策略选择器按节点条件自动选路。"
                            ),
                            matchedPattern = pattern,
                            effectiveTarget = "域名策略组（按节点条件自动选择）"
                        )
                    } else {
                        val target = domain.existingTarget.trim().ifBlank { "DIRECT" }
                        PolicyPathResult(
                            source = source,
                            steps = listOf(
                                "普通设备 → 命中域名策略「$name」：指定目标",
                                "该规则位于最终规则最前，优先于自定义规则与订阅规则。"
                            ),
                            matchedPattern = pattern,
                            effectiveTarget = target
                        )
                    }
                }
            }

            PolicySourceKind.ORDINARY -> simulateOrdinary(query, clientIp, rules, source)
        }
    }

    private fun simulateDeviceRuleBranch(
        query: String,
        clientIp: String,
        source: PolicySource,
        label: String,
        rules: List<RuleInfo>,
        domainPolicies: List<DomainPolicy>
    ): PolicyPathResult {
        val branchRules = stripDomainPolicyPrefix(rules, domainPolicies)
        val hit = RuleHitSimulator.simulate(branchRules, query, clientIp)
        val matched = hit.matched
        val rewritten = matched != null && shouldRewriteTarget(matched.proxy)
        val effective = when {
            matched == null -> "设备策略组"
            rewritten -> "设备策略组（原目标 ${matched.proxy} 被改写）"
            else -> matched.proxy
        }
        return PolicyPathResult(
            source = source,
            steps = listOf(
                "命中$label：规则模式",
                "使用该设备的独立规则副本：不包含域名策略，且非直连/拦截规则的目标会改写为该设备的策略组。"
            ),
            matchedRule = matched,
            matchedIndex = hit.matchedIndex,
            skipped = hit.skipped,
            effectiveTarget = effective,
            targetRewritten = rewritten,
            rulesEvaluated = true
        )
    }

    private fun simulateOrdinary(
        query: String,
        clientIp: String,
        rules: List<RuleInfo>,
        source: PolicySource
    ): PolicyPathResult {
        val hit = RuleHitSimulator.simulate(rules, query, clientIp)
        return PolicyPathResult(
            source = source,
            steps = listOf("普通设备，未命中设备策略或域名策略，按最终规则顺序匹配。"),
            matchedRule = hit.matched,
            matchedIndex = hit.matchedIndex,
            skipped = hit.skipped,
            effectiveTarget = hit.matched?.proxy.orEmpty(),
            rulesEvaluated = true
        )
    }

    private fun policyLabel(device: DevicePolicy?): String {
        val name = device?.label?.trim().orEmpty()
        return if (name.isBlank()) "设备策略" else "设备策略「$name」"
    }

    private fun shouldRewriteTarget(target: String): Boolean {
        val upper = target.trim().uppercase()
        return upper.isNotEmpty() && upper !in KEEP_TARGETS && !upper.startsWith("__DEV_")
    }

    /**
     * 去除最终规则头部由已启用域名策略生成的规则。
     * 域名策略规则总是按策略顺序逐个 pattern 注入到规则最前；若当前已加载规则尚未包含这些规则，
     * 则仅剥离能按顺序匹配上的前缀，避免误删订阅或自定义规则。
     */
    fun stripDomainPolicyPrefix(
        rules: List<RuleInfo>,
        domainPolicies: List<DomainPolicy>
    ): List<RuleInfo> {
        val expected = domainPolicies
            .sortedBy { it.order }
            .filter { it.enabled }
            .flatMap { policy ->
                policy.patterns.mapNotNull { pattern ->
                    val value = pattern.value.trim().trimStart('.')
                    if (value.isBlank() || value.contains(',') || value.any { it.isWhitespace() }) {
                        null
                    } else {
                        normalizeRuleType(pattern.kind.wire) to value.lowercase()
                    }
                }
            }
        var matched = 0
        while (matched < expected.size && matched < rules.size) {
            val rule = rules[matched]
            val actual = normalizeRuleType(rule.type) to rule.payload.trim().lowercase()
            if (actual != expected[matched]) break
            matched++
        }
        return if (matched == 0) rules else rules.drop(matched)
    }
}
