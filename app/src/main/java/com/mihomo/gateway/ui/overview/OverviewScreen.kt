package com.mihomo.gateway.ui.overview

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mihomo.gateway.core.HealthLevel
import com.mihomo.gateway.core.healthLevel
import com.mihomo.gateway.ui.components.KeyValueRow
import com.mihomo.gateway.ui.components.Metric
import com.mihomo.gateway.ui.components.PullRefreshBox
import com.mihomo.gateway.ui.components.SectionCard
import com.mihomo.gateway.ui.components.TrafficChart
import com.mihomo.gateway.ui.components.batteryOptimizationIgnored
import com.mihomo.gateway.ui.components.notificationsEnabled
import com.mihomo.gateway.ui.icons.GwIcon
import com.mihomo.gateway.ui.overview.OverviewIssue
import com.mihomo.gateway.ui.overview.OverviewIssueTarget
import com.mihomo.gateway.ui.theme.warningColor
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun OverviewScreen(
    vm: OverviewViewModel = viewModel(),
    onOpenNodes: () -> Unit = {},
    onOpenRules: () -> Unit = {},
    onOpenSettings: () -> Unit = {}
) {
    val state by vm.state.collectAsState()
    val traffic by vm.traffic.collectAsState()
    val upHistory by vm.upHistory.collectAsState()
    val downHistory by vm.downHistory.collectAsState()
    val memory by vm.memory.collectAsState()
    val stats by vm.stats.collectAsState()
    val currentNode by vm.currentNode.collectAsState()
    val busy by vm.busy.collectAsState()
    val runtimeMode by vm.runtimeMode.collectAsState()
    val modeBusy by vm.modeBusy.collectAsState()
    val overviewMessage by vm.message.collectAsState()
    val issues by vm.issues.collectAsState()
    val appSettings by vm.appSettings.collectAsState()
    val appUpdate by vm.appUpdate.collectAsState()
    val today by vm.today.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val upColor = MaterialTheme.colorScheme.secondary
    val downColor = MaterialTheme.colorScheme.primary
    var notificationsGranted by remember { mutableStateOf(notificationsEnabled(context)) }
    var batteryIgnored by remember { mutableStateOf(batteryOptimizationIgnored(context)) }

    // Tab 不可见或应用退到后台时暂停连接列表轮询，避免每 5 秒拉取大 JSON
    DisposableEffect(lifecycleOwner) {
        vm.setVisible(true)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    vm.setVisible(true)
                    notificationsGranted = notificationsEnabled(context)
                    batteryIgnored = batteryOptimizationIgnored(context)
                }
                Lifecycle.Event.ON_STOP -> vm.setVisible(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            vm.setVisible(false)
        }
    }

    LaunchedEffect(Unit) { vm.refreshRuntimeMode() }
    LaunchedEffect(overviewMessage) {
        if (overviewMessage != null) {
            delay(4000)
            vm.clearMessage()
        }
    }

    val persistedHealthLevel = healthLevel(
        appSettings.lastHealthAt,
        appSettings.lastHealthOk,
        appSettings.lastHealthHasGateway
    )
    val healthText = when (persistedHealthLevel) {
        HealthLevel.UNKNOWN -> "未检查"
        HealthLevel.NOT_READY -> "未就绪"
        HealthLevel.OK -> "正常"
        HealthLevel.ERROR -> "异常"
    }
    val healthColor = when (persistedHealthLevel) {
        HealthLevel.UNKNOWN -> Color.White.copy(alpha = 0.62f)
        HealthLevel.NOT_READY -> Color(0xFFFCD34D)
        HealthLevel.OK -> Color(0xFF86EFAC)
        HealthLevel.ERROR -> Color(0xFFFCA5A5)
    }
    val heroColors = if (state.running) {
        listOf(Color(0xFF4338CA), Color(0xFF0F766E))
    } else {
        listOf(Color(0xFF334155), Color(0xFF111827))
    }

    PullRefreshBox(onRefresh = { vm.refresh() }) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(heroColors))
        ) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 36.dp, y = (-36).dp)
                    .size(150.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.07f))
            )
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = (-36).dp, y = 34.dp)
                    .size(120.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.05f))
            )
            Column(
                Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PowerButton(running = state.running, busy = busy) { vm.toggle() }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "NODUS",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.68f),
                            letterSpacing = 1.8.sp
                        )
                        Text(
                            when {
                                busy -> "处理中…"
                                state.running -> "网关运行中"
                                else -> "网关已停止"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            maxLines = 1
                        )
                        Text(
                            if (busy) "请稍候" else "内核 ${state.version.ifBlank { "-" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                    }
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.10f))
                        .clickable(onClick = onOpenNodes)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "当前节点",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.66f)
                        )
                        Text(
                            currentNode ?: "未选择节点",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        "切换 ›",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.88f)
                    )
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HeroMetric("地址族", state.mode.label, Modifier.weight(1f))
                    HeroMetric("IPv6 拦截", if (state.blockIpv6) "开" else "关", Modifier.weight(1f))
                    HeroMetric("局域网 IPv6", if (appSettings.ipv6Gateway) "开启" else "关闭", Modifier.weight(1f))
                    HeroMetric("运行健康", healthText, Modifier.weight(1f), healthColor)
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "运行模式",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.62f)
                        )
                        Spacer(Modifier.weight(1f))
                        if (modeBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        }
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.10f))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("规则" to "rule", "全局" to "global", "直连" to "direct").forEach { (label, wire) ->
                            val selected = runtimeMode == wire
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) Color.White else Color.Transparent)
                                    .clickable(enabled = !modeBusy) { vm.setRuntimeMode(wire) }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) Color(0xFF4338CA) else Color.White.copy(alpha = 0.86f),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                (overviewMessage ?: state.error)?.let {
                    Text(
                        it,
                        color = if (overviewMessage != null) Color.White.copy(alpha = 0.88f)
                        else Color(0xFFFFD4D4),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        if (appSettings.lastHealthAt > 0L && !appSettings.lastHealthHasGateway) {
            val warn = warningColor()
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(warn.copy(alpha = 0.10f))
                    .border(1.dp, warn.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "网关未就绪",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        "未检测到 Wi‑Fi / 热点网关接口；开启热点后会自动重新应用规则",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "设置",
                    style = MaterialTheme.typography.labelLarge,
                    color = warn
                )
            }
        }

        if (!notificationsGranted || !batteryIgnored) {
            val issues = buildList {
                if (!notificationsGranted) add("通知权限未开启")
                if (!batteryIgnored) add("电池优化未加入白名单")
            }.joinToString("、")
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.09f))
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                        RoundedCornerShape(16.dp)
                    )
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "完成首次使用设置",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                    )
                    Text(
                        issues,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "前往设置",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (issues.isNotEmpty()) {
            val warn = warningColor()
            SectionCard(title = "问题中心") {
                issues.forEachIndexed { index, issue ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                when (issue.target) {
                                    OverviewIssueTarget.NODES -> onOpenNodes()
                                    OverviewIssueTarget.RULES -> onOpenRules()
                                    OverviewIssueTarget.SETTINGS -> onOpenSettings()
                                }
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                issue.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = warn
                            )
                            Text(
                                issue.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "查看",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        appUpdate?.let { update ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.09f))
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                        RoundedCornerShape(16.dp)
                    )
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "发现新版本 v${update.version}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                    )
                    Text(
                        "前往设置手动下载并安装",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "查看",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        SectionCard(
            title = "实时流量",
            trailing = {
                Text(
                    "最近 ${upHistory.size}s",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                Metric("上传", formatRate(traffic.up), upColor)
                Metric("下载", formatRate(traffic.down), downColor)
            }
            if (upHistory.any { it > 0 } || downHistory.any { it > 0 }) {
                TrafficChart(upValues = upHistory, downValues = downHistory)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    LegendDot(upColor, "上传")
                    LegendDot(downColor, "下载")
                }
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(96.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "暂无流量，产生代理连接后显示曲线",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StatBlock("今日上传", formatBytes(today.up), Modifier.weight(1f), upColor)
                StatBlock("今日下载", formatBytes(today.down), Modifier.weight(1f), downColor)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StatBlock(
                    "连接活跃 / 空闲",
                    "${stats.activeConnections} / ${stats.idleConnections}",
                    Modifier.weight(1f)
                )
                StatBlock("内存", formatMemory(memory), Modifier.weight(1f))
            }
            Text(
                "当前连接流量  ↑${formatBytes(stats.uploadTotal)}  ↓${formatBytes(stats.downloadTotal)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    }
}

@Composable
private fun HeroMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = Color.White
) {
    Column(modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.62f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StatBlock(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.onSurface
) {
    Column(modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.size(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PowerButton(running: Boolean, busy: Boolean, onClick: () -> Unit) {
    val background = when {
        running -> Color.White
        else -> Color.White.copy(alpha = 0.16f)
    }
    val modifier = Modifier
        .size(58.dp)
        .clip(CircleShape)
        .background(background)
        .then(
            if (!running) {
                Modifier.border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
            } else {
                Modifier
            }
        )
        .clickable(enabled = !busy, onClickLabel = if (running) "停止网关" else "启动网关", onClick = onClick)
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = Color.White
            )
        } else {
            GwIcon(
                GwIcon.Power,
                Modifier.size(26.dp),
                if (running) Color(0xFF0F766E) else Color.White,
                contentDescription = if (running) "停止网关" else "启动网关"
            )
        }
    }
}

private fun formatRate(bytesPerSec: Long): String {
    val kb = bytesPerSec / 1024.0
    return when {
        kb < 1 -> "0 KB/s"
        kb < 1024 -> String.format("%.0f KB/s", kb)
        else -> String.format("%.1f MB/s", kb / 1024.0)
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "${bytes}B"
    bytes < 1024 * 1024 -> String.format("%.1fKB", bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> String.format("%.1fMB", bytes / 1024.0 / 1024.0)
    else -> String.format("%.2fGB", bytes / 1024.0 / 1024.0 / 1024.0)
}

private fun formatMemory(bytes: Long): String = when {
    bytes <= 0 -> "-"
    bytes < 1024L * 1024 * 1024 -> String.format("%.0f MB", bytes / 1024.0 / 1024.0)
    else -> String.format("%.1f GB", bytes / 1024.0 / 1024.0 / 1024.0)
}
