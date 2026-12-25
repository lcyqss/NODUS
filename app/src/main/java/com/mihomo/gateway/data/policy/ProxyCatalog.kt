package com.mihomo.gateway.data.policy

import com.mihomo.gateway.model.ProxyNames
import com.mihomo.gateway.model.ProxyNode

/**
 * 目标目录：统一过滤内部策略组、信息伪节点，以及可选的节点列表。
 */
object ProxyCatalog {

    val HIDDEN_TARGETS = setOf("COMPATIBLE", "PASS", "PASS-RULE", "REJECT-DROP")
    private val BUILTIN_TARGETS = HIDDEN_TARGETS + setOf(
        "DIRECT", "REJECT", "REJECT-TINYGIF", "GLOBAL", "RETURN"
    )

    fun isHiddenTarget(name: String): Boolean = name in HIDDEN_TARGETS

    /** 内核内置伪目标 / 出站，不属于任何订阅或 Provider 的真实节点。 */
    fun isBuiltinTarget(name: String): Boolean = name.trim().uppercase() in BUILTIN_TARGETS

    fun isInternalGroup(name: String): Boolean =
        name.startsWith("__dev_") || name.startsWith("__dom_")

    fun isInfoNode(name: String): Boolean = ProxyNames.isInfoNode(name)

    fun isSelectableTarget(name: String): Boolean =
        name.isNotBlank() && !isHiddenTarget(name) && !isInternalGroup(name) && !isInfoNode(name)

    fun groupNames(proxies: List<ProxyNode>): List<String> =
        proxies.asSequence()
            // 只对非组节点过滤信息伪节点；策略组名称即使包含「订阅 / 官网」等词也应保留
            .filter { it.isGroup && !isInternalGroup(it.name) }
            .map { it.name }
            .distinct()
            .toList()

    /**
     * 首页「当前节点」与代理页默认选中的主策略组：
     * 优先顶层 Selector（没有被其它组当作成员引用），其次其它顶层组；
     * 没有明确顶层组时再回退到「自动选择」/首个组。
     */
    fun primaryGroupName(proxies: List<ProxyNode>): String? {
        val groups = proxies.filter {
            it.isGroup && !isInternalGroup(it.name) && it.name != "GLOBAL"
        }
        if (groups.isEmpty()) return null
        val referenced = groups.flatMap { it.all }.toSet()
        val topLevel = groups.filter { it.name !in referenced }
        val selectorTypes = setOf("selector", "select")
        val withValue = topLevel.filter { !it.now.isNullOrBlank() }
        return withValue.firstOrNull { it.type.lowercase() in selectorTypes }?.name
            ?: withValue.firstOrNull()?.name
            ?: topLevel.firstOrNull { it.type.lowercase() in selectorTypes }?.name
            ?: topLevel.firstOrNull()?.name
            ?: groups.firstOrNull { it.name == "自动选择" }?.name
            ?: groups.firstOrNull()?.name
    }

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
