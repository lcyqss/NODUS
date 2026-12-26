package com.mihomo.gateway.ui.logs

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mihomo.gateway.model.LogEntry
import com.mihomo.gateway.ui.theme.AppRadius
import com.mihomo.gateway.ui.components.EmptyState
import com.mihomo.gateway.ui.components.ScreenHeader
import com.mihomo.gateway.ui.components.SearchBar
import com.mihomo.gateway.ui.components.SegmentedControl
import com.mihomo.gateway.ui.components.SubPageHeader
import com.mihomo.gateway.ui.components.Tag
import com.mihomo.gateway.ui.theme.warningColor
import android.content.Intent

@Composable
fun LogsScreen(
    logsVm: LogsViewModel = viewModel(),
    onBack: (() -> Unit)? = null
) {
    val logs by logsVm.logs.collectAsState()
    val level by logsVm.level.collectAsState()
    val paused by logsVm.paused.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current

    LaunchedEffect(level) {
        logsVm.start(level, clear = false)
    }
    DisposableEffect(Unit) {
        onDispose { logsVm.stop() }
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        if (onBack != null) {
            SubPageHeader(
                title = "日志",
                subtitle = "实时输出 · 最近 500 行 · 已持久化",
                onBack = onBack
            )
        } else {
            ScreenHeader(
                title = "日志",
                subtitle = "实时输出 · 最近 500 行 · 已持久化"
            )
        }

        Spacer(Modifier.height(10.dp))

        SearchBar(
            value = query,
            onValueChange = { query = it },
            placeholder = "搜索日志"
        )
        Spacer(Modifier.height(6.dp))
        val filtered = remember(logs, query) {
            if (query.isBlank()) logs else logs.filter { it.payload.contains(query, true) }
        }
        LogsTab(
            logs = filtered,
            level = level,
            paused = paused,
            onLevel = { logsVm.setLevel(it) },
            onPause = { logsVm.pause() },
            onResume = { logsVm.resume() },
            onClear = { logsVm.clear() },
            onExport = {
                val text = filtered.joinToString("\n") { "${it.level.uppercase()} ${it.payload}" }
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text.ifBlank { "(无日志)" })
                }
                context.startActivity(Intent.createChooser(intent, "导出日志"))
            }
        )
    }
}

@Composable
private fun LogsTab(
    logs: List<LogEntry>,
    level: String,
    paused: Boolean,
    onLevel: (String) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onClear: () -> Unit,
    onExport: () -> Unit
) {
    val levels = listOf("info", "warning", "error")
    val listState = rememberLazyListState()
    var follow by rememberSaveable { mutableStateOf(true) }

    LaunchedEffect(logs.isEmpty()) {
        if (logs.isEmpty()) follow = true
    }
    LaunchedEffect(logs.size, paused, follow) {
        if (!paused && follow && logs.isNotEmpty()) listState.scrollToItem(logs.lastIndex)
    }

    SegmentedControl(
        options = levels,
        selectedIndex = levels.indexOf(level),
        onSelect = { onLevel(levels[it]) }
    )

    Spacer(Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LogActionChip(if (paused) "继续" else "暂停", active = paused, onClick = if (paused) onResume else onPause)
        Spacer(Modifier.weight(1f))
        LogActionChip("清空", onClick = onClear)
        LogActionChip("导出", onClick = onExport)
        LogActionChip(
            if (follow) "暂停跟随" else "回到最新",
            active = !follow,
            onClick = { follow = !follow }
        )
    }

    Spacer(Modifier.height(8.dp))

    if (logs.isEmpty()) {
        EmptyState("等待日志…（产生代理流量后会出现）")
        return
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        items(logs) { entry ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(AppRadius.small))
                    .padding(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Tag(
                    text = entry.level.take(4),
                    color = when (entry.level) {
                        "error" -> MaterialTheme.colorScheme.error
                        "warning" -> warningColor()
                        else -> MaterialTheme.colorScheme.primary
                    }
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = entry.payload,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun LogActionChip(
    label: String,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(AppRadius.small)
    val color = if (active) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .height(32.dp)
            .clip(shape)
            .background(
                if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else MaterialTheme.colorScheme.surface
            )
            .border(
                1.dp,
                if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                shape
            )
            .clickable(onClickLabel = label, onClick = onClick)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1
        )
    }
}
