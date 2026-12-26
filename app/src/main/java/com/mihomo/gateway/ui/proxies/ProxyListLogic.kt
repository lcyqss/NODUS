package com.mihomo.gateway.ui.proxies

import com.mihomo.gateway.model.ProxyNode

internal enum class SortMode(val label: String) {
    Default("默认顺序"),
    Delay("延迟从低到高"),
    Name("名称 A–Z")
}

/** 收藏以节点池稳定身份（订阅 id + 原节点名）为键；旧版本以别名为键的记录也兼容识别。 */
internal fun proxyFavoriteKey(node: ProxyNode): String = node.poolKey.ifBlank { node.name }

internal fun isFavoriteProxy(node: ProxyNode, favorites: Set<String>): Boolean =
    favorites.contains(proxyFavoriteKey(node)) || favorites.contains(node.name)

internal fun proxyGroupTypeLabel(type: String): String = when (type.lowercase()) {
    "selector", "select" -> "手动"
    "urltest", "url-test" -> "自动测速"
    "fallback" -> "故障转移"
    "loadbalance", "load-balance" -> "负载均衡"
    "relay" -> "链式"
    else -> type
}

/** 节点列表的统一筛选、排序与收藏置顶逻辑，保持稳定排序。 */
internal fun filterProxyMembers(
    members: List<ProxyNode>,
    query: String,
    sortMode: SortMode,
    delays: Map<String, Int>,
    failed: Set<String>,
    hideUnavailable: Boolean,
    favorites: Set<String>,
    favoritesFirst: Boolean
): List<ProxyNode> {
    val filtered = members
        .filter { it.name.contains(query, ignoreCase = true) }
        .filter {
            !hideUnavailable || (!failed.contains(it.name) && (delays[it.name] ?: it.delay) != null)
        }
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
    return if (favoritesFirst) {
        ordered.sortedByDescending { isFavoriteProxy(it, favorites) }
    } else {
        ordered
    }
}
