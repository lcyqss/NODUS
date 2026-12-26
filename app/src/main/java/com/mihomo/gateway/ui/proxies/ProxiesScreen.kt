package com.mihomo.gateway.ui.proxies

import androidx.compose.foundation.background
import com.mihomo.gateway.di.AppContainer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.BackHandler
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mihomo.gateway.model.ProxyNode
import com.mihomo.gateway.ui.components.BottomMessage
import com.mihomo.gateway.ui.components.EmptyState
import com.mihomo.gateway.ui.components.PullRefreshBox
import com.mihomo.gateway.ui.components.RootResetEffect
import com.mihomo.gateway.ui.components.SegmentedControl
import com.mihomo.gateway.ui.components.dismissMessageOnAnyTouch
import com.mihomo.gateway.ui.icons.GwIcon
import com.mihomo.gateway.ui.subscription.SubscriptionManagementPage
import com.mihomo.gateway.ui.subscription.SubscriptionViewModel
import kotlinx.coroutines.delay

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ProxiesScreen(vm: ProxiesViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    val delays by vm.delays.collectAsState()
    val testing by vm.testing.collectAsState()
    val failed by vm.failed.collectAsState()
    val favorites by vm.favorites.collectAsState()

    val subVm: SubscriptionViewModel = viewModel()
    val subRefreshTick by subVm.refreshTick.collectAsState()
    var section by rememberSaveable { mutableIntStateOf(0) }

    val currentGroup = state.groups.firstOrNull { it.name == state.selectedGroup }
    var query by rememberSaveable { mutableStateOf("") }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var sortMode by rememberSaveable { mutableStateOf(SortMode.Default) }
    var hideUnavailable by rememberSaveable { mutableStateOf(false) }
    var favoritesFirst by rememberSaveable { mutableStateOf(true) }
    var jumpNode by rememberSaveable { mutableStateOf<String?>(null) }
    var scrollTopTick by rememberSaveable { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    val pendingNode by AppContainer.navigator.proxyNode.collectAsState()

    // 再次点击当前底部 Tab：回到代理子页并关闭搜索/菜单/定位横幅，重置滚动
    RootResetEffect {
        section = 0
        menuOpen = false
        jumpNode = null
        query = ""
        searchOpen = false
        scrollTopTick += 1
    }

    LaunchedEffect(scrollTopTick) {
        if (scrollTopTick > 0) listState.scrollToItem(0)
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
        section = 0
        menuOpen = false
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

    BackHandler(enabled = section != 0 || searchOpen || jumpNode != null) {
        when {
            section != 0 -> section = 0
            searchOpen -> {
                searchOpen = false
                query = ""
            }
            else -> {
                jumpNode = null
                query = ""
            }
        }
    }

    val members = remember(
        currentGroup, query, sortMode, delays, failed, hideUnavailable, favorites, favoritesFirst
    ) {
        filterProxyMembers(
            members = currentGroup?.members.orEmpty(),
            query = query,
            sortMode = sortMode,
            delays = delays,
            failed = failed,
            hideUnavailable = hideUnavailable,
            favorites = favorites,
            favoritesFirst = favoritesFirst
        )
    }

    // 排序 / 筛选 / 切换分组后回到列表顶部；收藏不重置滚动位置，避免点收藏时列表跳回顶部
    LaunchedEffect(sortMode, hideUnavailable, query, state.selectedGroup, favoritesFirst) {
        listState.scrollToItem(0)
    }

    Box(Modifier.fillMaxSize().dismissMessageOnAnyTouch { vm.clearMessage() }) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        SegmentedControl(
            options = listOf("代理", "订阅"),
            selectedIndex = section,
            onSelect = { target ->
                section = target
                if (target != 0) {
                    searchOpen = false
                    menuOpen = false
                    jumpNode = null
                    query = ""
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))

        if (section == 0) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
        PullRefreshBox(onRefresh = { vm.refreshNow() }) {
        Column(modifier = Modifier.fillMaxSize()) {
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
                CenteredMessage("没有可用的代理组，请先在「订阅」中添加订阅") {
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
        } else {
            SubscriptionManagementPage(
                vm = subVm,
                onBack = null,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(0.dp)
            )
        }
    }
    if (section == 0) {
        BottomMessage(
            message = state.message,
            onDismiss = vm::clearMessage,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp)
        )
    }
    }
}
