package com.mihomo.gateway.ui.connections

import com.mihomo.gateway.model.ConnectionInfo

/** 拓扑表聚合行：同一设备/端口/组/代理/规则合并统计。 */
internal data class TopoRow(
    val clientIp: String,
    val clientPort: String,
    val group: String,
    val proxy: String,
    val rule: String,
    val count: Int,
    val idleCount: Int,
    val traffic: Long
)

internal fun aggregate(connections: List<ConnectionInfo>): List<TopoRow> {
    data class Key(
        val ip: String,
        val port: String,
        val group: String,
        val proxy: String,
        val rule: String
    )

    val map = linkedMapOf<Key, Triple<Int, Int, Long>>()
    connections.forEach { conn ->
        val group = conn.chains.getOrNull(1) ?: "DIRECT"
        val proxy = conn.chains.getOrNull(0) ?: "DIRECT"
        val rule = buildString {
            append(conn.rule.ifBlank { "Match" })
            if (conn.rulePayload.isNotBlank()) append(": ${conn.rulePayload}")
        }
        val key = Key(conn.sourceIP, conn.sourcePort, group, proxy, rule)
        val (count, idle, traffic) = map[key] ?: Triple(0, 0, 0L)
        map[key] = Triple(
            count + 1,
            idle + if (conn.inactive) 1 else 0,
            traffic + conn.upload + conn.download
        )
    }

    return map.map { (key, value) ->
        TopoRow(
            clientIp = key.ip,
            clientPort = key.port,
            group = key.group,
            proxy = key.proxy,
            rule = key.rule,
            count = value.first,
            idleCount = value.second,
            traffic = value.third
        )
    }.sortedByDescending { it.traffic }
}

internal fun groupLabel(group: String): String = when (group) {
    "DIRECT" -> "直连"
    "REJECT" -> "拦截"
    else -> group
}

internal fun formatIdle(seconds: Long): String = when {
    seconds < 60 -> "${seconds}s"
    seconds < 3600 -> "${seconds / 60}m"
    else -> "${seconds / 3600}h${(seconds % 3600) / 60}m"
}

internal fun isValidMac(raw: String): Boolean =
    Regex("^([0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}$").matches(raw.trim())

internal fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "${bytes}B"
    bytes < 1024 * 1024 -> String.format("%.1fKB", bytes / 1024.0)
    else -> String.format("%.1fMB", bytes / 1024.0 / 1024.0)
}

internal fun formatDuration(ms: Long): String {
    val seconds = ms / 1000
    val minutes = seconds / 60
    val hours = minutes / 60
    return when {
        seconds < 60 -> "${seconds}s"
        minutes < 60 -> "${minutes}m ${seconds % 60}s"
        else -> "${hours}h ${minutes % 60}m"
    }
}
