package com.mihomo.gateway.data.repo

import com.mihomo.gateway.model.GatewayConf
import com.mihomo.gateway.model.IpMode

/**
 * gateway.conf 的唯一解析入口，避免 GatewayController / ProfileRepository / Settings / Diagnostics
 * 各自用 grep 或字段判断造成语义漂移。
 */
object GatewayConfCodec {

    fun parse(text: String): GatewayConf? {
        if (text.isBlank()) return null
        val map = text.lineSequence()
            .mapNotNull { line ->
                val idx = line.indexOf('=')
                if (idx > 0) line.substring(0, idx).trim() to line.substring(idx + 1).trim() else null
            }
            .toMap()
        val mode = when (map["IP_MODE"]?.lowercase()) {
            "v6" -> IpMode.V6
            "v4" -> IpMode.V4
            "dual" -> IpMode.DUAL
            "v6-only", "ipv6" -> IpMode.V6_ONLY
            "v4-only", "ipv4" -> IpMode.V4_ONLY
            else -> IpMode.AUTO
        }
        return GatewayConf(
            mode = mode,
            blockIpv6 = map["BLOCK_IPV6"]?.trim() != "0",
            ipv6Gateway = map["IPV6_GATEWAY"]?.trim() == "1",
            directPrivateLan = map["DIRECT_PRIVATE"]?.trim() == "1",
            udpProxy = map["UDP_PROXY"]?.trim() == "1",
            udpProxyAll = map["UDP_PROXY_ALL"]?.trim() == "1",
            iface = map["IFACE"]?.trim().orEmpty()
        )
    }

    /** 读取 gateway.conf 中的 IP 模式为 set-ipver.sh 参数；缺失/非法时回退 auto。 */
    fun ipModeArg(text: String): String = parse(text)?.mode?.wireArg ?: IpMode.AUTO.wireArg
}
