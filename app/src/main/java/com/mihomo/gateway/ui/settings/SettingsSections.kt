package com.mihomo.gateway.ui.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mihomo.gateway.core.AppConfig
import com.mihomo.gateway.core.HealthReport
import com.mihomo.gateway.model.AppSettings
import com.mihomo.gateway.model.AppUpdateInfo
import com.mihomo.gateway.ui.components.SettingsDivider
import com.mihomo.gateway.ui.components.SettingsGroup
import com.mihomo.gateway.ui.components.SettingsRow
import com.mihomo.gateway.ui.components.SettingsSubheader
import com.mihomo.gateway.ui.components.SettingsSwitchRow

/** 设置页「网关」分区：地址族、运行模式、IPv6 开关。 */
@Composable
internal fun GatewaySection(
    settings: AppSettings,
    runtimeMode: String,
    gatewayIface: String,
    ipv6RaBlocked: Boolean,
    enabled: Boolean,
    onIpMode: () -> Unit,
    onRuntimeMode: () -> Unit,
    onGatewayIface: () -> Unit,
    onBlockIpv6: (Boolean) -> Unit,
    onIpv6Gateway: (Boolean) -> Unit,
    onDirectPrivateLan: (Boolean) -> Unit,
    onUdpProxy: (Boolean) -> Unit,
    onUdpProxyAll: (Boolean) -> Unit
) {
    SettingsGroup("网关") {
        SettingsRow(
            title = "节点地址族",
            subtitle = ipModeHint(settings.ipMode),
            value = settings.ipMode.label,
            enabled = enabled,
            onClick = onIpMode
        )
        SettingsDivider()
        SettingsRow(
            title = "运行模式",
            subtitle = runtimeHint(runtimeMode),
            value = runtimeLabel(runtimeMode),
            enabled = enabled,
            onClick = onRuntimeMode
        )
        SettingsDivider()
        SettingsRow(
            title = "网关接口",
            subtitle = if (gatewayIface.isBlank()) "自动匹配热点 / LAN 网卡" else "仅对该接口下发透明代理规则",
            value = gatewayIface.ifBlank { "自动" },
            enabled = enabled,
            onClick = onGatewayIface
        )
        SettingsDivider()
        SettingsSwitchRow(
            title = "IPv6 拦截",
            subtitle = if (settings.ipv6Gateway) "IPv6 代理开启时不生效" else "关闭后客户端可用 IPv6 直连",
            checked = settings.blockIpv6,
            enabled = enabled && !settings.ipv6Gateway,
            onChange = onBlockIpv6
        )
        SettingsDivider()
        SettingsSwitchRow(
            title = "局域网 IPv6 代理",
            subtitle = when {
                ipv6RaBlocked -> "检测到主路由 RA，旁路由下不可用"
                settings.ipv6Gateway -> "客户端 ULA + IPv6 TPROXY，经节点转发"
                else -> "让客户端 IPv6 字面量也走代理"
            },
            checked = settings.ipv6Gateway,
            enabled = enabled && (!ipv6RaBlocked || settings.ipv6Gateway),
            onChange = onIpv6Gateway
        )
        SettingsDivider()
        SettingsSwitchRow(
            title = "内网直连",
            subtitle = if (settings.directPrivateLan) {
                "访问 10/8、172.16/12、192.168/16 等内网地址不走代理"
            } else {
                "内网地址也会进代理，可能访问不到 NAS / 打印机"
            },
            checked = settings.directPrivateLan,
            enabled = enabled,
            onChange = onDirectPrivateLan
        )
        SettingsDivider()
        SettingsSwitchRow(
            title = "UDP/QUIC 代理（实验）",
            subtitle = if (settings.udpProxy) {
                "QUIC 走 TPROXY，按规则代理或直连"
            } else {
                "关闭：QUIC 被拒绝并立即回落 TCP（更稳定）"
            },
            checked = settings.udpProxy,
            enabled = enabled,
            onChange = onUdpProxy
        )
        SettingsDivider()
        SettingsSwitchRow(
            title = "UDP 全量代理（实验）",
            subtitle = if (settings.udpProxyAll) {
                "所有 UDP（除 DNS/DHCP/内网）都按规则代理"
            } else {
                "仅代理 QUIC（UDP 443）"
            },
            checked = settings.udpProxyAll,
            enabled = enabled && settings.udpProxy,
            onChange = onUdpProxyAll
        )
    }
}

/** 设置页「运行组件」分区：内核、Geo 数据与维护。 */
@Composable
internal fun ComponentsSection(
    coreVersion: String,
    corePrevious: String,
    coreProgress: Int?,
    geoVersion: String,
    geoProgress: Int?,
    geoAutoUpdate: Boolean,
    geoIntervalDays: Int,
    geoLastResult: String,
    geoLastVersion: String,
    busy: Boolean,
    onRollback: () -> Unit,
    onCheckCore: () -> Unit,
    onInstallCore: () -> Unit,
    onGeoHistory: () -> Unit,
    onGeoAutoUpdate: (Boolean) -> Unit,
    onGeoInterval: () -> Unit,
    onGeoUpdate: () -> Unit,
    onUpdateHistory: () -> Unit,
    onCleanup: () -> Unit
) {
    SettingsGroup("运行组件") {
        SettingsSubheader("内核")
        SettingsRow(
            title = "内核版本",
            value = coreVersion.ifBlank { "未知" },
            showChevron = false
        )
        SettingsDivider()
        SettingsRow(
            title = "上一内核",
            value = corePrevious.ifBlank { "无" },
            showChevron = false
        )
        SettingsDivider()
        SettingsRow(
            title = "回退上一内核",
            subtitle = if (corePrevious.isBlank()) "暂无可回退版本" else "恢复到上一可用内核",
            enabled = corePrevious.isNotBlank() && !busy,
            onClick = onRollback
        )
        SettingsDivider()
        SettingsRow(
            title = "检查内核更新",
            subtitle = when {
                coreProgress == -1 -> "下载中…"
                coreProgress != null -> "下载中 ${coreProgress}%"
                else -> "从官方 release 检查 Android arm64 内核"
            },
            enabled = !busy,
            onClick = onCheckCore
        )
        SettingsDivider()
        SettingsRow(
            title = "重新安装内核",
            subtitle = "强制从 APK 重装内核、脚本和 Geo 数据",
            enabled = !busy,
            onClick = onInstallCore
        )

        SettingsDivider()
        SettingsSubheader("Geo 数据")
        SettingsRow(
            title = "Geo 版本",
            value = geoVersion.ifBlank { "未知" },
            showChevron = false
        )
        SettingsDivider()
        SettingsRow(
            title = "上次更新",
            value = geoResultLabel(geoLastResult, geoLastVersion),
            onClick = onGeoHistory
        )
        SettingsDivider()
        SettingsRow(
            title = "自动更新",
            value = if (geoAutoUpdate) "开启" else "关闭",
            onClick = { onGeoAutoUpdate(!geoAutoUpdate) }
        )
        SettingsDivider()
        SettingsRow(
            title = "更新间隔",
            value = "每 $geoIntervalDays 天",
            enabled = geoAutoUpdate,
            onClick = onGeoInterval
        )
        SettingsDivider()
        SettingsRow(
            title = "更新 Geo 数据",
            subtitle = when {
                geoProgress == -1 -> "下载中…"
                geoProgress != null -> "下载中 ${geoProgress}%"
                else -> "从官方源下载最新 GeoIP / GeoSite"
            },
            enabled = !busy,
            onClick = onGeoUpdate
        )

        SettingsDivider()
        SettingsSubheader("维护")
        SettingsRow(
            title = "更新记录",
            subtitle = "Geo / 内核 / 应用更新与检查历史",
            onClick = onUpdateHistory
        )
        SettingsDivider()
        SettingsRow(
            title = "清理运行数据（卸载前）",
            subtitle = "停止网关、清除规则、删除 ${AppConfig.BASE_DIR}",
            onClick = onCleanup
        )
    }
}

/** 设置页「应用与权限」分区：自启、备份与恢复、系统权限与帮助。 */
@Composable
internal fun AppSection(
    autoStart: Boolean,
    notificationsGranted: Boolean,
    batteryIgnored: Boolean,
    onAutoStart: (Boolean) -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onExportFile: () -> Unit,
    onImportFile: () -> Unit,
    onNotifications: () -> Unit,
    onBattery: () -> Unit,
    onHelp: () -> Unit
) {
    SettingsGroup("应用与权限") {
        SettingsSwitchRow(
            title = "开机自启",
            subtitle = "重启后自动启动网关",
            checked = autoStart,
            onChange = onAutoStart
        )
        SettingsDivider()
        SettingsRow(
            title = "通知权限",
            subtitle = if (notificationsGranted) "常驻通知与启停按钮可用" else "开启后才能看到启停按钮与状态通知",
            value = if (notificationsGranted) "已开启" else "未授权",
            onClick = onNotifications
        )
        SettingsDivider()
        SettingsRow(
            title = "电池优化白名单",
            subtitle = if (batteryIgnored) "系统不会限制后台网关服务" else "避免锁屏或清理后台时网关被停止",
            value = if (batteryIgnored) "已加入" else "未设置",
            onClick = onBattery
        )
        SettingsDivider()
        SettingsRow(
            title = "使用帮助",
            subtitle = "热点 / 旁路由 / 权限与排障说明",
            onClick = onHelp
        )
        SettingsDivider()
        SettingsRow(
            title = "备份配置",
            subtitle = "规则、设置、本地策略与订阅元数据（文本分享）",
            onClick = onBackup
        )
        SettingsDivider()
        SettingsRow(
            title = "导出备份文件",
            subtitle = "保存配置 JSON 到文件（不含内核与 Geo 数据）",
            onClick = onExportFile
        )
        SettingsDivider()
        SettingsRow(
            title = "恢复配置",
            subtitle = "粘贴备份 JSON 并导入",
            onClick = onRestore
        )
        SettingsDivider()
        SettingsRow(
            title = "从文件恢复",
            subtitle = "选择备份 JSON 文件并导入",
            onClick = onImportFile
        )
    }
}

/** 设置页「诊断」分区。 */
@Composable
internal fun DiagnosticsSection(
    health: HealthReport?,
    healthStatus: String? = null,
    healthDetail: String? = null,
    onLogs: () -> Unit,
    onDiagnostics: () -> Unit,
    onHealth: () -> Unit
) {
    SettingsGroup("诊断") {
        SettingsRow(
            title = "日志",
            subtitle = "实时输出 / 搜索 / 导出",
            onClick = onLogs
        )
        SettingsDivider()
        SettingsRow(
            title = "内核 / DNS / 规则快照",
            subtitle = "root 命令与内核状态",
            onClick = onDiagnostics
        )
        SettingsDivider()
        SettingsRow(
            title = "运行健康",
            subtitle = healthDetail?.takeIf { it.isNotBlank() },
            value = healthStatus ?: when {
                health == null -> "未检查"
                !health.ok -> "异常"
                !health.hasGateway -> "未就绪"
                else -> "正常"
            },
            onClick = onHealth
        )
    }
}

/** 设置页「关于」分区：版本与应用更新。 */
@Composable
internal fun AboutSection(
    versionName: String,
    appUpdate: AppUpdateInfo?,
    appUpdateChecking: Boolean,
    appUpdateError: String?,
    onCheckUpdate: () -> Unit
) {
    SettingsGroup("关于") {
        SettingsRow(
            title = "版本",
            value = "v$versionName",
            showChevron = false
        )
        SettingsDivider()
        SettingsRow(
            title = "检查应用更新",
            subtitle = when {
                appUpdateChecking -> "正在检查 GitHub Release…"
                appUpdateError != null -> "检查失败，可重试"
                appUpdate != null -> "发现新版本 v${appUpdate.version}"
                else -> "从 GitHub Releases 检查新版本"
            },
            value = when {
                appUpdateChecking -> "检查中"
                appUpdate != null -> "可更新"
                appUpdateError != null -> "失败"
                else -> null
            },
            onClick = onCheckUpdate
        )
    }
}
