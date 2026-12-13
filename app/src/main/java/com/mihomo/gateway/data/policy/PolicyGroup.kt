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


    private fun escape(value: String): String = value.replace("'", "''")
}
