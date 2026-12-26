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

    /**
     * 统一解析当前生效的主链路：优先顶层 Selector，其次顶层可见组，沿 now 链下钻到最终节点。
     * 忽略 GLOBAL、__dev_/__dom_ 内部组以及提醒节点，供首页/诊断/连接页共用。
     */
    data class CurrentNode(val groupName: String?, val nodeName: String?)

    fun resolveCurrentNode(proxies: List<ProxyNode>): CurrentNode {
        val byName = proxies.associateBy { it.name }
        val visibleGroups = proxies.filter {
            it.isGroup && it.name != "GLOBAL" && !isInternalGroup(it.name)
        }
        val active = visibleGroups.filter { !it.now.isNullOrBlank() }
        if (active.isEmpty()) return CurrentNode(null, null)
        val selectable = active.filter { !isInfoNode(it.now.orEmpty()) }
        val nested = visibleGroups.flatMap { it.all }.toSet()
        val topSelectable = selectable.filter { it.name !in nested }
        val selectorTypes = setOf("selector", "select")
        val start = topSelectable.firstOrNull { it.type.lowercase() in selectorTypes }
            ?: topSelectable.firstOrNull()
            ?: topSelectable.firstOrNull { it.name == "自动选择" }
            ?: topSelectable.firstOrNull()
            ?: active.firstOrNull { it.name == "自动选择" }
            ?: active.firstOrNull()
            ?: return CurrentNode(null, null)
        var current = start.now
        val seen = mutableSetOf<String>()
        while (current != null && seen.add(current)) {
            val next = byName[current]
            if (next?.isGroup == true) current = next.now else break
        }
        return CurrentNode(start.name, current?.takeUnless { isInfoNode(it) })
    }

    /** 从指定组（或节点名）沿 now 链下钻到最终真实节点；找不到时返回 null。 */
    fun resolveNodeFromGroup(proxies: List<ProxyNode>, groupName: String): String? {
        if (groupName.isBlank()) return null
        val byName = proxies.associateBy { it.name }
        var current: String? = groupName
        val seen = mutableSetOf<String>()
        while (current != null && seen.add(current)) {
            val node = byName[current] ?: return null
            if (node.isGroup) {
                current = node.now
            } else {
                return current.takeUnless { isInfoNode(it) }
            }
        }
        return null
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
