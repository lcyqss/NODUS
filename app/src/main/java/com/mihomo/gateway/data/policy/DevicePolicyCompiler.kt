package com.mihomo.gateway.data.policy

import com.mihomo.gateway.core.AppConfig
import com.mihomo.gateway.data.config.DeviceContribution
import com.mihomo.gateway.model.DeviceRoutingMode

/**
 * 设备策略 IR 编译器：把解析好的设备计划编译为
 * 组 / devrule / listener / mac-policy / direct-dns。
 */
object DevicePolicyCompiler {

    const val MAX_DEVICES = 40
    const val REDIR_PORT_BASE = AppConfig.DEVICE_REDIR_PORT_BASE

    fun compile(
        plans: List<PolicyRuntime>,
        globalRules: List<String>,
        portBase: Int = REDIR_PORT_BASE
    ): DeviceContribution {
        val groups = mutableListOf<String>()
        val subRules = mutableListOf<Pair<String, List<String>>>()
        val listeners = mutableListOf<String>()
        val macLines = StringBuilder()
        val directDns = StringBuilder()

        var portIndex = 0
        plans.filter { it.policy.enabled }.forEach { plan ->
            val mode = plan.policy.mode
            val mac = plan.policy.mac.lowercase()
            if (mode == DeviceRoutingMode.DIRECT) {
                plan.ipv6s.forEach { directDns.append(it).append('\n') }
                macLines.append(mac).append('\t').append("direct")
                    .append('\t').append(0).append('\t').append(0)
                    .append('\t').append(plan.ip.orEmpty()).append('\n')
                return@forEach
            }

            if (portIndex >= MAX_DEVICES) return@forEach
            val baseName = "__dev_" + policySlug(plan.policy.id)
            val compiled = SelectorCompiler.compile(
                SelectorPlan(
                    prefix = baseName,
                    primaryNodes = plan.primaryNodes.map { it.name },
                    fallbackNodes = plan.fallbackNodes.map { it.name },
                    maxDelayMs = plan.policy.maxDelayMs
                )
            )
            val target = compiled.target ?: return@forEach
            groups += GroupFactory.renderAll(compiled.groups)

            val port = portBase + portIndex * 2
            portIndex++
            val name = policySlug(plan.policy.id)
            val ruleName = "devrule_$name"
            val ruleMode = mode == DeviceRoutingMode.RULE
            if (ruleMode) {
                subRules += ruleName to globalRules.mapNotNull { rewriteRule(it, target) }
            }
            val targetClause = if (ruleMode) "rule: '$ruleName'" else "proxy: '$target'"
            listeners += "- { name: 'dev4-$name', type: redir, port: $port, " +
                "listen: 0.0.0.0, $targetClause }"
            listeners += "- { name: 'dev6-$name', type: tproxy, port: ${port + 1}, " +
                "listen: 0.0.0.0, $targetClause, udp: true }"
            macLines.append(mac).append('\t')
                .append(if (ruleMode) "rule" else "global").append('\t')
                .append(port).append('\t').append(port + 1)
                .append('\t').append(plan.ip.orEmpty()).append('\n')
        }

        return DeviceContribution(
            groups = groups,
            subRules = subRules,
            listeners = listeners,
            macPolicy = macLines.toString(),
            directDns = directDns.toString()
        )
    }

    private val LOGICAL_TYPES = setOf("AND", "OR", "NOT")
    private val KEEP_TARGETS = setOf("DIRECT", "REJECT", "PASS", "REJECT-DROP")

    /** 把订阅规则目标改写为设备默认目标；SUB-RULE 不进入 devrule。 */
    fun rewriteRule(rule: String, target: String): String? {
        val parts = rule.split(',').map { it.trim() }.toMutableList()
        if (parts.isEmpty()) return null
        val type = parts[0].uppercase()
        if (type == "SUB-RULE") return null
        if (type == "MATCH") {
            if (parts.size >= 2) parts[1] = target
            return parts.joinToString(",")
        }
        if (type in LOGICAL_TYPES) return rewriteLogicalRule(rule, target)
        if (parts.size < 3) return rule
        val oldTarget = parts[2].uppercase()
        if (oldTarget in KEEP_TARGETS) return rule
        parts[2] = target
        return parts.joinToString(",")
    }

    /**
     * AND/OR/NOT 规则形如 `AND,((DOMAIN,a.com),(NETWORK,TCP)),PROXY[,opts]`，
     * 省略号内可能有嵌套逗号；找到括号深度为 0 的分隔逗号后只替换目标字段。
     */
    internal fun rewriteLogicalRule(rule: String, target: String): String {
        val firstComma = rule.indexOf(',')
        if (firstComma < 0) return rule
        var depth = 0
        var index = firstComma + 1
        while (index < rule.length) {
            when (rule[index]) {
                '(' -> depth++
                ')' -> if (depth > 0) depth--
                ',' -> if (depth == 0) {
                    val after = rule.substring(index + 1)
                    val nextComma = after.indexOf(',')
                    val oldTarget = (if (nextComma >= 0) after.substring(0, nextComma) else after)
                        .trim()
                    val upper = oldTarget.uppercase()
                    if (upper.isEmpty() || upper in KEEP_TARGETS || upper == target.uppercase()) {
                        return rule
                    }
                    val suffix = if (nextComma >= 0) after.substring(nextComma) else ""
                    return rule.substring(0, index + 1) + target + suffix
                }
            }
            index++
        }
        return rule
    }
}

/**
 * 策略 id 的安全短名：UUID 取前 10 位，旧版 MAC id 保留完整 12 位十六进制，
 * 避免同 OUI 的设备因截断发生组名/listener 冲突。
 */
internal fun policySlug(id: String): String {
    val clean = id.lowercase().filter { it.isLetterOrDigit() }
    return when {
        clean.isEmpty() -> "p"
        clean.length <= 12 -> clean
        else -> clean.take(10)
    }
}
