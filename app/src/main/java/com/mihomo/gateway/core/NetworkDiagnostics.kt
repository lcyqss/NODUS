package com.mihomo.gateway.core

/** 诊断页展示的网络与配置事实，不包含订阅地址、密码或 API secret。 */
data class NetworkDiagnostics(
    val gatewayInterface: String = "",
    val gateways: List<String> = emptyList(),
    val links: List<String> = emptyList(),
    val gatewayConf: Map<String, String> = emptyMap(),
    val configPorts: Map<String, String> = emptyMap(),
    val listeningPorts: List<Int> = emptyList(),
    val ruleCounts: Map<String, Int> = emptyMap()
) {

    /** 配置不变量与运行状态不一致项（仅检查可确定的事实，不访问网络）。 */
    val issues: List<String>
        get() = buildList {
            if (configPorts.isEmpty()) {
                add("未读取到 config.yaml 关键字段")
            } else {
                expectedConfig().forEach { (key, expected) ->
                    val actual = configPorts[key].orEmpty()
                    if (actual != expected) {
                        add("config.yaml $key 应为 $expected（当前：${actual.ifBlank { "缺失" }}）")
                    }
                }
            }
            val needTproxy = gatewayConf["UDP_PROXY"] == "1" || gatewayConf["IPV6_GATEWAY"] == "1"
            val tproxy = configPorts["tproxy-port"].orEmpty()
            if (needTproxy && tproxy != AppConfig.TPROXY_PORT.toString()) {
                add(
                    "已开启 UDP 或 IPv6 网关，但 config.yaml tproxy-port 应为 " +
                        "${AppConfig.TPROXY_PORT}（当前：${tproxy.ifBlank { "缺失" }}）"
                )
            }
            val configuredIface = gatewayInterface.trim()
            if (configuredIface.isNotBlank() && links.isNotEmpty() && configuredIface !in links) {
                add("指定网关接口 $configuredIface 当前不在线（在线接口：${links.joinToString()}）")
            }
        }

    fun render(): String = buildString {
        appendLine(
            "网关接口: ${gatewayInterface.ifBlank { "自动" }}" +
                "（检测到: ${gateways.joinToString().ifBlank { "无" }}）"
        )
        appendLine("在线接口: ${links.joinToString().ifBlank { "-" }}")
        val confKeys = listOf(
            "IP_MODE", "IFACE", "BLOCK_IPV6", "IPV6_GATEWAY",
            "DIRECT_PRIVATE", "UDP_PROXY", "UDP_PROXY_ALL"
        )
        appendLine(
            "gateway.conf: " + confKeys.joinToString(" ") { key ->
                "$key=${gatewayConf[key].orEmpty().ifBlank { "-" }}"
            }
        )
        appendLine("config.yaml 关键字段:")
        configPorts.toSortedMap().forEach { (key, value) ->
            appendLine("  $key=${value.ifBlank { "-" }}")
        }
        appendLine("监听端口: ${listeningPorts.joinToString().ifBlank { "无" }}")
        append("规则链计数: " + ruleCounts.entries.joinToString(" ") { "${it.key}=${it.value}" })
    }

    private fun expectedConfig(): Map<String, String> = buildMap {
        put("redir-port", "7892")
        put("mixed-port", AppConfig.PROXY_PORT.toString())
        put("external-controller", "${AppConfig.LOOPBACK}:${AppConfig.API_PORT}")
    }
}

object NetworkDiagnosticsParser {

    private val configKeys = setOf(
        "redir-port", "tproxy-port", "mixed-port", "port", "socks-port",
        "external-controller", "allow-lan", "bind-address", "mode", "log-level"
    )
    private val configLine = Regex("^([A-Za-z0-9_-]+):\\s*(.*?)\\s*$")

    fun configFacts(yaml: String): Map<String, String> =
        yaml.lineSequence().mapNotNull { raw ->
            if (raw.isBlank() || raw.startsWith("#") || raw.startsWith(" ") || raw.startsWith("\t")) {
                return@mapNotNull null
            }
            val match = configLine.matchEntire(raw.trimEnd()) ?: return@mapNotNull null
            val key = match.groupValues[1]
            if (key !in configKeys) return@mapNotNull null
            key to cleanScalar(match.groupValues[2])
        }.toMap()

    fun gatewayConf(text: String): Map<String, String> =
        text.lineSequence().mapNotNull { raw ->
            val line = raw.trim()
            if (line.isBlank() || line.startsWith("#")) return@mapNotNull null
            val index = line.indexOf('=')
            if (index <= 0) return@mapNotNull null
            line.substring(0, index).trim() to cleanScalar(line.substring(index + 1))
        }.toMap()

    fun gateways(output: String): List<String> =
        output.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.distinct().sorted().toList()

    fun links(output: String): List<String> =
        output.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.distinct().sorted().toList()

    fun listeningPorts(ssOutput: String): List<Int> =
        ssOutput.lineSequence().mapNotNull { raw ->
            val cols = raw.trim().split(Regex("\\s+"))
            if (cols.firstOrNull() != "LISTEN" || cols.size < 4) return@mapNotNull null
            cols[3].substringAfterLast(':').toIntOrNull()
        }.distinct().sorted().toList()

    fun ruleCounts(raw: String): Map<String, Int> {
        val names = listOf(
            "MIHOMO_NAT", "MIHOMO_TPROXY4", "MIHOMO_FWD",
            "MIHOMO_NAT6", "MIHOMO_TPROXY6", "MIHOMO6_FWD"
        )
        val values = raw.lineSequence().mapNotNull { it.trim().toIntOrNull() }.toList()
        return names.mapIndexedNotNull { index, name ->
            values.getOrNull(index)?.let { name to it }
        }.toMap()
    }

    private fun cleanScalar(raw: String): String {
        val noComment = if (raw.startsWith("'") || raw.startsWith("\"")) raw else raw.substringBefore(" #")
        return noComment.trim().trim('\'', '"')
    }
}
