package com.mihomo.gateway.ui.settings

import com.mihomo.gateway.model.AppSettings

/** 设置页所有本地弹窗的唯一标识，替代分散的 showXxx 布尔状态。 */
enum class SettingsDialog {
    IP_MODE,
    RUNTIME_MODE,
    GATEWAY_IFACE,
    CORE_ROLLBACK,
    GEO_HISTORY,
    GEO_INTERVAL,
    GEO_UPDATE,
    UPDATE_HISTORY,
    CLEANUP,
    BACKUP_SHARE,
    BACKUP_EXPORT,
    RESTORE,
    HELP,
    HEALTH,
    APP_UPDATE
}

/** 可直接切换的设置项，供搜索目录以声明式方式描述动作。 */
enum class SettingsToggle {
    IPV6_BLOCK,
    IPV6_GATEWAY,
    DIRECT_PRIVATE_LAN,
    UDP_PROXY,
    UDP_PROXY_ALL,
    GEO_AUTO_UPDATE,
    AUTO_START
}

/** 需要外部能力（权限/文件/导航）的快捷动作。 */
enum class SettingsQuickAction {
    CHECK_CORE_UPDATE,
    INSTALL_CORE,
    NOTIFICATIONS,
    BATTERY,
    IMPORT_BACKUP_FILE,
    LOGS,
    DIAGNOSTICS
}

sealed interface SettingsSearchCommand {
    data class Open(val dialog: SettingsDialog) : SettingsSearchCommand
    data class Toggle(val toggle: SettingsToggle) : SettingsSearchCommand
    data class Quick(val action: SettingsQuickAction) : SettingsSearchCommand
}

data class SettingsSearchState(
    val settings: AppSettings,
    val runtimeMode: String,
    val gatewayIface: String,
    val corePrevious: String,
    val notificationsGranted: Boolean,
    val batteryIgnored: Boolean
)

data class SettingsSearchEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val keywords: String,
    val command: SettingsSearchCommand
)

/**
 * 设置搜索目录：所有可搜索动作集中登记，副标题根据当前状态生成，
 * 搜索匹配逻辑保持纯函数便于单元测试。
 */
object SettingsSearch {
    private val runIds = setOf(
        "ip_mode", "runtime_mode", "gateway_iface", "ipv6_block", "ipv6_gateway",
        "direct_private_lan", "udp_proxy", "udp_proxy_all", "core_rollback",
        "core_check_update", "core_reinstall", "geo_history", "geo_auto_update",
        "geo_interval", "geo_update"
    )
    private val appIds = setOf(
        "auto_start", "notifications", "battery", "help", "backup_share",
        "backup_export", "restore", "restore_file", "app_update"
    )

    fun categoryOf(entry: SettingsSearchEntry): String = when (entry.id) {
        in runIds -> "运行"
        in appIds -> "应用"
        else -> "诊断"
    }

    fun entries(state: SettingsSearchState): List<SettingsSearchEntry> {
        val s = state.settings
        return listOf(
            SettingsSearchEntry(
                "ip_mode", "节点地址族", "当前：${s.ipMode.label}",
                "ip ipv6 地址族 dns", SettingsSearchCommand.Open(SettingsDialog.IP_MODE)
            ),
            SettingsSearchEntry(
                "runtime_mode", "运行模式", "当前：${runtimeLabel(state.runtimeMode)}",
                "规则 全局 直连 rule global direct", SettingsSearchCommand.Open(SettingsDialog.RUNTIME_MODE)
            ),
            SettingsSearchEntry(
                "gateway_iface", "网关接口", "当前：${state.gatewayIface.ifBlank { "自动" }}",
                "网卡 iface 热点 lan wlan", SettingsSearchCommand.Open(SettingsDialog.GATEWAY_IFACE)
            ),
            SettingsSearchEntry(
                "ipv6_block", "IPv6 拦截", "当前：${if (s.blockIpv6) "开" else "关"}",
                "ipv6 block 拦截", SettingsSearchCommand.Toggle(SettingsToggle.IPV6_BLOCK)
            ),
            SettingsSearchEntry(
                "ipv6_gateway", "局域网 IPv6 代理", "当前：${if (s.ipv6Gateway) "开" else "关"}",
                "ipv6 代理 tproxy ula", SettingsSearchCommand.Toggle(SettingsToggle.IPV6_GATEWAY)
            ),
            SettingsSearchEntry(
                "direct_private_lan", "内网直连", "当前：${if (s.directPrivateLan) "开" else "关"}",
                "局域网 内网 直连 direct private lan",
                SettingsSearchCommand.Toggle(SettingsToggle.DIRECT_PRIVATE_LAN)
            ),
            SettingsSearchEntry(
                "udp_proxy", "UDP/QUIC 代理（实验）", "当前：${if (s.udpProxy) "开" else "关"}",
                "udp quic tproxy 代理", SettingsSearchCommand.Toggle(SettingsToggle.UDP_PROXY)
            ),
            SettingsSearchEntry(
                "udp_proxy_all", "UDP 全量代理（实验）", "当前：${if (s.udpProxyAll) "开" else "关"}",
                "udp 全量 代理", SettingsSearchCommand.Toggle(SettingsToggle.UDP_PROXY_ALL)
            ),
            SettingsSearchEntry(
                "core_rollback", "回退上一内核", "当前上一内核：${state.corePrevious.ifBlank { "无" }}",
                "内核 core rollback 回退", SettingsSearchCommand.Open(SettingsDialog.CORE_ROLLBACK)
            ),
            SettingsSearchEntry(
                "core_check_update", "检查内核更新", "从官方 release 检查 mihomo 内核",
                "内核 core update 更新 mihomo", SettingsSearchCommand.Quick(SettingsQuickAction.CHECK_CORE_UPDATE)
            ),
            SettingsSearchEntry(
                "core_reinstall", "重新安装内核", "强制从 APK 重装内核、脚本和 Geo 数据",
                "内核 core 重装 安装", SettingsSearchCommand.Quick(SettingsQuickAction.INSTALL_CORE)
            ),
            SettingsSearchEntry(
                "geo_history", "Geo 更新记录", "查看 Geo 上次检查与历史记录",
                "geo 更新 记录 历史", SettingsSearchCommand.Open(SettingsDialog.GEO_HISTORY)
            ),
            SettingsSearchEntry(
                "geo_auto_update", "自动更新 Geo", "当前：${if (s.geoAutoUpdate) "开启" else "关闭"}",
                "geo 自动更新 geosite geoip", SettingsSearchCommand.Toggle(SettingsToggle.GEO_AUTO_UPDATE)
            ),
            SettingsSearchEntry(
                "geo_interval", "Geo 更新间隔", "当前：每 ${s.geoUpdateIntervalDays} 天",
                "geo 间隔 更新", SettingsSearchCommand.Open(SettingsDialog.GEO_INTERVAL)
            ),
            SettingsSearchEntry(
                "geo_update", "更新 Geo 数据", "下载最新 GeoIP / GeoSite",
                "geo geosite geoip 更新", SettingsSearchCommand.Open(SettingsDialog.GEO_UPDATE)
            ),
            SettingsSearchEntry(
                "update_history", "更新记录", "Geo / 内核 / 应用更新与检查历史",
                "更新 记录 历史 geo 内核 应用", SettingsSearchCommand.Open(SettingsDialog.UPDATE_HISTORY)
            ),
            SettingsSearchEntry(
                "cleanup", "清理运行数据", "停止网关、清除规则、删除运行目录",
                "清理 cleanup 卸载 删除", SettingsSearchCommand.Open(SettingsDialog.CLEANUP)
            ),
            SettingsSearchEntry(
                "auto_start", "开机自启", "当前：${if (s.autoStart) "开启" else "关闭"}",
                "自启 开机 启动 autostart", SettingsSearchCommand.Toggle(SettingsToggle.AUTO_START)
            ),
            SettingsSearchEntry(
                "notifications", "通知权限",
                if (state.notificationsGranted) "当前：已开启" else "当前：未授权",
                "通知 权限 notification", SettingsSearchCommand.Quick(SettingsQuickAction.NOTIFICATIONS)
            ),
            SettingsSearchEntry(
                "battery", "电池优化白名单",
                if (state.batteryIgnored) "当前：已加入" else "当前：未设置",
                "电池 优化 后台 battery", SettingsSearchCommand.Quick(SettingsQuickAction.BATTERY)
            ),
            SettingsSearchEntry(
                "help", "使用帮助", "热点 / 旁路由 / 权限与排障说明",
                "帮助 help 教程 说明", SettingsSearchCommand.Open(SettingsDialog.HELP)
            ),
            SettingsSearchEntry(
                "backup_share", "备份配置", "规则、设置、本地策略与订阅元数据",
                "备份 导出 分享 backup", SettingsSearchCommand.Open(SettingsDialog.BACKUP_SHARE)
            ),
            SettingsSearchEntry(
                "backup_export", "导出备份文件", "保存配置 JSON 到文件",
                "备份 导出 文件 backup", SettingsSearchCommand.Open(SettingsDialog.BACKUP_EXPORT)
            ),
            SettingsSearchEntry(
                "restore", "恢复配置", "粘贴备份 JSON 并导入",
                "恢复 导入 备份 restore", SettingsSearchCommand.Open(SettingsDialog.RESTORE)
            ),
            SettingsSearchEntry(
                "restore_file", "从文件恢复", "选择备份 JSON 文件并导入",
                "恢复 导入 文件 restore", SettingsSearchCommand.Quick(SettingsQuickAction.IMPORT_BACKUP_FILE)
            ),
            SettingsSearchEntry(
                "logs", "日志", "实时输出 / 搜索 / 导出",
                "日志 log 排障", SettingsSearchCommand.Quick(SettingsQuickAction.LOGS)
            ),
            SettingsSearchEntry(
                "diagnostics", "内核 / DNS / 规则快照", "root 命令与内核状态",
                "诊断 快照 diagnostics", SettingsSearchCommand.Quick(SettingsQuickAction.DIAGNOSTICS)
            ),
            SettingsSearchEntry(
                "health", "运行健康", "检查 DNS、端口、代理与规则",
                "健康 health 检查 诊断", SettingsSearchCommand.Open(SettingsDialog.HEALTH)
            ),
            SettingsSearchEntry(
                "app_update", "检查应用更新", "从 GitHub Releases 检查新版本",
                "应用 app 更新 version", SettingsSearchCommand.Open(SettingsDialog.APP_UPDATE)
            )
        )
    }

    fun filter(entries: List<SettingsSearchEntry>, query: String): List<SettingsSearchEntry> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        return entries.filter {
            it.title.contains(trimmed, ignoreCase = true) ||
                it.subtitle.contains(trimmed, ignoreCase = true) ||
                it.keywords.contains(trimmed, ignoreCase = true)
        }
    }
}
