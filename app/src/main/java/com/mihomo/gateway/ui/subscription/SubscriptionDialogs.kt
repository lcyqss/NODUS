package com.mihomo.gateway.ui.subscription

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.mihomo.gateway.model.SubscriptionProfile

@Composable
internal fun DiscardEditsDialog(
    onConfirmDiscard: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("放弃未保存修改？") },
        text = { Text("名称或订阅链接已修改但尚未保存，返回后修改将丢失。") },
        confirmButton = {
            TextButton(onClick = onConfirmDiscard) {
                Text("放弃修改", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("继续编辑") }
        }
    )
}

@Composable
internal fun PendingUrlSaveDialog(
    profileName: String,
    referencedBranches: Int,
    alsoUpdate: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("修改订阅链接？") },
        text = {
            Text(
                "将把「$profileName」的链接替换为新地址" +
                    (if (alsoUpdate) "并立即下载更新。" else "，原缓存将失效。") +
                    "\n\n" +
                    "当前有 $referencedBranches 个策略引用该订阅；更新后旧枝干快照不会自动刷新。"
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(if (alsoUpdate) "保存并更新" else "保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun ConfirmDeleteSubscriptionDialog(
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    com.mihomo.gateway.ui.components.ConfirmDialog(
        title = "删除订阅？",
        message = message,
        confirmLabel = "删除",
        destructive = true,
        onConfirm = onConfirm,
        onDismiss = onDismiss
    )
}

@Composable
internal fun CustomIntervalDialog(
    minutes: Int,
    onMinutesChange: (Int) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义自动更新间隔") },
        text = {
            Column {
                Text(
                    intervalLabel(minutes),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { onMinutesChange(adjustCustomInterval(minutes, -10)) }
                    ) { Text("-10 分钟") }
                    OutlinedButton(
                        onClick = { onMinutesChange(adjustCustomInterval(minutes, 10)) }
                    ) { Text("+10 分钟") }
                }
                Slider(
                    value = minutes.toFloat(),
                    onValueChange = { onMinutesChange(snapCustomInterval(it)) },
                    valueRange = 10f..1440f,
                    steps = 142
                )
                Text(
                    "范围 10 分钟 – 24 小时，步进 10 分钟",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun AddSubscriptionDialog(
    name: String,
    url: String,
    urlVisible: Boolean,
    onNameChange: (String) -> Unit,
    onUrlChange: (String) -> Unit,
    onToggleUrlVisible: () -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加订阅") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = onNameChange,
                    label = { Text("名称（可留空）") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = onUrlChange,
                    label = { Text("订阅链接") },
                    singleLine = true,
                    visualTransformation = if (urlVisible) VisualTransformation.None
                    else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = onToggleUrlVisible) {
                            Text(if (urlVisible) "隐藏" else "显示")
                        }
                    },
                    supportingText = { Text("默认隐藏，可能包含令牌") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("导入") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun TemplatePickerDialog(
    subscriptions: List<SubscriptionProfile>,
    selectedId: String?,
    currentTemplateId: String,
    busy: Boolean,
    onSelect: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择规则模板") },
        text = {
            Column {
                Text(
                    "模板决定规则、DNS、端口和基础策略组；切换后会重新应用配置，现有设备/域名策略枝干快照会保留。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                subscriptions.forEach { item ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(item.id) }
                            .padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedId == item.id,
                            onClick = { onSelect(item.id) }
                        )
                        Column(Modifier.weight(1f)) {
                            Text(item.name, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (item.id == currentTemplateId) "当前模板" else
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
            val canConfirm = selectedId != null && selectedId != currentTemplateId && !busy
            TextButton(enabled = canConfirm, onClick = onConfirm) { Text("设为模板") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun FailoverConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("开启模板故障切换？") },
        text = {
            Text(
                "模板更新或应用失败时，会自动切换到标记为「默认备用」的订阅，并把原模板保留为备用以便手动回滚。\n\n" +
                    "需先设置有效的默认备用订阅。"
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("开启") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
