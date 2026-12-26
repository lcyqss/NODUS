package com.mihomo.gateway.ui.diagnostics

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mihomo.gateway.ui.components.AppCard
import com.mihomo.gateway.ui.components.SubPageHeader

@Composable
fun DiagnosticsScreen(
    onBack: () -> Unit,
    vm: DiagnosticsViewModel = viewModel()
) {
    val state by vm.state.collectAsState()
    val clientIpv6 by vm.clientIpv6.collectAsState()
    val records by vm.records.collectAsState()
    val actionMessage by vm.actionMessage.collectAsState()
    val dnsAnswers by vm.dnsAnswers.collectAsState()
    val dnsBusy by vm.dnsBusy.collectAsState()
    var dnsInput by remember { mutableStateOf("www.gstatic.com") }
    val context = LocalContext.current
    val saveReportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(vm.buildDiagnosticPackage())
                } ?: error("无法写入文件")
            }.onSuccess {
                Toast.makeText(context, "诊断包已导出（含日志）", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "保存失败: ${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(Unit) { vm.refresh() }

    Column(
        Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SubPageHeader(
            title = "诊断",
            subtitle = "内核状态 / root 命令 / 规则快照",
            onBack = onBack
        ) {
            OutlinedButton(onClick = { vm.refresh() }) { Text("刷新") }
        }

        AppCard(contentPadding = PaddingValues(0.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("状态", style = MaterialTheme.typography.titleMedium)
                Text("内核: ${state.version.ifBlank { "-" }}")
                Text("运行: ${if (state.running) "是" else "否"}")
                Text("API 延迟: ${if (state.latencyMs >= 0) "${state.latencyMs}ms" else "-"}")
                state.error?.let { Text("错误: $it", color = MaterialTheme.colorScheme.error) }
            }
        }

        AppCard(contentPadding = PaddingValues(0.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("网络链路", style = MaterialTheme.typography.titleMedium)
                Text(
                    "当前节点：${state.nodeName.ifBlank { "-" }}" +
                        if (state.nodeDelay > 0) "（${state.nodeDelay}ms）" else ""
                )
                Text(
                    if (state.udpProxyEnabled) {
                        "QUIC：UDP/QUIC 代理已开启（走 TPROXY）"
                    } else {
                        "QUIC 被拒绝（自上次应用规则）：${
                            if (state.quicRejects >= 0) "${state.quicRejects} 个包" else "-"
                        }"
                    }
                )
                Text(
                    "DNS fallback 失败（自上次应用规则）：${
                        if (state.dnsFallbackFailures >= 0) state.dnsFallbackFailures.toString() else "-"
                    }"
                )
            }
        }

        AppCard(contentPadding = PaddingValues(0.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("网络与配置检查", style = MaterialTheme.typography.titleMedium)
                if (state.environment.isBlank()) {
                    Text("加载中…", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(
                        state.environment,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                    if (state.environmentIssues.isEmpty()) {
                        Text(
                            "配置检查：正常",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        state.environmentIssues.forEach { issue ->
                            Text(
                                "配置异常：$issue",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }

        AppCard(contentPadding = PaddingValues(0.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("策略枝干快照", style = MaterialTheme.typography.titleMedium)
                if (state.branches.isBlank()) {
                    Text("加载中…", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(
                        state.branches,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        AppCard(contentPadding = PaddingValues(0.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("客户端 IPv6（普通设备）", style = MaterialTheme.typography.titleMedium)
                val ipv6 = clientIpv6
                if (ipv6 == null) {
                    Text("检测中…", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(
                        "上游 IPv6：" + when {
                            ipv6.upstream -> "有"
                            ipv6.upstreamAddress -> "有地址但无默认路由"
                            else -> "无"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "热点原生共享：${if (ipv6.nativeTethering) "可用" else "不可用"}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "ULA 代理：${if (ipv6.proxyActive) "开启" else "关闭"}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "IPv6 拦截：${if (ipv6.blocked) "开启" else "关闭"}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "结论：${ipv6.title}",
                        style = MaterialTheme.typography.bodySmall,
                        color = when (ipv6.mode) {
                            com.mihomo.gateway.core.ClientIpv6Status.Mode.NONE ->
                                MaterialTheme.colorScheme.error
                            com.mihomo.gateway.core.ClientIpv6Status.Mode.BLOCKED ->
                                MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.primary
                        }
                    )
                    Text(
                        "不含设备策略设备；当前有 ${ipv6.policyCount} 条策略启用，它们使用各自的 listener / SRC-IP 规则。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        AppCard(contentPadding = PaddingValues(0.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("最近 root 命令", style = MaterialTheme.typography.titleMedium)
                val recent = records.takeLast(8).reversed()
                val logScroll = rememberScrollState()
                // 新命令随时可能写入：固定高度并在顶部滚动，避免下方操作按钮随刷新跳动导致误触
                LaunchedEffect(recent.firstOrNull()?.trace) {
                    logScroll.scrollTo(0)
                }
                Box(Modifier.fillMaxWidth().height(136.dp)) {
                    if (recent.isEmpty()) {
                        Text("暂无记录", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(logScroll),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            recent.forEach {
                                Text(
                                    "[${it.trace}] code=${it.code} ${it.costMs}ms\n${it.command}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
            }
        }

        AppCard(contentPadding = PaddingValues(0.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("内核操作", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.restartCore() }) { Text("重启内核") }
                    OutlinedButton(onClick = { vm.flushFakeIp() }) { Text("清 fake-ip") }
                    OutlinedButton(onClick = { vm.flushDns() }) { Text("清 DNS") }
                }
                actionMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        AppCard(contentPadding = PaddingValues(0.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("DNS 查询", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = dnsInput,
                    onValueChange = { dnsInput = it },
                    label = { Text("域名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val compact = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    TextButton(onClick = { vm.queryDns(dnsInput, "A") }, enabled = !dnsBusy, contentPadding = compact) {
                        Text("A")
                    }
                    TextButton(onClick = { vm.queryDns(dnsInput, "AAAA") }, enabled = !dnsBusy, contentPadding = compact) {
                        Text("AAAA")
                    }
                    TextButton(onClick = { vm.queryDns(dnsInput, "CNAME") }, enabled = !dnsBusy, contentPadding = compact) {
                        Text("CNAME")
                    }
                }
                if (dnsAnswers.isEmpty()) {
                    Text("暂无结果", style = MaterialTheme.typography.bodySmall)
                } else {
                    dnsAnswers.forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
        AppCard(contentPadding = PaddingValues(0.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("规则快照", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.snapshot() }) { Text("抓取") }
                }
                if (state.rules.isBlank()) {
                    Text("尚未抓取", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(
                        state.rules,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val date = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.getDefault())
                        .format(java.util.Date())
                    runCatching { saveReportLauncher.launch("NODUS-diagnostics-$date.zip") }
                        .onFailure { Toast.makeText(context, "保存失败: ${it.message}", Toast.LENGTH_SHORT).show() }
                },
                modifier = Modifier.weight(1f)
            ) { Text("导出诊断包") }
            OutlinedButton(
                onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, vm.buildReport())
                    }
                    context.startActivity(Intent.createChooser(send, "分享诊断信息"))
                },
                modifier = Modifier.weight(1f)
            ) { Text("分享诊断信息") }
        }
    }
}
