package com.mihomo.gateway.ui.subscription

/** 自动更新间隔选项（分钟，0=关闭，最小 10 分钟）。 */
internal val AutoUpdateOptions = listOf(0, 10, 20, 30, 60, 120, 360, 720, 1440)

internal fun intervalLabel(minutes: Int): String = when {
    minutes <= 0 -> "关闭"
    minutes == 1440 -> "每天"
    minutes % 60 == 0 -> "每 ${minutes / 60} 小时"
    minutes > 60 -> "每 ${minutes / 60} 小时 ${minutes % 60} 分钟"
    else -> "每 $minutes 分钟"
}

internal fun formatTime(millis: Long): String =
    java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date(millis))

/** 列表/详情展示时隐藏查询参数，避免订阅 token 在截图或分享时泄露。 */
internal fun maskUrl(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val uri = runCatching { java.net.URI(trimmed) }.getOrNull()
    val hasQuery = trimmed.contains('?')
    val base = if (uri?.scheme != null && uri.host != null) {
        buildString {
            append(uri.scheme).append("://").append(uri.host)
            uri.rawPath?.takeIf { it.isNotBlank() }?.let { append(it) }
        }
    } else {
        trimmed.substringBefore('?')
    }
    val suffix = if (hasQuery) "?…" else ""
    val limited = if (base.length > 40) base.take(40) + "…" else base
    return limited + suffix
}
