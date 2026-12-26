package com.mihomo.gateway.ui.proxies

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mihomo.gateway.model.ProxyNames
import com.mihomo.gateway.model.ProxyNode
import com.mihomo.gateway.ui.components.AppCard
import com.mihomo.gateway.ui.components.EmptyState
import com.mihomo.gateway.ui.components.Tag
import com.mihomo.gateway.ui.icons.GwIcon
import com.mihomo.gateway.ui.theme.favoriteColor
import com.mihomo.gateway.ui.theme.successColor
import com.mihomo.gateway.ui.theme.warningColor

@Composable
internal fun CheckMark(visible: Boolean) {
    Text(
        if (visible) "✓" else "",
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.bodyMedium
    )
}

@Composable
internal fun CenteredMessage(text: String, action: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            EmptyState(text)
            action()
        }
    }
}

@Composable
internal fun GroupChip(
    name: String,
    typeLabel: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .clip(shape)
            .background(
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surface
            )
            .then(
                if (!selected) {
                    Modifier.border(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        shape
                    )
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 8.dp)
    ) {
        Text(
            if (name.equals(typeLabel, ignoreCase = true)) name else "$name · $typeLabel",
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) MaterialTheme.colorScheme.onPrimary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
internal fun SearchField(
    query: String,
    focusRequester: FocusRequester,
    onQueryChange: (String) -> Unit,
    onCancel: () -> Unit
) {
    com.mihomo.gateway.ui.components.SearchBar(
        value = query,
        onValueChange = onQueryChange,
        placeholder = "搜索节点名称",
        focusRequester = focusRequester,
        onCancel = onCancel
    )
}

@Composable
internal fun NodeRow(
    node: ProxyNode,
    selected: Boolean,
    delay: Int?,
    testing: Boolean,
    failed: Boolean,
    canSelect: Boolean,
    favorite: Boolean,
    onFavorite: () -> Unit,
    onTest: () -> Unit,
    onClick: () -> Unit
) {
    AppCard(
        modifier = Modifier.clickable(enabled = canSelect, onClick = onClick),
        contentPadding = PaddingValues(start = 5.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
        containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surface,
        borderColor = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    ) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(30.dp)
                .background(
                    if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    RoundedCornerShape(2.dp)
                )
        )
        Spacer(Modifier.width(4.dp))
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(
                    onClickLabel = if (favorite) "取消收藏" else "收藏节点",
                    onClick = onFavorite
                ),
            contentAlignment = Alignment.Center
        ) {
            GwIcon(
                if (favorite) GwIcon.StarFilled else GwIcon.Star,
                Modifier.size(18.dp),
                tint = if (favorite) favoriteColor() else MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                contentDescription = if (favorite) "已收藏" else "未收藏"
            )
        }
        Spacer(Modifier.width(2.dp))
        Column(Modifier.weight(1f)) {
            Text(
                node.displayName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Tag(node.type)
                if (node.sourceSubscription.isNotBlank()) {
                    Text(
                        node.sourceSubscription,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (node.isGroup) {
                    Tag("组", MaterialTheme.colorScheme.secondary)
                    node.now?.takeUnless { ProxyNames.isInfoNode(it) }?.let { current ->
                        Text(
                            "→ $current",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        if (node.isGroup) {
            Text(
                "子组",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            DelayMeter(
                delay = delay ?: node.delay,
                testing = testing,
                failed = failed,
                onTest = onTest
            )
        }
    }
    }
}

@Composable
internal fun DelayMeter(delay: Int?, testing: Boolean, failed: Boolean, onTest: () -> Unit) {
    val good = successColor()
    val warn = warningColor()
    val bad = MaterialTheme.colorScheme.error
    val color = when {
        testing -> MaterialTheme.colorScheme.outline
        failed -> bad
        delay == null || delay <= 0 -> MaterialTheme.colorScheme.outline
        delay < 200 -> good
        delay < 500 -> warn
        else -> bad
    }
    val text = when {
        testing -> "…"
        failed -> "失败"
        delay != null && delay > 0 -> "${delay}ms"
        else -> "—"
    }
    val fraction = if (!testing && !failed && delay != null && delay > 0) {
        (delay / 800f).coerceIn(0.12f, 1f)
    } else {
        0f
    }
    Column(
        modifier = Modifier
            .width(64.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(enabled = !testing, onClickLabel = "测试节点延迟", onClick = onTest)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.End
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
            color = color,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(color.copy(alpha = 0.12f))
                .padding(horizontal = 7.dp, vertical = 3.dp)
        )
        Spacer(Modifier.height(5.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(color.copy(alpha = 0.18f), RoundedCornerShape(2.dp))
        ) {
            if (fraction > 0f) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .background(color, RoundedCornerShape(2.dp))
                )
            }
        }
    }
}

@Composable
internal fun ToolIcon(
    icon: GwIcon,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                else Color.Transparent
            )
            .clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        GwIcon(
            icon,
            Modifier.size(20.dp),
            tint = if (active) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            contentDescription = label
        )
    }
}
