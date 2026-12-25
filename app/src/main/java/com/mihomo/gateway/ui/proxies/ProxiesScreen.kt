package com.mihomo.gateway.ui.proxies

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import com.mihomo.gateway.di.AppContainer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.activity.compose.BackHandler
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mihomo.gateway.model.ProxyNames
import com.mihomo.gateway.model.ProxyNode
import com.mihomo.gateway.ui.components.EmptyState
import com.mihomo.gateway.ui.components.Tag
import com.mihomo.gateway.ui.components.PullRefreshBox
import com.mihomo.gateway.ui.icons.GwIcon
import com.mihomo.gateway.ui.theme.favoriteColor
import com.mihomo.gateway.ui.theme.successColor
import com.mihomo.gateway.ui.theme.warningColor
import com.mihomo.gateway.ui.subscription.SubscriptionManagementPage
import com.mihomo.gateway.ui.subscription.SubscriptionViewModel
import kotlinx.coroutines.delay

private enum class SortMode(val label: String) {
    Default("默认顺序"),
    Delay("延迟从低到高"),
    Name("名称 A–Z")
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ProxiesScreen(vm: ProxiesViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    val delays by vm.delays.collectAsState()
    val testing by vm.testing.collectAsState()
    val failed by vm.failed.collectAsState()
    val favorites by vm.favorites.collectAsState()

    val subVm: SubscriptionViewModel = viewModel()
    val subs by subVm.subscriptions.collectAsState()
    val subSettings by subVm.settings.collectAsState()
    val subBusy by subVm.busy.collectAsState()
    val subMessage by subVm.message.collectAsState()
    val subRefreshTick by subVm.refreshTick.collectAsState()
    var showSubPage by rememberSaveable { mutableStateOf(false) }

    val currentGroup = state.groups.firstOrNull { it.name == state.selectedGroup }
    var query by rememberSaveable { mutableStateOf("") }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var sortMode by rememberSaveable { mutableStateOf(SortMode.Default) }
    var hideUnavailable by rememberSaveable { mutableStateOf(false) }
    var favoritesFirst by rememberSaveable { mutableStateOf(true) }
    var jumpNode by rememberSaveable { mutableStateOf<String?>(null) }
    val pendingNode by AppContainer.navigator.proxyNode.collectAsState()

    // 再次点击当前底部 Tab：退出订阅管理等二级页并关闭搜索/菜单，回到代理页根页
    val popTick by AppContainer.navigator.popToRootTick.collectAsState()
    var handledPopTick by rememberSaveable { mutableIntStateOf(popTick) }
    LaunchedEffect(popTick) {
        if (popTick != handledPopTick) {
            handledPopTick = popTick
            showSubPage = false
            menuOpen = false
            if (searchOpen) {
                searchOpen = false
                query = ""
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { AppContainer.navigator.consumeProxyNode() }
    }

    // 设备策略点「命中节点」后跳到这里：选中包含该节点的组并过滤
    LaunchedEffect(pendingNode, state.groups) {
        val target = pendingNode ?: return@LaunchedEffect
        if (state.groups.isEmpty()) {
            if (!state.loading) AppContainer.navigator.consumeProxyNode()
            return@LaunchedEffect
        }
        val candidates = state.groups.filter { g ->
            g.name != "GLOBAL" && !com.mihomo.gateway.data.policy.ProxyCatalog.isInternalGroup(g.name) &&
                g.members.any { it.name == target }
        }
        val group = candidates.firstOrNull { it.type.equals("Selector", true) }
            ?: candidates.firstOrNull()
        if (group != null) vm.selectGroup(group.name)
        query = target
        searchOpen = false
        jumpNode = target
        AppContainer.navigator.consumeProxyNode()
    }

    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()

    LaunchedEffect(searchOpen) {
        if (searchOpen) focusRequester.requestFocus() else keyboard?.hide()
    }

    // 订阅切换/更新成功后：关闭弹层并重新拉取节点（分组可能整体变化）
    // URLTest 组重载后要等首次测速才有 now：稍后补刷一次，仍为空就主动测速
    LaunchedEffect(subRefreshTick) {
        if (subRefreshTick > 0) {
            vm.load()
            delay(1600)
            vm.load()
            val snapshot = vm.state.value
            val group = snapshot.groups.firstOrNull { it.name == snapshot.selectedGroup }
            if (group != null && group.type == "URLTest" && group.now == null) {
                vm.testGroup(group)
            }
        }
    }

    // 操作提示几秒后消失
    LaunchedEffect(subMessage) {
        if (subMessage != null) {
            delay(4000)
            subVm.clearMessage()
        }
    }
    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(4000)
            vm.clearMessage()
        }
    }

    BackHandler(enabled = showSubPage || searchOpen) {
        when {
            showSubPage -> showSubPage = false
            searchOpen -> {
                searchOpen = false
                query = ""
            }
        }
    }

    if (showSubPage) {
        SubscriptionManagementPage(vm = subVm, onBack = { showSubPage = false })
        return
    }

    val members = remember(
        currentGroup, query, sortMode, delays, failed, hideUnavailable, favorites, favoritesFirst
    ) {
        val filtered = currentGroup?.members.orEmpty()
            .filter { it.name.contains(query, true) }
            .filter { !hideUnavailable || (!failed.contains(it.name) && (delays[it.name] ?: it.delay) != null) }
        val ordered = when (sortMode) {
            SortMode.Default -> filtered
            SortMode.Delay -> filtered.sortedWith(
                compareBy(
                    { delays[it.name] ?: it.delay ?: Int.MAX_VALUE },
                    { it.name }
                )
            )
            SortMode.Name -> filtered.sortedBy { it.name.lowercase() }
        }
        if (favoritesFirst) {
            ordered.sortedByDescending { isFavoriteProxy(it, favorites) }
        } else {
            ordered
        }
    }

    // 排序 / 筛选 / 切换分组 / 收藏变化后回到列表顶部，避免 LazyColumn 以旧的首个可见项为锚点
    LaunchedEffect(sortMode, hideUnavailable, query, state.selectedGroup, favoritesFirst, favorites) {
        listState.scrollToItem(0)
    }

    val activeSub = subs.firstOrNull { it.id == subSettings.templateId }

    PullRefreshBox(onRefresh = { vm.load() }) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        SubscriptionRow(
            subsCount = subs.size,
            activeName = activeSub?.name,
            busy = subBusy,
            onClick = { showSubPage = true }
        )
        state.message?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }

        Spacer(Modifier.height(10.dp))

        when {
            state.loading -> {
                Box(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            state.error != null -> {
                CenteredMessage("加载失败：${state.error}") {
                    OutlinedButton(onClick = { vm.load() }) { Text("重试") }
                }
            }

            state.groups.isEmpty() -> {
                CenteredMessage("没有可用的代理组，先从订阅入口添加订阅") {
                    OutlinedButton(onClick = { vm.load() }) { Text("重新加载") }
                }
            }

            else -> {
                Text(
                    "模板策略组（普通设备）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(5.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.groups, key = { it.name }) { group ->
                        GroupChip(
                            name = group.name,
                            typeLabel = proxyGroupTypeLabel(group.type),
                            selected = group.name == state.selectedGroup,
                            onClick = { vm.selectGroup(group.name) }
                        )
                    }
                }

                jumpNode?.let { node ->
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "已定位：$node",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "清除",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    jumpNode = null
                                    query = ""
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                if (currentGroup != null) {
                    Spacer(Modifier.height(8.dp))

                    val shownCount = if (query.isNotBlank() || hideUnavailable) {
                        members.count { !it.isGroup }
                    } else {
                        currentGroup.members.count { !it.isGroup }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${currentGroup.name} · $shownCount 个节点",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "当前 " + (currentGroup.nowDisplay
                                    ?: "未选择"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        ToolIcon(
                            GwIcon.Search,
                            active = searchOpen,
                            label = if (searchOpen) "关闭搜索" else "搜索节点"
                        ) {
                            searchOpen = !searchOpen
                            if (searchOpen) jumpNode = null
                            if (!searchOpen) query = ""
                        }
                        Box {
                            if (testing.isNotEmpty()) {
                                Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            } else {
                                ToolIcon(GwIcon.Speed, label = "测速") { vm.testGroup(currentGroup) }
                            }
                        }
                        Box {
                            ToolIcon(GwIcon.Sort, label = "排序与筛选") { menuOpen = true }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                SortMode.entries.forEach { mode ->
                                    DropdownMenuItem(
                                        text = { Text(mode.label) },
                                        onClick = {
                                            sortMode = mode
                                            menuOpen = false
                                        },
                                        trailingIcon = { CheckMark(visible = sortMode == mode) }
                                    )
                                }
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("收藏置顶") },
                                    onClick = {
                                        favoritesFirst = !favoritesFirst
                                        menuOpen = false
                                    },
                                    trailingIcon = { CheckMark(visible = favoritesFirst) }
                                )
                                DropdownMenuItem(
                                    text = { Text("隐藏不可用") },
                                    onClick = {
                                        hideUnavailable = !hideUnavailable
                                        menuOpen = false
                                    },
                                    trailingIcon = { CheckMark(visible = hideUnavailable) }
                                )
                            }
                        }
                    }

                    if (failed.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "${failed.size} 个节点测速失败，可能是节点不可达或网络受限",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (searchOpen) {
                        Spacer(Modifier.height(8.dp))
                        SearchField(
                            query = query,
                            focusRequester = focusRequester,
                            onQueryChange = {
                                query = it
                                jumpNode = null
                            },
                            onCancel = {
                                query = ""
                                searchOpen = false
                            }
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    if (members.isEmpty()) {
                        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                            EmptyState("没有匹配的节点")
                            OutlinedButton(onClick = {
                                query = ""
                                hideUnavailable = false
                            }) { Text("清除筛选") }
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = 12.dp)
                        ) {
                            items(members, key = { it.name }) { node ->
                                NodeRow(
                                    node = node,
                                    selected = node.name == currentGroup.now,
                                    delay = delays[node.name],
                                    testing = testing.contains(node.name),
                                    failed = failed.contains(node.name),
                                    canSelect = currentGroup.type == "Selector",
                                    favorite = isFavoriteProxy(node, favorites),
                                    onFavorite = { vm.toggleFavorite(node.name, proxyFavoriteKey(node)) },
                                    onTest = { vm.testNode(node) },
                                    onClick = {
                                        if (currentGroup.type == "Selector") {
                                            vm.selectNode(currentGroup.name, node.name)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun SubscriptionRow(
    subsCount: Int,
    activeName: String?,
    busy: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "订阅",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(10.dp))
        Text(
            activeName ?: if (subsCount == 0) "添加订阅" else "未启用",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            if (subsCount == 0) "添加" else "管理",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1
        )
        Text(
            "›",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(start = 4.dp)
        )
    }
}

@Composable
private fun CheckMark(visible: Boolean) {
    Text(
        if (visible) "✓" else "",
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.bodyMedium
    )
}

@Composable
private fun CenteredMessage(text: String, action: @Composable () -> Unit) {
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
private fun GroupChip(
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

/** 收藏以节点池稳定身份（订阅 id + 原节点名）为键；旧版本以别名为键的记录也兼容识别。 */
internal fun proxyFavoriteKey(node: ProxyNode): String = node.poolKey.ifBlank { node.name }

internal fun isFavoriteProxy(node: ProxyNode, favorites: Set<String>): Boolean =
    favorites.contains(proxyFavoriteKey(node)) || favorites.contains(node.name)

private fun proxyGroupTypeLabel(type: String): String = when (type.lowercase()) {
    "selector", "select" -> "手动"
    "urltest", "url-test" -> "自动测速"
    "fallback" -> "故障转移"
    "loadbalance", "load-balance" -> "负载均衡"
    "relay" -> "链式"
    else -> type
}

@Composable
private fun SearchField(
    query: String,
    focusRequester: FocusRequester,
    onQueryChange: (String) -> Unit,
    onCancel: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GwIcon(
            GwIcon.Search,
            Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.onSurface
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.weight(1f).focusRequester(focusRequester),
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            "搜索节点名称",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                    innerTextField()
                }
            }
        )
        if (query.isNotEmpty()) {
            Box(
                Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable(onClickLabel = "清空搜索") { onQueryChange("") },
                contentAlignment = Alignment.Center
            ) {
                GwIcon(
                    GwIcon.Close,
                    Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.width(2.dp))
        Text(
            "取消",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clickable(onClick = onCancel)
                .padding(horizontal = 4.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun NodeRow(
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
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
            .border(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                shape
            )
            .clickable(enabled = canSelect, onClick = onClick)
            .padding(start = 5.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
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

@Composable
private fun DelayMeter(delay: Int?, testing: Boolean, failed: Boolean, onTest: () -> Unit) {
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
private fun ToolIcon(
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