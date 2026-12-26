package com.mihomo.gateway.ui.theme

import androidx.compose.ui.unit.dp

/** 跨页面统一的间距阶梯。 */
object AppSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

/** 跨页面统一的圆角阶梯。 */
object AppRadius {
    val small = 8.dp
    val medium = 12.dp
    val control = 14.dp
    val card = 16.dp
    val large = 20.dp
    val hero = 24.dp
}

/** 卡片/分组描边透明度，避免各页面手写不同 alpha。 */
const val AppCardBorderAlpha = 0.55f
