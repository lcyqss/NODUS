package com.mihomo.gateway.model

enum class RuleKind(val wire: String, val label: String, val needsNoResolve: Boolean) {
    DOMAIN("DOMAIN", "域名", false),
    DOMAIN_SUFFIX("DOMAIN-SUFFIX", "域名后缀", false),
    DOMAIN_KEYWORD("DOMAIN-KEYWORD", "域名关键字", false),
    IP_CIDR("IP-CIDR", "IPv4 网段", true),
    IP_CIDR6("IP-CIDR6", "IPv6 网段", true),
    SRC_IP_CIDR("SRC-IP-CIDR", "客户端网段", true);

    val isIpRule: Boolean
        get() = this == IP_CIDR || this == IP_CIDR6 || this == SRC_IP_CIDR

    companion object {
        fun fromWire(value: String): RuleKind? = entries.firstOrNull { it.wire.equals(value, true) }
    }
}

data class CustomRule(
    val id: String,
    val kind: RuleKind,
    val value: String,
    val target: String,
    val enabled: Boolean = true,
    val noResolve: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    /** 生成 mihomo 规则行内容，例如 DOMAIN-SUFFIX,example.com,DIRECT */
    fun toRuleLine(): String = buildString {
        append(kind.wire).append(',').append(value).append(',').append(target)
        if (kind.isIpRule && (noResolve || kind.needsNoResolve)) append(",no-resolve")
    }

    fun key(): String = ruleMatchKey(kind.wire, value)
}

/** 统一规则类型：mihomo API 返回 DomainSuffix / IPCIDR，配置与自定义规则使用 DOMAIN-SUFFIX / IP-CIDR。 */
fun normalizeRuleType(type: String): String =
    type.trim().uppercase().filter { it.isLetterOrDigit() }

fun displayRuleType(type: String): String = when (normalizeRuleType(type)) {
    "DOMAIN" -> "DOMAIN"
    "DOMAINSUFFIX" -> "DOMAIN-SUFFIX"
    "DOMAINKEYWORD" -> "DOMAIN-KEYWORD"
    "DOMAINWILDCARD" -> "DOMAIN-WILDCARD"
    "IPCIDR" -> "IP-CIDR"
    "IPCIDR6" -> "IP-CIDR6"
    "SRCIPCIDR" -> "SRC-IP-CIDR"
    "SRCIPCIDR6" -> "SRC-IP-CIDR6"
    "MATCH" -> "MATCH"
    else -> type.trim().uppercase()
}

/** 规则重复/冲突比较键：类型忽略连字符与大小写，内容忽略大小写。 */
fun ruleMatchKey(type: String, payload: String): String =
    normalizeRuleType(type) + "|" + payload.trim().lowercase()

/**
 * 纯校验：返回错误文案；null 表示合法。
 * 比后端内核校验更早拦截明显错误，避免应用到内核时才失败。
 */
fun validateRuleInput(kind: RuleKind, value: String, target: String): String? {
    val v = value.trim()
    if (v.isBlank()) return "内容不能为空"
    if (target.isBlank()) return "目标策略不能为空"
    if (v.contains(',') || v.any { it.isWhitespace() } || v.any { it.isISOControl() }) {
        return "内容不能包含空格、逗号或控制字符"
    }
    return when (kind) {
        RuleKind.IP_CIDR -> {
            val parts = v.split('/')
            if (parts.size != 2) return "IPv4 网段格式应为 a.b.c.d/前缀"
            val octets = parts[0].split('.')
            val prefix = parts[1].toIntOrNull()
            val validIp = octets.size == 4 && octets.all { part ->
                part.isNotEmpty() && part.all(Char::isDigit) &&
                    part.toIntOrNull()?.let { it in 0..255 } == true
            }
            if (!validIp) "IPv4 地址每段需为 0–255"
            else if (prefix == null || prefix !in 0..32) "IPv4 前缀需为 0–32"
            else null
        }
        RuleKind.IP_CIDR6 -> {
            val parts = v.split('/')
            val prefix = parts.getOrNull(1)?.toIntOrNull()
            if (parts.size != 2 || !parts[0].contains(':')) {
                "IPv6 网段格式应为 地址/前缀"
            } else if (prefix == null || prefix !in 0..128) {
                "IPv6 前缀需为 0–128"
            } else {
                runCatching {
                    java.net.InetAddress.getByName(parts[0])
                }.fold(onSuccess = { null }, onFailure = { "IPv6 地址格式不正确" })
            }
        }
        RuleKind.DOMAIN, RuleKind.DOMAIN_SUFFIX ->
            if (v.contains("://") || v.contains('/') || v.contains(':')) "只填写域名，不要带协议或路径"
            else null
        else -> null
    }
}
