package com.mihomo.gateway.ui.domain

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mihomo.gateway.model.DomainMatchKind
import com.mihomo.gateway.model.DomainPattern
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.DomainTargetMode
import com.mihomo.gateway.model.NodeTag
import com.mihomo.gateway.model.TagExpr
import com.mihomo.gateway.ui.policy.ConditionSection

@Composable
fun DomainPolicyScreen(vm: DomainPolicyViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    var editing by remember { mutableStateOf<DomainPolicy?>(null) }
    var confirmDelete by remember { mutableStateOf<DomainPolicy?>(null) }

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("域名策略", style = MaterialTheme.typography.titleMedium)
                Text(
                    "只对普通设备生效；设备策略设备不受影响。运行模式为“规则”时生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = { editing = vm.newPolicy() }) { Text("添加") }
        }

        state.message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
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
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                policy.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${policy.patterns.size} 个域名 · ${targetSummary(policy)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = policy.enabled,
                            onCheckedChange = { vm.setEnabled(policy, it) }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { vm.move(policy, true) }) { Text("上移") }
                        TextButton(onClick = { vm.move(policy, false) }) { Text("下移") }
                        TextButton(onClick = { editing = policy }) { Text("编辑") }
                        TextButton(onClick = { confirmDelete = policy }) { Text("删除") }
                    }
                }
            }
        }
    }

    editing?.let { policy ->
        DomainPolicyEditor(
            initial = policy,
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

private fun targetSummary(policy: DomainPolicy): String = when (policy.mode) {
    DomainTargetMode.EXISTING -> "目标 ${policy.existingTarget}"
    DomainTargetMode.SELECTOR -> {
        val p = if (policy.primary.expr == null) "全部节点" else "条件选择"
        val f = if (policy.fallback.expr == null) "无回落" else "条件回落"
        "$p / $f"
    }
}

@Composable
private fun DomainPolicyEditor(
    initial: DomainPolicy,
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
    var patterns by remember { mutableStateOf(initial.patterns.toMutableList()) }
    var showTargets by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.name.isBlank()) "添加域名策略" else "编辑域名策略") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("域名", style = MaterialTheme.typography.labelLarge)
                patterns.forEachIndexed { index, pattern ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PatternKindChip(pattern.kind) { kind ->
                            patterns = patterns.toMutableList().also {
                                it[index] = it[index].copy(kind = kind)
                            }
                        }
                        OutlinedTextField(
                            value = pattern.value,
                            onValueChange = { value ->
                                patterns = patterns.toMutableList().also {
                                    it[index] = it[index].copy(value = value)
                                }
                            },
                            placeholder = { Text("example.com") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            patterns = patterns.toMutableList().also { it.removeAt(index) }
                        }) { Text("删") }
                    }
                }
                TextButton(onClick = {
                    patterns = patterns.toMutableList().also {
                        it.add(DomainPattern(DomainMatchKind.SUFFIX, ""))
                    }
                }) { Text("＋ 添加域名") }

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
                    ConditionSection(
                        title = "优先条件",
                        initial = primary,
                        tags = tags,
                        matchCount = { matchNodes(it).size },
                        matchNodes = { matchNodes(it) },
                        templates = emptyList(),
                        onSaveTemplate = { _, _ -> },
                        onDeleteTemplate = { },
                        onExprChange = { primary = it },
                        onInvalidChange = { }
                    )
                    ConditionSection(
                        title = "回落条件",
                        initial = fallback,
                        tags = tags,
                        matchCount = { if (fallback == null) 0 else matchNodes(it).size },
                        matchNodes = { if (fallback == null) emptyList() else matchNodes(it) },
                        templates = emptyList(),
                        onSaveTemplate = { _, _ -> },
                        onDeleteTemplate = { },
                        onExprChange = { fallback = it },
                        onInvalidChange = { }
                    )
                }

                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                val cleaned = patterns
                    .map { DomainPattern(it.kind, it.value.trim().trimStart('.')) }
                    .filter { it.value.isNotBlank() }
                if (cleaned.isEmpty()) {
                    error = "至少填写一个域名"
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
                        patterns = cleaned
                    )
                )
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )

    if (showTargets) {
        TargetPicker(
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
private fun PatternKindChip(kind: DomainMatchKind, onChange: (DomainMatchKind) -> Unit) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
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

@Composable
private fun TargetPicker(
    targets: List<String>,
    current: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(targets, query) {
        if (query.isBlank()) targets else targets.filter { it.contains(query, true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择目标") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索策略或节点") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Column(
                    Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())
                ) {
                    filtered.forEach { item ->
                        TextButton(
                            onClick = { onPick(item) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                item + if (item == current) "（当前）" else "",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}
