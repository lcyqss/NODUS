package com.mihomo.gateway.ui.nav

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mihomo.gateway.di.AppContainer
import com.mihomo.gateway.ui.connections.ConnectionsScreen
import com.mihomo.gateway.ui.icons.GwIcon
import com.mihomo.gateway.ui.rules.RulesScreen
import com.mihomo.gateway.ui.overview.OverviewScreen
import com.mihomo.gateway.ui.proxies.ProxiesScreen
import com.mihomo.gateway.ui.settings.SettingsScreen

private data class NavItem(val label: String, val icon: GwIcon)

private val items = listOf(
    NavItem("首页", GwIcon.Overview),
    NavItem("节点", GwIcon.Proxy),
    NavItem("分流", GwIcon.Logs),
    NavItem("连接", GwIcon.Connections),
    NavItem("设置", GwIcon.Settings)
)

@Composable
fun AppNav() {
    val tab by AppContainer.navigator.tab.collectAsState()

    val tabStates = rememberSaveableStateHolder()

    // 次级 Tab 按返回先回首页；页面内部的 BackHandler（如设置二级页、订阅管理）在组合顺序上更靠后，优先处理
    BackHandler(enabled = tab != 0) { AppContainer.navigator.selectTab(0) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Column {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                )
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp
                ) {
                    items.forEachIndexed { index, item ->
                        val selected = tab == index
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                if (index == tab) AppContainer.navigator.requestPopToRoot()
                                else AppContainer.navigator.selectTab(index)
                            },
                            icon = { GwIcon(item.icon, modifier = Modifier.padding(2.dp)) },
                            label = {
                                Text(
                                    item.label,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        // 200ms 淡入；不用 Crossfade，避免新旧页面同时存在导致连接页轮询被旧实例关掉
        val fade = remember { Animatable(1f) }
        LaunchedEffect(tab) {
            fade.snapTo(0f)
            fade.animateTo(1f, animationSpec = tween(durationMillis = 200))
        }
        Box(Modifier.padding(padding).alpha(fade.value)) {
            // 切 Tab 时保存/恢复各页的 rememberSaveable 状态与滚动位置
            tabStates.SaveableStateProvider(tab) {
                when (tab) {
                    0 -> OverviewScreen(
                        onOpenNodes = { AppContainer.navigator.selectTabRoot(1) },
                        onOpenRules = { AppContainer.navigator.selectTabRoot(2) },
                        onOpenSettings = { AppContainer.navigator.selectTabRoot(4) }
                    )
                    1 -> ProxiesScreen()
                    2 -> RulesScreen()
                    3 -> ConnectionsScreen()
                    else -> SettingsScreen()
                }
            }
        }
    }
}
