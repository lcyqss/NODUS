package com.mihomo.gateway.ui.subscription

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mihomo.gateway.model.SubscriptionContribution
import com.mihomo.gateway.model.SubscriptionProfile
import com.mihomo.gateway.ui.components.SubPageHeader
import com.mihomo.gateway.ui.icons.GwIcon
import com.mihomo.gateway.ui.theme.warningColor
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/**
 * 订阅集合页：切换（单选）+ 对象管理（更新/编辑/删除）+ 添加/全部更新。
 * 单个订阅的属性在 [SubscriptionDetailPage] 里编辑。
 */
@Composable
fun SubscriptionManagementPage(
    vm: SubscriptionViewModel,
    onBack: () -> Unit
) {
    val settings by vm.settings.collectAsState()
    val subs by vm.subscriptions.collectAsState()
    val busy by vm.busy.collectAsState()
    val switchingId by vm.switchingId.collectAsState()
    val providerChecking by vm.providerChecking.collectAsState()
    val message by vm.message.collectAsState()
    val refreshTick by vm.refreshTick.collectAsState()
    val providerRefreshTick by vm.providerRefreshTick.collectAsState()
    val providerRefreshing by vm.providerRefreshing.collectAsState()
    val providerRefreshingName by vm.providerRefreshingName.collectAsState()

    var showAdd by rememberSaveable { mutableStateOf(false) }
    var addName by rememberSaveable { mutableStateOf("") }
    var addUrl by rememberSaveable { mutableStateOf("") }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmFailover by remember { mutableStateOf(false) }
    var showTemplatePicker by remember { mutableStateOf(false) }
    var templatePickId by remember { mutableStateOf<String?>(null) }
    var nodeTotals by remember { mutableStateOf<Map<String, Int?>>(emptyMap()) }
    var contributions by remember { mutableStateOf<Map<String, SubscriptionContribution>>(emptyMap()) }
    val editing = detailId?.let { id -> subs.firstOrNull { it.id == id } }
    val pendingDelete = pendingDeleteId?.let { id -> subs.firstOrNull { it.id == id } }
    val nodeKey = subs.joinToString("|") { "${it.id}:${it.lastUpdateAt}:${it.nodeCount}:${it.url}" } +
        "|${settings.templateId}"

    LaunchedEffect(nodeKey, refreshTick, detailId) {
        val results = coroutineScope {
            subs.map { item ->
                async {
                    val total = runCatching { vm.nodeCount(item) }.getOrNull()
                    val contribution = runCatching { vm.contribution(item) }
                        .getOrDefault(SubscriptionContribution())
                    Triple(item.id, total, contribution)
                }
            }.awaitAll()
        }
        nodeTotals = results.associate { it.first to it.second }
        contributions = results.associate { it.first to it.third }
    }

    LaunchedEffect(message) {
        if (message != null) {
            delay(4000)
            vm.clearMessage()
        }
    }

    BackHandler(enabled = editing != null) { detailId = null }

    if (editing != null) {
        val current = editing
        SubscriptionDetailPage(
            profile = current,
            active = current.id == settings.templateId,
            fallback = current.id == settings.fallbackSubId,
            busy = busy,
            switching = switchingId == current.id,
            message = message,
            providerChecking = providerChecking,
            onBack = { detailId = null },
            onSave = { name, url -> vm.save(current, name, url) },
            onSaveAndUpdate = { name, url -> vm.saveAndUpdate(current, name, url) },
            onSetInterval = { hours -> vm.setInterval(current, hours) },
            onToggleFallback = { vm.toggleFallback(current) },
            onToggleNodeSource = { vm.setNodeSourceEnabled(current, !current.enabledAsNodeSource) },
            onRefreshReferencedBranches = { vm.refreshReferencedBranches(current) },
            onDelete = {
                vm.delete(current)
                detailId = null
            },
            onProviderHealthCheck = vm::healthCheckProvider,
            loadProviders = { vm.providers(current) },
            contribution = contributions[current.id],
            providerRefreshTick = providerRefreshTick,
            providerRefreshing = providerRefreshing == current.id,
            providerRefreshingName = providerRefreshingName,
            onRefreshProviders = { vm.refreshProviders(current) },
            onRefreshProvider = { providerName -> vm.refreshProvider(current, providerName) }
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        SubPageHeader(
            title = "订阅管理",
            onBack = onBack
        ) {
            IconButton(onClick = { vm.updateAll() }, enabled = !busy) {
                GwIcon(
                    GwIcon.Refresh,
                    Modifier.size(20.dp),
                    tint = if (busy) MaterialTheme.colorScheme.outline
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    contentDescription = "更新全部订阅"
                )
            }
            IconButton(onClick = {
                addName = ""
                addUrl = ""
                showAdd = true
            }, enabled = !busy) {
                GwIcon(
                    GwIcon.Plus,
                    Modifier.size(22.dp),
                    tint = if (busy) MaterialTheme.colorScheme.outline
                    else MaterialTheme.colorScheme.primary,
                    contentDescription = "添加订阅"
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
        }

        val templateProfile = subs.firstOrNull { it.id == settings.templateId }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("规则模板", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(
                    templateProfile?.name ?: "尚未选择模板",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    "提供规则、DNS、端口与基础策略组；所有订阅默认作为节点源进入节点池。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            TextButton(
                onClick = {
                    templatePickId = templateProfile?.id ?: subs.firstOrNull()?.id
                    showTemplatePicker = true
                },
                enabled = !busy && subs.isNotEmpty()
            ) { Text(if (templateProfile == null) "选择模板" else "更换模板") }
        }

        Spacer(Modifier.height(10.dp))

        val hasValidFallback = settings.fallbackSubId.isNotBlank() &&
            subs.any { it.id == settings.fallbackSubId && it.id != settings.templateId }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("模板故障切换", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(
                    if (settings.autoFailover) {
                        "模板订阅更新失败时自动切到默认备用，原模板保留为备用"
                    } else {
                        "默认关闭；开启后仅在设置「默认备用」时生效"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (settings.autoFailover && !hasValidFallback) {
                    Text(
                        "尚未设置默认备用订阅，故障切换目前不会生效；请在其它订阅菜单中选择「设为默认备用」",
                        style = MaterialTheme.typography.bodySmall,
                        color = warningColor()
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = settings.autoFailover,
                onCheckedChange = { checked ->
                    if (checked) confirmFailover = true else vm.setAutoFailover(false)
                },
                enabled = !busy
            )
        }

        Spacer(Modifier.height(12.dp))

        if (subs.isEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(16.dp)
            ) {
                Text("还没有订阅", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(
                    "点右上角 ＋ 添加 Clash 订阅链接",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            subs.forEachIndexed { index, item ->
                SubscriptionCard(
                    item = item,
                    active = item.id == settings.templateId,
                    fallback = item.id == settings.fallbackSubId && item.id != settings.templateId,
                    nodeCount = if (nodeTotals.containsKey(item.id)) {
                        nodeTotals[item.id]
                    } else {
                        item.nodeCount.takeIf { it > 0 }
                    },
                    canMoveUp = index > 0,
                    canMoveDown = index < subs.lastIndex,
                    contribution = contributions[item.id],
                    busy = busy,
                    switching = switchingId == item.id,
                    onUpdate = { vm.update(item) },
                    onRefreshProviders = { vm.refreshProviders(item) },
                    onSetTemplate = {
                        templatePickId = item.id
                        showTemplatePicker = true
                    },
                    onToggleNodeSource = { vm.setNodeSourceEnabled(item, !item.enabledAsNodeSource) },
                    onToggleFallback = { vm.toggleFallback(item) },
                    onMoveUp = { vm.move(item, true) },
                    onMoveDown = { vm.move(item, false) },
                    onEdit = { detailId = item.id },
                    onDelete = { pendingDeleteId = item.id }
                )
                if (index != subs.lastIndex) Spacer(Modifier.height(8.dp))
            }
        }

        Spacer(Modifier.height(12.dp))
    }

    if (showTemplatePicker) {
        val candidate = templatePickId?.let { id -> subs.firstOrNull { it.id == id } }
        AlertDialog(
            onDismissRequest = { showTemplatePicker = false },
            title = { Text("选择规则模板") },
            text = {
                Column {
                    Text(
                        "模板决定规则、DNS、端口和基础策略组；切换后会重新应用配置，现有设备/域名策略枝干快照会保留。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    subs.forEach { item ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { templatePickId = item.id }
                                .padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = templatePickId == item.id,
                                onClick = { templatePickId = item.id }
                            )
                            Column(Modifier.weight(1f)) {
                                Text(item.name, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    if (item.id == settings.templateId) "当前模板" else
                                        if (item.enabledAsNodeSource) "节点源" else "节点源已暂停",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy && candidate != null && candidate.id != settings.templateId,
                    onClick = {
                        showTemplatePicker = false
                        if (candidate != null) vm.switchTo(candidate)
                    }
                ) { Text("设为模板") }
            },
            dismissButton = {
                TextButton(onClick = { showTemplatePicker = false }) { Text("取消") }
            }
        )
    }

    if (confirmFailover) {
        AlertDialog(
            onDismissRequest = { confirmFailover = false },
            title = { Text("开启模板故障切换？") },
            text = {
                Text(
                    "模板订阅更新或应用失败时，会自动切换到标记为「默认备用」的订阅，并把原模板保留为备用以便手动回滚。\n\n" +
                        "仅在已设置有效的默认备用订阅时生效；普通节点失效由策略枝干独立刷新，不依赖此开关。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmFailover = false
                    vm.setAutoFailover(true)
                }) { Text("开启") }
            },
            dismissButton = {
                TextButton(onClick = { confirmFailover = false }) { Text("取消") }
            }
        )
    }

    pendingDelete?.let { target ->
        val nextTemplate = subs.firstOrNull { it.id == settings.fallbackSubId && it.id != target.id }
            ?: subs.firstOrNull { it.id != target.id }
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text("删除订阅？") },
            text = {
                Text(
                    if (target.id == settings.templateId) {
                        if (nextTemplate != null) {
                            "「${target.name}」是当前模板订阅，删除后会自动切换到「${nextTemplate.name}」作为模板；" +
                                "引用该订阅的策略枝干会重新解析节点。"
                        } else {
                            "「${target.name}」是唯一模板订阅，删除后保留当前节点配置，导入新订阅后可重新作为模板。"
                        }
                    } else {
                        "将删除「${target.name}」及其缓存配置，引用它的策略枝干会重新解析节点。"
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingDeleteId = null
                    vm.delete(target)
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) { Text("取消") }
            }
        )
    }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = {
                showAdd = false
                addName = ""
                addUrl = ""
            },
            title = { Text("添加订阅") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = addName,
                        onValueChange = { addName = it },
                        label = { Text("名称（可留空）") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = addUrl,
                        onValueChange = { addUrl = it },
                        label = { Text("订阅链接") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showAdd = false
                    vm.add(addName, addUrl)
                    addName = ""
                    addUrl = ""
                }) { Text("导入") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showAdd = false
                    addName = ""
                    addUrl = ""
                }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun SubscriptionCard(
    item: SubscriptionProfile,
    active: Boolean,
    fallback: Boolean,
    nodeCount: Int?,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    contribution: SubscriptionContribution?,
    busy: Boolean,
    switching: Boolean,
    onUpdate: () -> Unit,
    onRefreshProviders: () -> Unit,
    onSetTemplate: () -> Unit,
    onToggleNodeSource: () -> Unit,
    onToggleFallback: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable { onEdit() }
            .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (active) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "模板",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (fallback) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "备用",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                if (!active && !item.enabledAsNodeSource) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "节点源已暂停",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
            Text(
                buildString {
                    append(if (nodeCount != null && nodeCount > 0) "$nodeCount 节点" else "节点数未知")
                    append(" · ")
                    append(if (item.autoUpdateMinutes > 0) intervalLabel(item.autoUpdateMinutes) else "自动更新关闭")
                    append(" · ")
                    append(if (item.lastUpdateAt <= 0) "未更新" else formatTime(item.lastUpdateAt))
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (contribution != null) {
                Text(
                    "节点池：本地 ${contribution.localNodes} / Provider ${contribution.providerNodes}" +
                        " · 被 ${contribution.referencedBranches} 个设备/域名策略引用",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                maskUrl(item.url),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.lastError.isNotBlank()) {
                Text(
                    "上次更新失败：${item.lastError}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (item.providerError.isNotBlank()) {
                Text(
                    "Provider 缓存：${item.providerError}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (switching) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            Box {
                IconButton(onClick = { menu = true }, enabled = !busy) {
                    GwIcon(
                        GwIcon.More,
                        Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        contentDescription = "更多操作"
                    )
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (!active) {
                        DropdownMenuItem(
                            text = { Text("设为模板订阅") },
                            onClick = {
                                menu = false
                                onSetTemplate()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (item.enabledAsNodeSource) "暂停节点池贡献" else "恢复节点池贡献") },
                            onClick = {
                                menu = false
                                onToggleNodeSource()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("立即更新") },
                        onClick = {
                            menu = false
                            onUpdate()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("刷新 Provider 缓存") },
                        onClick = {
                            menu = false
                            onRefreshProviders()
                        }
                    )
                    if (!active) {
                        DropdownMenuItem(
                            text = { Text(if (fallback) "取消默认备用" else "设为默认备用") },
                            onClick = {
                                menu = false
                                onToggleFallback()
                            }
                        )
                    }
                    if (canMoveUp) {
                        DropdownMenuItem(
                            text = { Text("上移") },
                            onClick = {
                                menu = false
                                onMoveUp()
                            }
                        )
                    }
                    if (canMoveDown) {
                        DropdownMenuItem(
                            text = { Text("下移") },
                            onClick = {
                                menu = false
                                onMoveDown()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("编辑") },
                        onClick = {
                            menu = false
                            onEdit()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menu = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}
