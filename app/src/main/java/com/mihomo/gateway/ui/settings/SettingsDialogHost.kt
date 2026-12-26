package com.mihomo.gateway.ui.settings

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.mihomo.gateway.core.HealthReport
import com.mihomo.gateway.data.repo.CoreUpdateInfo
import com.mihomo.gateway.data.store.HealthHistoryRecord
import com.mihomo.gateway.data.store.UpdateHistoryRecord
import com.mihomo.gateway.model.AppSettings
import com.mihomo.gateway.model.IpMode

/**
 * 设置页统一弹窗宿主：一次只展示当前选中的弹窗，替代散落的 showXxx 布尔状态。
 * 缺失订阅恢复提示与内核更新提示由 ViewModel/状态驱动，也在这里统一渲染。
 */
@Composable
internal fun SettingsDialogHost(
    dialog: SettingsDialog?,
    onDialogChange: (SettingsDialog?) -> Unit,
    vm: SettingsViewModel,
    components: ComponentUpdateViewModel,
    settings: AppSettings,
    runtimeMode: String,
    gatewayIface: String,
    availableIfaces: List<String>,
    coreVersion: String,
    corePrevious: String,
    coreUpdate: CoreUpdateInfo?,
    history: List<UpdateHistoryRecord>,
    health: HealthReport?,
    healthHistory: List<HealthHistoryRecord>,
    missingRestored: List<String>,
    busy: Boolean,
    onShareBackup: () -> Unit,
    onExportBackupFile: () -> Unit
) {
    val dismiss: () -> Unit = { onDialogChange(null) }

    when (dialog) {
        SettingsDialog.IP_MODE -> OptionDialog(
            title = "节点地址族",
            options = IpMode.entries.map { it.name to it.label },
            selectedKey = settings.ipMode.name,
            descriptions = IpMode.entries.associate { it.name to ipModeDescription(it) },
            onSelect = {
                dismiss()
                vm.setMode(IpMode.valueOf(it))
            },
            onDismiss = dismiss
        )

        SettingsDialog.RUNTIME_MODE -> OptionDialog(
            title = "运行模式",
            options = listOf(
                "rule" to "规则",
                "global" to "全局",
                "direct" to "直连"
            ),
            selectedKey = runtimeMode,
            descriptions = mapOf(
                "rule" to "按分流规则决定走代理还是直连",
                "global" to "全部流量走代理",
                "direct" to "全部流量不走代理"
            ),
            onSelect = {
                dismiss()
                vm.setRuntimeMode(it)
            },
            onDismiss = dismiss
        )

        SettingsDialog.GATEWAY_IFACE -> {
            val ifaceOptions = listOf("" to "自动检测") + availableIfaces.map { it to it }
            OptionDialog(
                title = "网关接口",
                options = ifaceOptions + if (gatewayIface.isNotBlank() &&
                    availableIfaces.none { it == gatewayIface }
                ) {
                    listOf(gatewayIface to "$gatewayIface（当前配置）")
                } else emptyList(),
                selectedKey = gatewayIface,
                descriptions = buildMap {
                    put("", "自动匹配热点 / LAN 网卡；多网卡时可手动指定")
                    availableIfaces.forEach { put(it, "只对该接口下发透明代理规则") }
                },
                onSelect = {
                    dismiss()
                    vm.setGatewayInterface(it)
                },
                onDismiss = dismiss
            )
        }

        SettingsDialog.RESTORE -> {
            var restoreJson by rememberSaveable { mutableStateOf("") }
            RestoreConfigDialog(
                json = restoreJson,
                onJsonChange = { restoreJson = it },
                onConfirm = {
                    dismiss()
                    vm.restoreBackup(restoreJson)
                },
                onDismiss = dismiss
            )
        }

        SettingsDialog.BACKUP_SHARE, SettingsDialog.BACKUP_EXPORT -> {
            val sharing = dialog == SettingsDialog.BACKUP_SHARE
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text("备份包含敏感信息") },
                text = {
                    Text(
                        "备份 JSON 为明文，包含订阅链接（可能含 token）、设备 MAC / 局域网 IP、" +
                            "设备与域名策略以及应用设置。\n\n请仅分享或保存到可信位置，避免公开上传。"
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        dismiss()
                        if (sharing) onShareBackup() else onExportBackupFile()
                    }) { Text(if (sharing) "继续分享" else "继续导出") }
                },
                dismissButton = {
                    TextButton(onClick = dismiss) { Text("取消") }
                }
            )
        }

        SettingsDialog.HEALTH -> HealthDialog(
            health = health,
            ipv6Gateway = settings.ipv6Gateway,
            history = healthHistory,
            onDismiss = dismiss
        )

        SettingsDialog.CORE_ROLLBACK -> CoreRollbackDialog(
            currentVersion = coreVersion,
            previousVersion = corePrevious,
            onConfirm = {
                dismiss()
                components.rollbackCore()
            },
            onDismiss = dismiss
        )

        SettingsDialog.GEO_HISTORY -> GeoHistoryDialog(
            settings = settings,
            history = history,
            onDismiss = dismiss
        )

        SettingsDialog.UPDATE_HISTORY -> UpdateHistoryDialog(
            records = history,
            onDismiss = dismiss
        )

        SettingsDialog.GEO_INTERVAL -> GeoIntervalDialog(
            days = settings.geoUpdateIntervalDays,
            onSelect = {
                dismiss()
                components.setGeoUpdateInterval(it)
            },
            onDismiss = dismiss
        )

        SettingsDialog.GEO_UPDATE -> GeoUpdateDialog(
            onConfirm = {
                dismiss()
                components.updateGeo()
            },
            onDismiss = dismiss
        )

        SettingsDialog.HELP -> HelpDialog(onDismiss = dismiss)

        SettingsDialog.CLEANUP -> CleanupDialog(
            onConfirm = {
                dismiss()
                vm.cleanup()
            },
            onDismiss = dismiss
        )

        SettingsDialog.APP_UPDATE -> AppUpdateDialog(onDismiss = dismiss)

        null -> Unit
    }

    if (missingRestored.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { vm.dismissMissingRestored() },
            title = { Text("部分订阅缺少缓存") },
            text = {
                Text(
                    buildString {
                        append("恢复备份后发现以下订阅没有本地缓存：\n\n")
                        append(missingRestored.take(8).joinToString("\n") { "· $it" })
                        if (missingRestored.size > 8) {
                            append("\n… 另有 ${missingRestored.size - 8} 个")
                        }
                        append("\n\n是否立即重新下载这些订阅的缓存与 Provider 节点？")
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.redownloadMissingRestored() }, enabled = !busy) {
                    Text(if (busy) "下载中…" else "立即下载")
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissMissingRestored() }) { Text("稍后") }
            }
        )
    }

    coreUpdate?.let { info ->
        CoreUpdateDialog(
            info = info,
            currentVersion = coreVersion,
            onInstall = components::installCoreUpdate,
            onDismiss = components::dismissCoreUpdate
        )
    }
}
