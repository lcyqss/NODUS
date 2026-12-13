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
            val baseName = "__dev_" + plan.policy.id.replace("-", "").take(10)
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
            val name = plan.policy.id.replace("-", "").take(8)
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
        if (type == "AND" || type == "OR" || type == "NOT") return rule
        if (parts.size < 3) return rule
        val oldTarget = parts[2].uppercase()
        if (oldTarget == "DIRECT" || oldTarget == "REJECT" || oldTarget == "PASS" ||
            oldTarget == "REJECT-DROP"
        ) {
            return rule
        }
        parts[2] = target
        return parts.joinToString(",")
    }
}
