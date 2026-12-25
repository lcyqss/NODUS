package com.mihomo.gateway.data.policy

import com.mihomo.gateway.model.RuleInfo
import com.mihomo.gateway.model.normalizeRuleType
import java.net.InetAddress

/**
 * 基于当前已加载规则顺序的轻量命中模拟器。
 * 仅模拟可确定匹配的常见规则；遇到 GEOIP / RULE-SET / 逻辑规则等会跳过并标记不确定。
 */
object RuleHitSimulator {

    data class Result(
        val matched: RuleInfo? = null,
        val matchedIndex: Int = -1,
        val skipped: List<RuleInfo> = emptyList()
    ) {
        val uncertain: Boolean get() = skipped.isNotEmpty()
    }

    fun simulate(rules: List<RuleInfo>, query: String, clientIp: String = ""): Result {
        val host = normalizeHost(query)
        val ip = host.takeIf(::looksLikeIp).orEmpty()
        val client = normalizeHost(clientIp)
        val skipped = mutableListOf<RuleInfo>()
        rules.forEachIndexed { index, rule ->
            // 内核 /rules 返回 DomainSuffix / IPCIDR 等类型名，配置语法为 DOMAIN-SUFFIX / IP-CIDR；
            // 统一归一化后再匹配，避免把真实规则全部当成无法模拟。
            val type = normalizeRuleType(rule.type)
            val payload = rule.payload.trim()
            val matched = when (type) {
                "DOMAIN" -> host.isNotEmpty() && host == payload.lowercase()
                "DOMAINSUFFIX" -> matchesSuffix(host, payload)
                "DOMAINKEYWORD" -> host.isNotEmpty() &&
                    payload.isNotBlank() && host.contains(payload.lowercase())
                "IPCIDR", "IPCIDR6" -> ip.isNotEmpty() && cidrContains(payload, ip)
                "SRCIPCIDR", "SRCIPCIDR6" -> client.isNotEmpty() && cidrContains(payload, client)
                "MATCH" -> true
                else -> {
                    skipped += rule
                    false
                }
            }
            if (matched) return Result(rule, index, skipped.toList())
        }
        return Result(skipped = skipped.toList())
    }

    internal fun normalizeHost(raw: String): String {
        val value = raw.trim().lowercase()
        if (value.isBlank()) return ""
        val noScheme = value.substringAfter("://", value)
        val hostPort = noScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val host = when {
            hostPort.startsWith("[") -> hostPort.substringAfter('[').substringBefore(']')
            hostPort.count { it == ':' } == 1 -> hostPort.substringBefore(':')
            else -> hostPort
        }
        return host.trim().trimEnd('.')
    }

    private fun matchesSuffix(host: String, suffixRaw: String): Boolean {
        if (host.isEmpty()) return false
        val suffix = suffixRaw.trim().lowercase().trimStart('.')
        if (suffix.isEmpty()) return false
        return host == suffix || host.endsWith(".$suffix")
    }

    private fun looksLikeIp(value: String): Boolean {
        if (value.isBlank()) return false
        if (value.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))) return true
        return value.contains(':') && value.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' || it == ':' || it == '.' }
    }

    private fun cidrContains(cidr: String, ip: String): Boolean {
        val slash = cidr.indexOf('/')
        if (slash <= 0) return false
        val network = parseAddress(cidr.substring(0, slash).trim()) ?: return false
        val prefix = cidr.substring(slash + 1).trim().toIntOrNull() ?: return false
        val address = parseAddress(ip) ?: return false
        if (network.size != address.size) return false
        val maxBits = network.size * 8
        if (prefix !in 0..maxBits) return false
        val fullBytes = prefix / 8
        for (i in 0 until fullBytes) {
            if (network[i] != address[i]) return false
        }
        val remainBits = prefix % 8
        if (remainBits > 0 && fullBytes < network.size) {
            val mask = (0xFF shl (8 - remainBits)) and 0xFF
            if ((network[fullBytes].toInt() and mask) != (address[fullBytes].toInt() and mask)) {
                return false
            }
        }
        return true
    }

    private fun parseAddress(raw: String): ByteArray? {
        val clean = raw.trim().removeSurrounding("[", "]")
        if (!looksLikeIp(clean)) return null
        return runCatching { InetAddress.getByName(clean).address }.getOrNull()
    }
}
