package com.mihomo.gateway.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.mihomo.gateway.core.HealthReport
import com.mihomo.gateway.data.repo.CoreUpdateInfo
import com.mihomo.gateway.data.store.HealthHistoryRecord
import com.mihomo.gateway.data.store.UpdateHistoryRecord
import com.mihomo.gateway.model.AppSettings

/** 通用单选弹窗：iOS 设置里的「取值选择」。 */
@Composable
internal fun OptionDialog(
    title: String,
    options: List<Pair<String, String>>,
    selectedKey: String?,
    descriptions: Map<String, String> = emptyMap(),
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                options.forEach { (key, label) ->
                    val selected = key == selectedKey
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSelect(key) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selected, onClick = { onSelect(key) })
                        Column(Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                            descriptions[key]?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun RestoreConfigDialog(
    json: String,
    onJsonChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("恢复配置") },
        text = {
            OutlinedTextField(
                value = json,
                onValueChange = onJsonChange,
                label = { Text("粘贴备份 JSON") },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("恢复") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun HealthDialog(
    health: HealthReport?,
    ipv6Gateway: Boolean,
    history: List<HealthHistoryRecord> = emptyList(),
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("运行健康") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    if (health == null) {
                        "尚未检查"
                    } else {
                        buildString {
                            if (!health.hasGateway) {
                                appendLine("网关接口：未检测到（请开启 Wi‑Fi / 热点）")
                            }
                            appendLine("DNS 1053：${if (health.dns) "正常" else "异常"}")
                            appendLine("网关端口：${if (health.ports) "正常" else "异常"}")
                            appendLine("代理 204：${if (health.proxy) "正常" else "异常"}")
                            appendLine(
                                "TPROXY：" + when {
                                    !health.hasGateway && health.ok -> "跳过（无网关接口）"
                                    health.tproxy -> "正常"
                                    else -> "异常"
                                }
                            )
                            appendLine(
                                "IPv6 代理：" + when {
                                    !ipv6Gateway -> "未启用"
                                    health.ipv6 -> "正常"
                                    else -> "异常"
                                }
                            )
                            if (health.clientIpv6.isNotBlank()) {
                                appendLine("客户端 IPv6（普通设备）：${health.clientIpv6}")
                            }
                            appendLine("DNS 域名：${if (health.dnsDomains) "正常" else "异常"}")
                            appendLine("规则加载：${if (health.rules) "正常" else "异常"}")
                            append(health.detail)
                        }
                    },
                    style = MaterialTheme.typography.bodySmall
                )
                if (history.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "最近检查记录",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    history.take(8).forEach { record ->
                        val state = when {
                            !record.ok -> "异常"
                            !record.hasGateway -> "未就绪"
                            else -> "正常"
                        }
                        Text(
                            "${formatGeoTime(record.time)} · $state" +
                                if (record.detail.isNotBlank()) " · ${record.detail}" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = when {
                                !record.ok -> MaterialTheme.colorScheme.error
                                !record.hasGateway -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
internal fun CoreUpdateDialog(
    info: CoreUpdateInfo,
    currentVersion: String,
    onInstall: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("内核更新") },
        text = {
            Text(
                "当前：$currentVersion\n最新：${info.latest}\n资源：${info.assetName}\n" +
                    "校验：${if (info.sha256.isNullOrBlank()) "官方未提供（不可安装）" else "SHA256 已提供"}\n\n" +
                    "更新会短暂中断网关，失败时会尝试回退上一内核。"
            )
        },
        confirmButton = {
            TextButton(onClick = onInstall) { Text("更新") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun CoreRollbackDialog(
    currentVersion: String,
    previousVersion: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("回退内核") },
        text = {
            Text("将从 $currentVersion 回退到 $previousVersion，网关会短暂中断，配置和数据不会丢失。")
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("回退") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

private fun formatHistoryRecord(record: UpdateHistoryRecord): String {
    val outcome = if (record.success) "成功" else "失败"
    return buildString {
        append(formatGeoTime(record.time))
        append(" · ")
        append(record.category)
        append(" · ")
        append(record.title)
        append(" · ")
        append(outcome)
        if (record.detail.isNotBlank()) {
            append("\n  ")
            append(record.detail)
        }
    }
}

@Composable
internal fun GeoHistoryDialog(
    settings: AppSettings,
    history: List<UpdateHistoryRecord> = emptyList(),
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Geo 更新记录") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    buildString {
                        appendLine("上次检查：${formatGeoTime(settings.geoLastCheckAt)}")
                        appendLine("结果：${geoResultLabel(settings.geoLastResult, settings.geoLastVersion)}")
                        if (settings.geoLastError.isNotBlank()) {
                            appendLine()
                            appendLine("错误：")
                            appendLine(settings.geoLastError)
                        }
                        val geoHistory = history.filter { it.category == "Geo" }
                        if (geoHistory.isNotEmpty()) {
                            appendLine()
                            appendLine("历史记录：")
                            geoHistory.forEach { appendLine(formatHistoryRecord(it)) }
                        }
                    }.trim(),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
internal fun UpdateHistoryDialog(
    records: List<UpdateHistoryRecord>,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("更新记录") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (records.isEmpty()) {
                    Text("暂无更新记录", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(
                        records.joinToString("\n\n") { formatHistoryRecord(it) },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
internal fun GeoIntervalDialog(
    days: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    OptionDialog(
        title = "Geo 更新间隔",
        options = listOf("7" to "每周", "30" to "每月"),
        selectedKey = days.toString(),
        onSelect = { onSelect(it.toIntOrNull() ?: 7) },
        onDismiss = onDismiss
    )
}

@Composable
internal fun GeoUpdateDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("更新 Geo 数据") },
        text = {
            Text("将从官方源下载 GeoIP / GeoSite，更新期间会短暂重启内核。")
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("开始更新") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun HelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("使用帮助") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    buildString {
                        appendLine("基本使用")
                        appendLine("1. 手机开启热点，或其他设备连接同一局域网。")
                        appendLine("2. 首页点击电源启动网关，客户端流量经 mihomo 透明代理。")
                        appendLine("3. 旁路由需把终端网关/DNS 指向手机 IP；该模式尚未完整验证。")
                        appendLine()
                        appendLine("权限与稳定性")
                        appendLine("· 通知权限：用于常驻通知和启停操作按钮。")
                        appendLine("· 电池优化白名单：避免息屏后前台服务被系统清理。")
                        appendLine("· 需要 root（Magisk / KernelSU）；首次启动会解压内核与脚本。")
                        appendLine()
                        appendLine("分流说明")
                        appendLine("· 首页运行模式：规则 / 全局 / 直连。")
                        appendLine("· 自定义规则优先于订阅规则；修改后需点「应用」。")
                        appendLine("· 设备策略按 MAC 独立生效；域名策略仅对普通设备生效。")
                        appendLine("· 删除当前模板订阅时优先切换到标记为「默认备用」的订阅。")
                        appendLine()
                        appendLine("本机应用与代理")
                        appendLine("· 手机浏览器、本机 IPTV 服务等本机流量默认不经过 NODUS。")
                        appendLine("· 如需让支持代理的本机应用走 NODUS：在应用内设置 HTTP/SOCKS 代理为 127.0.0.1:7890。")
                        appendLine("· 不要自行做全局 OUTPUT 重定向，以免影响系统服务与本地回环。")
                        appendLine("· 电脑连接手机热点时可按设备设为直连：连接页展开连接 → 设为直连设备。")
                        appendLine()
                        appendLine("排障")
                        appendLine("· 设置 → 诊断 → 运行健康：检查 DNS、端口、代理与规则。")
                        appendLine("· 设置 → 诊断 → 日志：查看实时日志并导出。")
                    },
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("知道了") }
        }
    )
}

@Composable
internal fun CleanupDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("确认清理？") },
        text = {
            Text(
                "将停止网关、清除 iptables 规则并删除 " +
                    "${com.mihomo.gateway.core.AppConfig.BASE_DIR}。" +
                    "清理后需要点「重新安装内核」才能继续使用。"
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("清理") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
