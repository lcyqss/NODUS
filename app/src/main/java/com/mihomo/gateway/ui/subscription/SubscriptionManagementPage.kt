package com.mihomo.gateway.ui.subscription

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mihomo.gateway.model.SubscriptionContribution
import com.mihomo.gateway.ui.components.AppCard
import com.mihomo.gateway.ui.components.BottomMessage
import com.mihomo.gateway.ui.components.SubPageHeader
import com.mihomo.gateway.ui.components.dismissMessageOnAnyTouch
import com.mihomo.gateway.ui.icons.GwIcon
import com.mihomo.gateway.ui.theme.warningColor
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * 订阅集合页：切换（单选）+ 对象管理（更新/编辑/删除）+ 添加/全部更新。
 * 单个订阅的属性在 [SubscriptionDetailPage] 里编辑。
 */
@Composable
fun SubscriptionManagementPage(
    vm: SubscriptionViewModel,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(16.dp)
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
    var addUrlVisible by rememberSaveable { mutableStateOf(false) }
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

    LaunchedEffect(nodeKey, refreshTick) {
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

    BackHandler(enabled = editing != null) { detailId = null }

    if (editing != null) {
        val current = editing
        Box(modifier.fillMaxSize()) {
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
        }
        return
    }

    Box(modifier.fillMaxSize().dismissMessageOnAnyTouch { vm.clearMessage() }) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .verticalScroll(rememberScrollState())
    ) {
        val headerActions: @Composable RowScope.() -> Unit = {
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
                addUrlVisible = false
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
        if (onBack != null) {
            SubPageHeader(
                title = "订阅管理",
                onBack = onBack,
                actions = headerActions
            )
        } else {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "订阅管理",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.weight(1f)
                )
                headerActions()
            }
        }

        Spacer(Modifier.height(12.dp))

        val templateProfile = subs.firstOrNull { it.id == settings.templateId }
        AppCard(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
        Row(
            Modifier.fillMaxWidth(),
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
                    "提供规则、DNS 与基础策略组",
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
        }

        Spacer(Modifier.height(10.dp))

        val hasValidFallback = settings.fallbackSubId.isNotBlank() &&
            subs.any { it.id == settings.fallbackSubId && it.id != settings.templateId }
        AppCard(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("模板故障切换", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(
                    if (settings.autoFailover) {
                        "更新失败时自动切到默认备用"
                    } else {
                        "开启后需先设置默认备用"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (settings.autoFailover && !hasValidFallback) {
                    Text(
                        "未设置默认备用，切换不会生效",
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
        }

        Spacer(Modifier.height(12.dp))

        if (subs.isEmpty()) {
            AppCard {
                Column {
                    Text("还没有订阅", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        "点右上角 ＋ 添加 Clash 订阅链接",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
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
    BottomMessage(
        message = message,
        onDismiss = vm::clearMessage,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp)
    )
    }

    if (showTemplatePicker) {
        val candidate = templatePickId?.let { id -> subs.firstOrNull { it.id == id } }
        TemplatePickerDialog(
            subscriptions = subs,
            selectedId = templatePickId,
            currentTemplateId = settings.templateId,
            busy = busy,
            onSelect = { templatePickId = it },
            onConfirm = {
                showTemplatePicker = false
                if (candidate != null) vm.switchTo(candidate)
            },
            onDismiss = { showTemplatePicker = false }
        )
    }

    if (confirmFailover) {
        FailoverConfirmDialog(
            onConfirm = {
                confirmFailover = false
                vm.setAutoFailover(true)
            },
            onDismiss = { confirmFailover = false }
        )
    }

    pendingDelete?.let { target ->
        val nextTemplate = subs.firstOrNull { it.id == settings.fallbackSubId && it.id != target.id }
            ?: subs.firstOrNull { it.id != target.id }
        val deleteMessage = if (target.id == settings.templateId) {
            if (nextTemplate != null) {
                "「${target.name}」是当前模板订阅，删除后会自动切换到「${nextTemplate.name}」作为模板；" +
                    "引用该订阅的策略枝干会重新解析节点。"
            } else {
                "「${target.name}」是唯一模板订阅，删除后保留当前节点配置，导入新订阅后可重新作为模板。"
            }
        } else {
            "将删除「${target.name}」及其缓存配置，引用它的策略枝干会重新解析节点。"
        }
        ConfirmDeleteSubscriptionDialog(
            message = deleteMessage,
            onConfirm = {
                pendingDeleteId = null
                vm.delete(target)
            },
            onDismiss = { pendingDeleteId = null }
        )
    }

    if (showAdd) {
        AddSubscriptionDialog(
            name = addName,
            url = addUrl,
            urlVisible = addUrlVisible,
            onNameChange = { addName = it },
            onUrlChange = { addUrl = it },
            onToggleUrlVisible = { addUrlVisible = !addUrlVisible },
            onConfirm = {
                showAdd = false
                vm.add(addName, addUrl)
                addName = ""
                addUrl = ""
                addUrlVisible = false
            },
            onDismiss = {
                showAdd = false
                addName = ""
                addUrl = ""
                addUrlVisible = false
            }
        )
    }
}
