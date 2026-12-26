package com.mihomo.gateway.di

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 跨 Tab 导航：设备策略里点命中节点 → 代理页定位。
 * 只保存一次性意图，消费后清空。
 */
class AppNavigator {

    private val _tab = MutableStateFlow(0)
    val tab: StateFlow<Int> = _tab.asStateFlow()

    private val _proxyNode = MutableStateFlow<String?>(null)
    val proxyNode: StateFlow<String?> = _proxyNode.asStateFlow()

    private val _rulesSection = MutableStateFlow<Int?>(null)
    val rulesSection: StateFlow<Int?> = _rulesSection.asStateFlow()

    private val _popToRootTick = MutableStateFlow(0)
    /** 再次点击当前底部 Tab 时递增；当前 Tab 的页面据此退出二级页/弹出层回到根页。 */
    val popToRootTick: StateFlow<Int> = _popToRootTick.asStateFlow()

    fun selectTab(index: Int) {
        _tab.value = index
    }

    /** 切到目标 Tab 的根页：同时通知该 Tab 关闭二级页面/弹层/筛选搜索等临时状态。 */
    fun selectTabRoot(index: Int) {
        _tab.value = index
        _popToRootTick.value += 1
    }

    fun requestPopToRoot() {
        _popToRootTick.value += 1
    }

    fun openProxyNode(name: String) {
        _proxyNode.value = name
        _tab.value = 1
        _popToRootTick.value += 1
    }

    fun consumeProxyNode() {
        _proxyNode.value = null
    }

    /** 跳转到分流页指定分段（0 设备策略 / 1 规则 / 2 域名策略）。 */
    fun openRulesSection(section: Int) {
        _rulesSection.value = section
        _tab.value = 2
        _popToRootTick.value += 1
    }

    fun consumeRulesSection() {
        _rulesSection.value = null
    }
}
