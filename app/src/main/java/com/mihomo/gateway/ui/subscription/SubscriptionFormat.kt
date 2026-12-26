package com.mihomo.gateway.ui.subscription

import com.mihomo.gateway.model.ProviderMeta
import com.mihomo.gateway.model.SubscriptionContribution
import com.mihomo.gateway.model.SubscriptionProfile
import kotlin.math.roundToInt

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

internal fun formatCacheBytes(bytes: Long): String = when {
    bytes < 1024 -> "${bytes}B"
    bytes < 1024 * 1024 -> String.format(
        java.util.Locale.getDefault(), "%.1fKB", bytes / 1024.0
    )
    else -> String.format(
        java.util.Locale.getDefault(), "%.1fMB", bytes / 1024.0 / 1024.0
    )
}

internal fun providerIntervalLabel(seconds: Int): String = when {
    seconds >= 3600 && seconds % 3600 == 0 -> "${seconds / 3600} 小时"
    seconds >= 60 -> "${(seconds + 59) / 60} 分钟"
    else -> "${seconds} 秒"
}

internal fun providerSubtitle(provider: ProviderMeta): String = buildString {
    append(provider.type)
    if (provider.nodeCount >= 0) append(" · ${provider.nodeCount} 节点")
    if (provider.updatedAt > 0) append(" · 更新 ").append(formatTime(provider.updatedAt))
    if (provider.intervalSec > 0) {
        append(" · 每 ").append(providerIntervalLabel(provider.intervalSec))
        if (provider.updatedAt > 0) {
            val nextAt = provider.updatedAt + provider.intervalSec * 1000L
            append(" · 下次 ").append(formatTime(nextAt))
        }
    }
    if (provider.cacheBytes > 0) {
        append(" · 缓存 ").append(formatCacheBytes(provider.cacheBytes))
    }
    if (provider.url.isNotBlank()) {
        append(" · ")
        append(maskUrl(provider.url))
    }
    if (provider.error.isNotBlank()) {
        append(" · 错误：").append(provider.error.take(40))
    }
}

/** 自定义间隔弹窗打开时的初始值：向下取整到 10 分钟，最小 10。 */
internal fun customIntervalStart(minutes: Int): Int =
    minutes.takeIf { it >= 10 }?.let { (it / 10) * 10 } ?: 10

internal fun adjustCustomInterval(minutes: Int, delta: Int): Int =
    (minutes + delta).coerceIn(10, 1440)

/** Slider 值吸附到 10 分钟步进并限制在 10–1440。 */
internal fun snapCustomInterval(raw: Float): Int =
    ((raw / 10f).roundToInt() * 10).coerceIn(10, 1440)

internal fun subscriptionCardSummary(
    profile: SubscriptionProfile,
    nodeCount: Int?
): String = buildString {
    append(if (nodeCount != null && nodeCount > 0) "$nodeCount 节点" else "节点数未知")
    append(" · ")
    append(if (profile.autoUpdateMinutes > 0) intervalLabel(profile.autoUpdateMinutes) else "自动更新关闭")
    append(" · ")
    append(if (profile.lastUpdateAt <= 0) "未更新" else formatTime(profile.lastUpdateAt))
}

internal fun contributionTagLine(contribution: SubscriptionContribution): String =
    "节点池：本地 ${contribution.localNodes} / Provider ${contribution.providerNodes}" +
        " · 被 ${contribution.referencedBranches} 个设备/域名策略引用"
