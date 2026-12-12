package com.mihomo.gateway.data.policy

enum class PolicyGroupType(val wire: String) {
    URL_TEST("url-test"),
    FALLBACK("fallback"),
    SELECT("select")
}

data class PolicyGroup(
    val name: String,
    val type: PolicyGroupType,
    val members: List<String>,
    val interval: Int = 300
)

/**
 * 策略组渲染的唯一入口。
 * 设备策略、域名策略都通过这里生成组，避免各自维护 URL/转义/间隔格式。
 */
object GroupFactory {

    const val HEALTH_CHECK_URL = "https://www.gstatic.com/generate_204"

    fun render(group: PolicyGroup): String {
        val proxies = group.members.joinToString(", ") { "'" + escape(it) + "'" }
        return "- { name: ${group.name}, type: ${group.type.wire}, proxies: [$proxies], " +
            "url: '$HEALTH_CHECK_URL', interval: ${group.interval} }"
    }

    fun renderAll(groups: List<PolicyGroup>): List<String> = groups.map(::render)

    /**
     * 设备策略：优先组 + 回落组 + 根组。
     * 单边有节点时直接返回单边组名，不生成空的回落组。
     */
    fun deviceGroups(
        baseName: String,
        primary: List<String>,
        fallback: List<String>,
        maxDelayMs: Int
    ): List<PolicyGroup> {
        val out = mutableListOf<PolicyGroup>()
        if (primary.isNotEmpty()) {
            out += PolicyGroup("${baseName}_p", PolicyGroupType.URL_TEST, primary)
        }
        if (fallback.isNotEmpty()) {
            out += PolicyGroup("${baseName}_f", PolicyGroupType.URL_TEST, fallback)
        }
        if (primary.isNotEmpty() && fallback.isNotEmpty()) {
            out += PolicyGroup(
                baseName,
                if (maxDelayMs > 0) PolicyGroupType.SELECT else PolicyGroupType.FALLBACK,
                listOf("${baseName}_p", "${baseName}_f"),
                60
            )
        }
        return out
    }

    fun rootName(baseName: String, primary: List<String>, fallback: List<String>): String? = when {
        primary.isNotEmpty() && fallback.isNotEmpty() -> baseName
        primary.isNotEmpty() -> "${baseName}_p"
        fallback.isNotEmpty() -> "${baseName}_f"
        else -> null
    }

    fun domainFallback(name: String, members: List<String>): PolicyGroup =
        PolicyGroup(name, PolicyGroupType.FALLBACK, members, 300)

    private fun escape(value: String): String = value.replace("'", "''")
}
