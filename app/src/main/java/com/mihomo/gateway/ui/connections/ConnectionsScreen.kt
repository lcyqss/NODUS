package com.mihomo.gateway.ui.connections

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mihomo.gateway.data.catalog.NodeDisplayNames
import com.mihomo.gateway.di.AppContainer
import com.mihomo.gateway.model.ConnectionInfo
import com.mihomo.gateway.ui.components.BottomMessage
import com.mihomo.gateway.ui.components.EmptyState
import com.mihomo.gateway.ui.components.dismissMessageOnAnyTouch
import com.mihomo.gateway.ui.components.RootResetEffect
import com.mihomo.gateway.ui.theme.successColor
import com.mihomo.gateway.ui.icons.GwIcon
import com.mihomo.gateway.ui.components.SearchBar
import com.mihomo.gateway.ui.components.SegmentedControl

@Composable
fun ConnectionsScreen(vm: ConnectionsViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    var expandedId by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    var frozen by remember { mutableStateOf<List<ConnectionInfo>>(emptyList()) }
    var deviceFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var activityFilter by rememberSaveable { mutableIntStateOf(0) }
    var showCleanDialog by remember { mutableStateOf(false) }
    var showAutoDialog by remember { mutableStateOf(false) }
    var showCloseAllDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    val autoCleanConfig by vm.autoCleanConfig.collectAsState()
    val message by vm.message.collectAsState()
    var aliasTarget by remember { mutableStateOf<DeviceSeen?>(null) }
    var pendingDirect by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingClearDirect by remember { mutableStateOf<Pair<String, String>?>(null) }
    RootResetEffect {
        expandedId = null
        query = ""
        deviceFilter = null
        activityFilter = 0
        mode = 0
    }
    val directMacs by vm.directMacs.collectAsState()

    val neighborMap by vm.neighborMap.collectAsState()
    val deviceHistory by vm.deviceHistory.collectAsState()
    val nodeNames by vm.nodeNames.collectAsState()

    val macOf: (String) -> String = { ip -> neighborMap[ip]?.mac ?: "-" }
    val labelOf: (String) -> String = { ip ->
        if (ip.isBlank()) "未知设备"
        else deviceHistory[ip]?.label ?: neighborMap[ip]?.hostname?.takeIf { it.isNotBlank() } ?: ip
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var screenVisible by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> screenVisible = true
                Lifecycle.Event.ON_STOP -> screenVisible = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            vm.stopPolling()
        }
    }
    LaunchedEffect(paused, screenVisible) {
        if (!screenVisible) {
            vm.stopPolling()
        } else if (paused) {
            frozen = state.connections
            vm.stopPolling()
        } else {
            vm.startPolling()
        }
    }

    val raw = if (paused) frozen else state.connections
    val deviceFiltered = if (deviceFilter == null) raw else raw.filter { it.sourceIP == deviceFilter }
    val activeCount = deviceFiltered.count { !it.inactive }
    val idleCount = deviceFiltered.count { it.inactive }
    val data = when (activityFilter) {
        1 -> deviceFiltered.filter { !it.inactive }
        2 -> deviceFiltered.filter { it.inactive }
        else -> deviceFiltered
    }
    val nodeLabel: (String) -> String = { nodeName -> NodeDisplayNames.resolve(nodeName, nodeNames) }
    val filtered = remember(data, query, nodeNames) {
        if (query.isBlank()) data
        else data.filter {
            it.host.contains(query, true) ||
                it.rule.contains(query, true) ||
                it.sourceIP.contains(query, true) ||
                it.chains.any { c -> c.contains(query, true) || nodeLabel(c).contains(query, true) }
        }
    }

    // 被展开的连接已关闭或被筛选隐藏时自动收回，避免返回键先“空按”一次
    LaunchedEffect(expandedId, filtered) {
        val id = expandedId ?: return@LaunchedEffect
        if (filtered.none { it.id == id }) expandedId = null
    }

    // 系统返回逐层收起临时状态：展开的连接 → 搜索 → 设备筛选 → 活跃筛选 → 拓扑视图（弹窗/菜单由各自窗口优先处理）
    BackHandler(
        enabled = expandedId != null || query.isNotBlank() || deviceFilter != null ||
            activityFilter != 0 || mode != 0
    ) {
        when {
            expandedId != null -> expandedId = null
            query.isNotBlank() -> query = ""
            deviceFilter != null -> deviceFilter = null
            activityFilter != 0 -> activityFilter = 0
            else -> mode = 0
        }
    }

    Box(Modifier.fillMaxSize().dismissMessageOnAnyTouch { vm.clearMessage() }) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${data.size} 条连接",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1
                )
                Text(
                    "上传 ${formatBytes(data.sumOf { it.upload })}   下载 ${formatBytes(data.sumOf { it.download })}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            HeaderIcon(
                if (paused) GwIcon.Play else GwIcon.Pause,
                label = if (paused) "继续刷新" else "暂停刷新",
                selected = paused
            ) {
                paused = !paused
                if (!paused) frozen = emptyList()
            }
            Box {
                HeaderIcon(
                    GwIcon.More,
                    label = "连接管理"
                ) { showMoreMenu = true }
                DropdownMenu(
                    expanded = showMoreMenu,
                    onDismissRequest = { showMoreMenu = false }
                ) {
                    val cleanable = vm.cleanCandidates(deviceFilter).size
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (cleanable > 0) "清理空闲连接（$cleanable）" else "清理空闲连接"
                            )
                        },
                        enabled = cleanable > 0,
                        onClick = {
                            showMoreMenu = false
                            showCleanDialog = true
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (autoCleanConfig.first) "自动清理：已开启" else "自动清理：未开启") },
                        onClick = {
                            showMoreMenu = false
                            showAutoDialog = true
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("关闭全部连接", color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            showMoreMenu = false
                            showCloseAllDialog = true
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        SegmentedControl(
            options = listOf("列表", "拓扑表", "拓扑图"),
            selectedIndex = mode,
            onSelect = {
                if (it != mode) expandedId = null
                mode = it
            },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))

        SearchBar(
            value = query,
            onValueChange = { query = it },
            placeholder = if (mode == 0) "搜索域名 / 客户端 IP / 规则" else "过滤客户端 / 节点 / 规则"
        )
        Spacer(Modifier.height(8.dp))

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ActivityChip("全部 ${deviceFiltered.size}", activityFilter == 0) { activityFilter = 0 }
            ActivityChip("活跃 $activeCount", activityFilter == 1) { activityFilter = 1 }
            ActivityChip("空闲 $idleCount", activityFilter == 2) { activityFilter = 2 }
        }

        if (showCleanDialog) {
            val count = vm.cleanCandidates(deviceFilter).size
            com.mihomo.gateway.ui.components.ConfirmDialog(
                title = "清理空闲连接",
                message = "将关闭 $count 条空闲超过 10 分钟且没有任何流量的连接。",
                confirmLabel = "清理",
                destructive = true,
                onConfirm = {
                    showCleanDialog = false
                    vm.cleanIdle(deviceFilter)
                },
                onDismiss = { showCleanDialog = false }
            )
        }

        if (showAutoDialog) {
            val enabled = autoCleanConfig.first
            val threshold = autoCleanConfig.second
            AlertDialog(
                onDismissRequest = { showAutoDialog = false },
                title = { Text("自动清理空闲连接") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("超过 $threshold 条时自动清理", Modifier.weight(1f))
                            Switch(
                                checked = enabled,
                                onCheckedChange = { vm.setAutoClean(it, threshold) }
                            )
                        }
                        Text(
                            "清理条件：空闲超过 30 分钟且无流量；默认关闭。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text("触发阈值", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(500, 800, 1200, 2000).forEach { value ->
                                ActivityChip("$value", threshold == value) {
                                    vm.setAutoClean(enabled, value)
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showAutoDialog = false }) { Text("完成") }
                }
            )
        }

        if (showCloseAllDialog) {
            com.mihomo.gateway.ui.components.ConfirmDialog(
                title = "关闭全部连接",
                message = "将关闭全部 ${raw.size} 条连接（含活跃连接），" +
                    "所有设备的当前会话都会中断，且无法恢复。",
                confirmLabel = "全部关闭",
                destructive = true,
                onConfirm = {
                    showCloseAllDialog = false
                    vm.closeAll()
                },
                onDismiss = { showCloseAllDialog = false }
            )
        }

        if (deviceHistory.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            RecentDevices(
                devices = deviceHistory.values.sortedByDescending { it.lastSeen },
                online = data.map { it.sourceIP }.toSet(),
                selected = deviceFilter,
                onSelect = { ip -> deviceFilter = if (ip == null || deviceFilter == ip) null else ip },
                onRename = { device -> aliasTarget = device }
            )
            Spacer(Modifier.height(6.dp))
        }

        aliasTarget?.let { device ->
            var aliasInput by remember(device.ip, device.mac) { mutableStateOf(vm.aliasOf(device)) }
            AlertDialog(
                onDismissRequest = { aliasTarget = null },
                title = { Text("设备别名") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            buildString {
                                append(device.ip)
                                if (device.mac.isNotBlank()) append(" · ").append(device.mac)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = aliasInput,
                            onValueChange = { aliasInput = it },
                            label = { Text("别名") },
                            placeholder = { Text("例如 客厅电视") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                onClick = {
                                    vm.setAlias(device, "")
                                    aliasTarget = null
                                }
                            ) { Text("清除别名") }
                            if (isValidMac(device.mac)) {
                                if (directMacs.contains(device.mac.lowercase())) {
                                    TextButton(
                                        onClick = {
                                            pendingClearDirect = device.ip to device.mac
                                            aliasTarget = null
                                        }
                                    ) { Text("取消直连设备") }
                                } else {
                                    TextButton(
                                        onClick = {
                                            pendingDirect = device.ip to device.mac
                                            aliasTarget = null
                                        }
                                    ) { Text("设为直连设备") }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        vm.setAlias(device, aliasInput)
                        aliasTarget = null
                    }) { Text("保存") }
                },
                dismissButton = {
                    TextButton(onClick = { aliasTarget = null }) { Text("取消") }
                }
            )
        }

        pendingDirect?.let { (ip, mac) ->
            AlertDialog(
                onDismissRequest = { pendingDirect = null },
                title = { Text("设为直连设备？") },
                text = {
                    Text(
                        "将把 $ip（$mac）设为直连设备，该设备流量会绕过 NODUS 透明代理。\n\n" +
                            "若该设备已有策略，原条件配置会保留，仅模式改为直连；可在「分流 → 设备策略」中修改或停用。"
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        pendingDirect = null
                        vm.makeDeviceDirect(ip, mac)
                    }) { Text("设为直连") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDirect = null }) { Text("取消") }
                }
            )
        }

        pendingClearDirect?.let { (ip, mac) ->
            AlertDialog(
                onDismissRequest = { pendingClearDirect = null },
                title = { Text("取消直连设备？") },
                text = {
                    Text(
                        "将把 $ip（$mac）的设备策略从直连恢复为规则模式；" +
                            "原有节点条件会保留，可在「分流 → 设备策略」中进一步调整或删除。"
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        pendingClearDirect = null
                        vm.clearDeviceDirect(ip, mac)
                    }) { Text("取消直连") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingClearDirect = null }) { Text("保留直连") }
                }
            )
        }

        state.error?.let {
            Text("错误: $it", color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(6.dp))
        }

        if (filtered.isEmpty()) {
            EmptyState(
                when {
                    activityFilter == 1 -> "暂无活跃连接"
                    activityFilter == 2 -> "暂无空闲连接"
                    mode == 0 -> "暂无活动连接"
                    else -> "暂无活动连接，无法生成拓扑"
                }
            )
            return@Column
        }

        when (mode) {
            0 -> ConnectionList(
                connections = filtered,
                expandedId = expandedId,
                onToggle = { id -> expandedId = if (expandedId == id) null else id },
                onClose = { id -> vm.close(id) },
                macOf = macOf,
                onQuickRule = { host, action -> vm.addQuickRule(host, action) },
                onOpenDevicePolicy = { AppContainer.navigator.openRulesSection(0) },
                onMakeDeviceDirect = { ip, mac -> pendingDirect = ip to mac },
                directMacs = directMacs,
                nodeLabel = nodeLabel,
                onCancelDirect = { ip, mac -> pendingClearDirect = ip to mac }
            )

            1 -> {
                val rows = remember(filtered) { aggregate(filtered) }
                TopologyTable(rows, data, labelOf, nodeLabel)
            }

            else -> TopologyGraph(filtered, labelOf, nodeNames = nodeNames)
        }
    }
    BottomMessage(
        message = message,
        onDismiss = vm::clearMessage,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp)
    )
    }
}

@Composable
private fun ConnectionList(
    connections: List<ConnectionInfo>,
    expandedId: String?,
    onToggle: (String) -> Unit,
    onClose: (String) -> Unit,
    macOf: (String) -> String,
    onQuickRule: (String, QuickRuleAction) -> Unit,
    onOpenDevicePolicy: () -> Unit,
    onMakeDeviceDirect: (String, String) -> Unit,
    directMacs: Set<String> = emptySet(),
    nodeLabel: (String) -> String = { it },
    onCancelDirect: (String, String) -> Unit = { _, _ -> }
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(connections, key = { it.id }) { conn ->
            val mac = macOf(conn.sourceIP)
            ConnectionRow(
                conn = conn,
                expanded = expandedId == conn.id,
                onToggle = { onToggle(conn.id) },
                onClose = { onClose(conn.id) },
                mac = mac,
                onQuickRule = onQuickRule,
                onOpenDevicePolicy = onOpenDevicePolicy,
                onMakeDeviceDirect = { deviceMac -> onMakeDeviceDirect(conn.sourceIP, deviceMac) },
                isDirectDevice = mac.isNotBlank() && directMacs.contains(mac.lowercase()),
                nodeLabel = nodeLabel,
                onCancelDirect = { deviceMac -> onCancelDirect(conn.sourceIP, deviceMac) }
            )
        }
    }
}

@Composable
private fun TopologyTable(
    rows: List<TopoRow>,
    all: List<ConnectionInfo>,
    labelOf: (String) -> String,
    nodeLabel: (String) -> String = { it }
) {
    val devices = all.map { it.sourceIP }.distinct().size
    val totalTraffic = rows.sumOf { it.traffic }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    val sortedRows = remember(rows, sort) {
        when (sort) {
            0 -> rows.sortedByDescending { it.traffic }
            1 -> rows.sortedBy { it.clientIp }
            else -> rows.sortedBy { it.rule }
        }
    }

    var sortMenu by remember { mutableStateOf(false) }
    val sortLabels = listOf("流量 ↓", "设备", "规则")

    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Column {
                Text("设备", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("$devices", style = MaterialTheme.typography.titleMedium)
            }
            Column {
                Text("连接", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${all.size}", style = MaterialTheme.typography.titleMedium)
            }
            Column {
                Text("流量", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(formatBytes(totalTraffic), style = MaterialTheme.typography.titleMedium)
            }
        }
        Box {
            TextButton(
                onClick = { sortMenu = true },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp)
            ) {
                Text(
                    "排序 ${sortLabels[sort]}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    " ▾",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                sortLabels.forEachIndexed { index, label ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        trailingIcon = {
                            if (sort == index) {
                                Text("✓", color = MaterialTheme.colorScheme.primary)
                            }
                        },
                        onClick = {
                            sort = index
                            sortMenu = false
                        }
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(4.dp))

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(sortedRows, key = { "${it.clientIp}|${it.clientPort}|${it.group}|${it.proxy}|${it.rule}" }) { row ->
            com.mihomo.gateway.ui.components.AppCard(
                modifier = Modifier.alpha(if (row.count > 0 && row.idleCount >= row.count) 0.42f else 1f),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        labelOf(row.clientIp),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        if (row.idleCount > 0) "${row.count} 条 · ${row.idleCount} 空闲" else "${row.count} 条",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "${if (row.clientIp.isBlank()) "未知设备" else "${row.clientIp}:${row.clientPort}"} → ${nodeLabel(row.proxy)}  (${groupLabel(row.group)})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        row.rule,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        formatBytes(row.traffic),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}

@Composable
internal fun ConnectionRow(
    conn: ConnectionInfo,
    expanded: Boolean,
    onToggle: () -> Unit,
    onClose: () -> Unit,
    mac: String,
    onQuickRule: (String, QuickRuleAction) -> Unit,
    onOpenDevicePolicy: () -> Unit,
    onMakeDeviceDirect: (String) -> Unit,
    isDirectDevice: Boolean = false,
    nodeLabel: (String) -> String = { it },
    onCancelDirect: (String) -> Unit = {},
    nowMillis: Long = System.currentTimeMillis()
) {
    com.mihomo.gateway.ui.components.AppCard(
        modifier = Modifier
            .alpha(if (conn.inactive) 0.42f else 1f)
            .clickable(onClick = onToggle),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        borderColor = if (expanded) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    conn.host.ifBlank { "-" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
                Text(
                    buildString {
                        append(conn.policySource.ifBlank { "普通设备" })
                        append(" · ").append(conn.network)
                        append(" · ").append(conn.rule.ifBlank { "-" })
                        append(" · ").append(conn.chains.joinToString(" › ") { nodeLabel(it) })
                        if (conn.inactive) append(" · 空闲 ").append(formatIdle(conn.idleSeconds))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Text(
                    "上传 ${formatBytes(conn.upload)}   下载 ${formatBytes(conn.download)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClickLabel = "关闭连接", onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                GwIcon(
                    GwIcon.Close,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }

        if (expanded) {
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            KeyValue(
                "源地址",
                if (conn.sourceIP.isBlank()) "-"
                else "${conn.sourceIP}:${conn.sourcePort}".trimEnd(':')
            )
            KeyValue("MAC", mac)
            KeyValue("策略来源", conn.policySource.ifBlank { "普通设备" })
            KeyValue("目标地址", conn.destinationIP.ifBlank { "-" })
            KeyValue("网络类型", conn.network)
            KeyValue("规则", buildString {
                append(conn.rule.ifBlank { "-" })
                if (conn.rulePayload.isNotBlank()) append(": ${conn.rulePayload}")
            })
            KeyValue("链路", conn.chains.joinToString(" › ") { nodeLabel(it) }.ifBlank { "-" })
            KeyValue("已持续", formatDuration((nowMillis - conn.start).coerceAtLeast(0L)))
            if (conn.host.isNotBlank() || isValidMac(mac)) {
                Spacer(Modifier.height(2.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "快捷操作",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (conn.host.isNotBlank()) {
                        QuickRuleChip("直连") { onQuickRule(conn.host, QuickRuleAction.DIRECT) }
                        QuickRuleChip("走代理") { onQuickRule(conn.host, QuickRuleAction.PROXY) }
                        QuickRuleChip("拦截") { onQuickRule(conn.host, QuickRuleAction.REJECT) }
                    }
                    QuickRuleChip("设备策略") { onOpenDevicePolicy() }
                    if (isValidMac(mac)) {
                        if (isDirectDevice) {
                            QuickRuleChip("取消直连设备") { onCancelDirect(mac) }
                        } else {
                            QuickRuleChip("设为直连设备") { onMakeDeviceDirect(mac) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickRuleChip(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
            .clickable(onClickLabel = "添加$text 规则", onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}

@Composable
private fun KeyValue(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentDevices(
    devices: List<DeviceSeen>,
    online: Set<String>,
    selected: String?,
    onSelect: (String?) -> Unit,
    onRename: (DeviceSeen) -> Unit
) {
    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            val active = selected == null
            Row(
                Modifier
                    .clickable { onSelect(null) }
                    .background(
                        if (active) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surface,
                        RoundedCornerShape(50)
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) { Text("全部", style = MaterialTheme.typography.labelSmall) }
        }
        items(devices, key = { it.ip }) { device ->
            val isOnline = online.contains(device.ip)
            val active = selected == device.ip
            val onlineColor = successColor()
            Row(
                Modifier
                    .combinedClickable(
                        onClickLabel = "筛选设备 ${device.label}",
                        onLongClickLabel = "重命名设备",
                        onClick = { onSelect(device.ip) },
                        onLongClick = { onRename(device) }
                    )
                    .background(
                        if (active) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surface,
                        RoundedCornerShape(50)
                    )
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .height(6.dp)
                        .width(6.dp)
                        .background(
                            if (isOnline) onlineColor else MaterialTheme.colorScheme.outline,
                            androidx.compose.foundation.shape.CircleShape
                        )
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (device.traffic > 0) "${device.label} · ${formatBytes(device.traffic)}"
                    else device.label,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
internal fun ActivityChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val bg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        text,
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .then(
                if (!selected) {
                    Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), shape)
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        style = MaterialTheme.typography.labelSmall,
        color = fg
    )
}

@Composable
internal fun HeaderIcon(
    icon: GwIcon,
    label: String,
    selected: Boolean = false,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                else Color.Transparent
            )
            .clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        GwIcon(
            icon,
            Modifier.size(20.dp),
            tint = if (selected) MaterialTheme.colorScheme.primary else tint,
            contentDescription = label
        )
    }
}
