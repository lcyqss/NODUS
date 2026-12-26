package com.mihomo.gateway.ui.overview

/** 首页待处理事项的统一模型：网关提示、问题中心、首次设置与版本更新合并展示。 */
data class OverviewPendingItem(
    val id: String,
    val title: String,
    val detail: String,
    val actionLabel: String,
    val target: OverviewIssueTarget,
    val emphasis: Boolean = false
)

internal fun buildOverviewPendingItems(
    healthWarning: Boolean,
    notificationsGranted: Boolean,
    batteryIgnored: Boolean,
    appUpdateVersion: String?,
    issues: List<OverviewIssue>
): List<OverviewPendingItem> = buildList {
    if (healthWarning) {
        add(
            OverviewPendingItem(
                id = "gateway",
                title = "网关未就绪",
                detail = "未检测到 Wi‑Fi / 热点网关接口；开启热点后会自动重新应用规则",
                actionLabel = "设置",
                target = OverviewIssueTarget.SETTINGS,
                emphasis = true
            )
        )
    }
    val setupIssues = buildList {
        if (!notificationsGranted) add("通知权限未开启")
        if (!batteryIgnored) add("电池优化未加入白名单")
    }
    if (setupIssues.isNotEmpty()) {
        add(
            OverviewPendingItem(
                id = "setup",
                title = "完成首次使用设置",
                detail = setupIssues.joinToString("、"),
                actionLabel = "前往设置",
                target = OverviewIssueTarget.SETTINGS
            )
        )
    }
    issues.forEach { issue ->
        add(
            OverviewPendingItem(
                id = "issue:${issue.id}",
                title = issue.title,
                detail = issue.detail,
                actionLabel = "查看",
                target = issue.target,
                emphasis = true
            )
        )
    }
    if (!appUpdateVersion.isNullOrBlank()) {
        add(
            OverviewPendingItem(
                id = "app_update",
                title = "发现新版本 v$appUpdateVersion",
                detail = "前往设置手动下载并安装",
                actionLabel = "查看",
                target = OverviewIssueTarget.SETTINGS
            )
        )
    }
}
