package com.mihomo.gateway.ui.subscription

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mihomo.gateway.model.SubscriptionContribution
import com.mihomo.gateway.model.SubscriptionProfile
import com.mihomo.gateway.ui.components.AppCard
import com.mihomo.gateway.ui.icons.GwIcon

@Composable
internal fun SubscriptionCard(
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
    AppCard(
        modifier = Modifier.clickable { onEdit() },
        contentPadding = PaddingValues(0.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
    Row(
        Modifier
            .fillMaxWidth()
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
                subscriptionCardSummary(item, nodeCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (contribution != null) {
                Text(
                    contributionTagLine(contribution),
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
}
