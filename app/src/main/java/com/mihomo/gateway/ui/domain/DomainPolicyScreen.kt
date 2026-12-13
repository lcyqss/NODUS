package com.mihomo.gateway.ui.domain

import com.mihomo.gateway.ui.components.PolicyCard as SharedPolicyCard
import com.mihomo.gateway.ui.components.PolicyCountChip
import com.mihomo.gateway.ui.components.PolicySmallAction

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mihomo.gateway.model.DomainMatchKind
import com.mihomo.gateway.model.DomainPattern
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.DomainPolicyConflicts
import com.mihomo.gateway.model.DomainTargetMode
import com.mihomo.gateway.model.NodeTag
import com.mihomo.gateway.model.TagExpr
import com.mihomo.gateway.ui.components.BottomMessage
import com.mihomo.gateway.ui.components.dismissMessageOnAnyTouch
import com.mihomo.gateway.ui.components.TargetPickerDialog
import com.mihomo.gateway.ui.policy.SelectorEditor

@Composable
fun DomainPolicyScreen(vm: DomainPolicyViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    var editing by remember { mutableStateOf<DomainPolicy?>(null) }
    var editingIsNew by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<DomainPolicy?>(null) }
    val conflicts = remember(state.policies) { DomainPolicyConflicts.find(state.policies) }

    LaunchedEffect(Unit) { vm.refresh() }
    Box(
        Modifier
            .fillMaxSize()
            .dismissMessageOnAnyTouch { vm.clearMessage() }
    ) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PolicyCountChip("${state.policies.size} 条策略")
                    PolicyCountChip("${state.policies.count { it.enabled }} 条启用", highlighted = true)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "按域名选择节点/条件，仅普通设备生效",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = {
                editingIsNew = true
                editing = vm.newPolicy()
            }) { Text("添加") }
        }

        state.message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }

        if (conflicts.isNotEmpty()) {
            Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "域名重叠提示",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error
                    )
                    conflicts.take(8).forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                    if (conflicts.size > 8) {
                        Text(
                            "还有 ${conflicts.size - 8} 条重叠…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (state.policies.isEmpty()) {
            Card(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text("还没有域名策略", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "添加后可为普通设备按域名选择节点/条件，并支持回落。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        state.policies.forEach { policy ->
            val primaryCount = vm.matchNodes(policy.primary.expr).size
            val fallbackCount = if (policy.fallback.expr == null) 0
            else vm.matchNodes(policy.fallback.expr).size
            DomainPolicyListCard(
                policy = policy,
                tags = state.tags,
                primaryCount = primaryCount,
                fallbackCount = fallbackCount,
                onToggle = { vm.setEnabled(policy, it) },
                onClick = {
                    editingIsNew = false
                    editing = policy
                },
                onMoveUp = { vm.move(policy, true) },
                onMoveDown = { vm.move(policy, false) },
                onDelete = { confirmDelete = policy }
            )
            Spacer(Modifier.height(8.dp))
        }
    }
    BottomMessage(
        message = state.message,
        onDismiss = vm::clearMessage,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp, start = 16.dp, end = 16.dp)
    )
    }

    editing?.let { policy ->
        key(policy.id) {
            DomainPolicyEditor(
                initial = policy,
                isNew = editingIsNew,
                targets = state.targets,
                tags = state.tags,
                matchNodes = vm::matchNodes,
                busy = state.busy,
                onSave = {
                    vm.save(it)
                    editing = null
                },
                onDismiss = { editing = null }
            )
        }
    }

    confirmDelete?.let { policy ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("删除域名策略") },
            text = { Text("确定删除「${policy.displayName}」吗？") },
            confirmButton = {
                TextButton(onClick = {
                    vm.delete(policy)
                    confirmDelete = null
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text("取消") }
            }
        )
    }
}

private fun domainSummary(policy: DomainPolicy): String {
    if (policy.patterns.isEmpty()) return "未配置域名"
    val values = policy.patterns.take(2).joinToString("、") { it.value }
    return if (policy.patterns.size <= 2) values
    else "$values 等 ${policy.patterns.size} 个"
}

private fun targetSummary(
    policy: DomainPolicy,
    tags: List<NodeTag>,
    primaryCount: Int,
    fallbackCount: Int
): String = when (policy.mode) {
    DomainTargetMode.EXISTING -> "目标 ${policy.existingTarget}"
    DomainTargetMode.SELECTOR -> {
        val primary = if (policy.primary.expr == null) "全部节点"
        else selectorLabel(policy.primary.expr, tags)
        val fallback = if (policy.fallback.expr == null) "无回落"
        else selectorLabel(policy.fallback.expr, tags)
        buildString {
            append(primary).append("（").append(primaryCount).append("）")
            append(" → ").append(fallback).append("（").append(fallbackCount).append("）")
            if (policy.maxDelayMs > 0) append(" · ≤").append(policy.maxDelayMs).append("ms")
            if (policy.scheduleIntervalSec > 0) append(" · 间隔 ").append(policy.scheduleIntervalSec).append("s")
        }
    }
}

private fun selectorLabel(expr: TagExpr?, tags: List<NodeTag>): String =
    com.mihomo.gateway.data.tags.TagExprParser.toText(expr, tags).ifBlank { "全部节点" }


@Composable
private fun DomainPolicyListCard(
    policy: DomainPolicy,
    tags: List<NodeTag>,
    primaryCount: Int,
    fallbackCount: Int,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .alpha(if (policy.enabled) 1f else 0.55f)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(
                        if (policy.enabled) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outline
                    )
            )
            Spacer(Modifier.width(7.dp))
            Text(
                policy.displayName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!policy.enabled) {
                Spacer(Modifier.width(6.dp))
                Text(
                    "已停用",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            Spacer(Modifier.weight(1f))
            Switch(checked = policy.enabled, onCheckedChange = onToggle)
            Spacer(Modifier.width(4.dp))
            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.outline)
        }
        Spacer(Modifier.height(2.dp))
        Text(
            domainSummary(policy),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            targetSummary(policy, tags, primaryCount, fallbackCount),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (policy.mode == DomainTargetMode.SELECTOR && primaryCount + fallbackCount == 0) {
            Text(
                "没有匹配节点，策略不会生效",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PolicySmallAction("上移", onClick = onMoveUp)
            PolicySmallAction("下移", onClick = onMoveDown)
            Spacer(Modifier.weight(1f))
            PolicySmallAction("删除", onClick = onDelete, error = true)
        }
    }
}


@Composable
private fun DomainPolicyEditor(
    initial: DomainPolicy,
    isNew: Boolean,
    targets: List<String>,
    tags: List<NodeTag>,
    matchNodes: (TagExpr?) -> List<com.mihomo.gateway.data.catalog.NodeInfo>,
    busy: Boolean,
    onSave: (DomainPolicy) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initial.name) }
    var mode by remember { mutableStateOf(initial.mode) }
    var existingTarget by remember { mutableStateOf(initial.existingTarget) }
    var primary by remember { mutableStateOf(initial.primary.expr) }
    var fallback by remember { mutableStateOf(initial.fallback.expr) }
    var maxDelay by remember { mutableStateOf(initial.maxDelayMs.toString()) }
    var schedule by remember { mutableStateOf(initial.scheduleIntervalSec.toString()) }
    var patterns by remember { mutableStateOf(initial.patterns.toMutableList()) }
    var showTargets by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.94f)
                .imePadding()
                .padding(horizontal = 10.dp, vertical = 20.dp),
            shape = RoundedCornerShape(28.dp),
            tonalElevation = 6.dp
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (isNew) "添加域名策略" else "编辑域名策略",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }

                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SectionLabel("名称")
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        placeholder = { Text("可选，例如 流媒体", style = MaterialTheme.typography.bodyMedium) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    )

                    SectionLabel("域名")
                    patterns.forEachIndexed { index, pattern ->
                        DomainPatternEditor(
                            pattern = pattern,
                            onChange = { updated ->
                                patterns = patterns.toMutableList().also { it[index] = updated }
                            },
                            onDelete = {
                                patterns = patterns.toMutableList().also { it.removeAt(index) }
                            }
                        )
                    }
                    TextButton(onClick = {
                        patterns = patterns.toMutableList().also {
                            it.add(DomainPattern(DomainMatchKind.SUFFIX, ""))
                        }
                    }) { Text("＋ 添加域名") }

                    SectionLabel("目标")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = mode == DomainTargetMode.EXISTING,
                            onClick = { mode = DomainTargetMode.EXISTING },
                            label = { Text("现有策略组/节点") }
                        )
                        FilterChip(
                            selected = mode == DomainTargetMode.SELECTOR,
                            onClick = { mode = DomainTargetMode.SELECTOR },
                            label = { Text("标签条件") }
                        )
                    }

                    if (mode == DomainTargetMode.EXISTING) {
                        OutlinedButton(
                            onClick = { showTargets = true },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("目标：$existingTarget") }
                    } else {
                        SelectorEditor(
                            primary = primary,
                            fallback = fallback,
                            tags = tags,
                            matchCount = { matchNodes(it).size },
                            matchNodes = { matchNodes(it) },
                            onPrimaryChange = { primary = it },
                            onFallbackChange = { fallback = it }
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = maxDelay,
                                onValueChange = { maxDelay = it.filter(Char::isDigit).take(5) },
                                label = { Text("延迟阈值 ms") },
                                supportingText = { Text("0 = 只按存活") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = schedule,
                                onValueChange = { schedule = it.filter(Char::isDigit).take(4) },
                                label = { Text("调度间隔 s") },
                                supportingText = { Text("0 = 默认") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    error?.let {
                        Text(
                            it,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }

                HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    TextButton(enabled = !busy, onClick = {
                        val cleaned = patterns
                            .map { DomainPattern(it.kind, it.value.trim().trimStart('.')) }
                            .filter { it.value.isNotBlank() }
                        if (cleaned.isEmpty()) {
                            error = "至少填写一个域名"
                            return@TextButton
                        }
                        val invalid = cleaned.firstOrNull {
                            it.value.any(Char::isWhitespace) ||
                                it.value.contains(',') ||
                                it.value.contains('*') ||
                                it.value.contains('/')
                        }
                        if (invalid != null) {
                            error = "域名格式不正确：${invalid.value}"
                            return@TextButton
                        }
                        if (mode == DomainTargetMode.EXISTING && existingTarget.isBlank()) {
                            error = "请选择目标"
                            return@TextButton
                        }
                        onSave(
                            initial.copy(
                                name = name.trim(),
                                mode = mode,
                                existingTarget = existingTarget,
                                primary = initial.primary.copy(expr = primary),
                                fallback = initial.fallback.copy(expr = fallback),
                                maxDelayMs = maxDelay.toIntOrNull()?.coerceIn(0, 10000) ?: 0,
                                scheduleIntervalSec = schedule.toIntOrNull()?.coerceIn(0, 3600) ?: 0,
                                patterns = cleaned
                            )
                        )
                    }) {
                        Text(
                            if (busy) "保存中…" else "保存",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }

    if (showTargets) {
        TargetPickerDialog(
            targets = targets,
            current = existingTarget,
            onPick = {
                existingTarget = it
                showTargets = false
            },
            onDismiss = { showTargets = false }
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun DomainPatternEditor(
    pattern: DomainPattern,
    onChange: (DomainPattern) -> Unit,
    onDelete: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PatternKindChip(pattern.kind) { onChange(pattern.copy(kind = it)) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDelete) { Text("删除") }
        }
        OutlinedTextField(
            value = pattern.value,
            onValueChange = { onChange(pattern.copy(value = it)) },
            placeholder = { Text("例如 example.com", style = MaterialTheme.typography.bodyLarge) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun PatternKindChip(kind: DomainMatchKind, onChange: (DomainMatchKind) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        OutlinedButton(onClick = { open = true }) {
            Text(kind.label, style = MaterialTheme.typography.labelSmall)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DomainMatchKind.entries.forEach { item ->
                DropdownMenuItem(
                    text = { Text(item.label) },
                    onClick = {
                        onChange(item)
                        open = false
                    }
                )
            }
        }
    }
}

