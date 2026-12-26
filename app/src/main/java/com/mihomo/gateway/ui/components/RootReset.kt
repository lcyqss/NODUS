package com.mihomo.gateway.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.mihomo.gateway.di.AppContainer

/**
 * 统一响应「再次点击当前底部 Tab / 跳转到 Tab 根页」事件：
 * 每个 Tab 根页只需提供重置本地临时状态的回调，不再各自保存 handledPopTick。
 */
@Composable
fun RootResetEffect(onReset: suspend () -> Unit) {
    val tick by AppContainer.navigator.popToRootTick.collectAsState()
    var handledTick by rememberSaveable { mutableIntStateOf(tick) }
    val currentOnReset by rememberUpdatedState(onReset)
    LaunchedEffect(tick) {
        if (tick != handledTick) {
            handledTick = tick
            currentOnReset()
        }
    }
}
