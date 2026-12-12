package com.mihomo.gateway.data.policy

import com.mihomo.gateway.model.ProxyNames
import com.mihomo.gateway.model.ProxyNode

/**
 * 目标目录：统一过滤内部策略组、信息伪节点，以及可选的节点列表。
 */
object ProxyCatalog {

    val HIDDEN_TARGETS = setOf("COMPATIBLE", "PASS", "PASS-RULE", "REJECT-DROP")

    fun isHiddenTarget(name: String): Boolean = name in HIDDEN_TARGETS

    fun isInternalGroup(name: String): Boolean =
        name.startsWith("__dev_") || name.startsWith("__dom_")

    fun isInfoNode(name: String): Boolean = ProxyNames.isInfoNode(name)

    fun isSelectableTarget(name: String): Boolean =
        name.isNotBlank() && !isHiddenTarget(name) && !isInternalGroup(name) && !isInfoNode(name)

    fun groupNames(proxies: List<ProxyNode>): List<String> =
        proxies.asSequence()
            .filter { it.isGroup && !isInternalGroup(it.name) && !isInfoNode(it.name) }
            .map { it.name }
            .distinct()
            .toList()

    fun targetNames(
        proxies: List<ProxyNode>,
        includeNodes: Boolean = true,
        nodeLimit: Int = 80
    ): List<String> = buildList {
        add("DIRECT")
        add("REJECT")
        addAll(groupNames(proxies))
        if (includeNodes) {
            addAll(
                proxies.asSequence()
                    .filter { !it.isGroup && isSelectableTarget(it.name) }
                    .map { it.name }
                    .take(nodeLimit)
                    .toList()
            )
        }
    }.distinct()
}
