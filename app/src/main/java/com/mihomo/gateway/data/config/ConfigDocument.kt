package com.mihomo.gateway.data.config

import com.mihomo.gateway.data.catalog.NodePool
import com.mihomo.gateway.model.ProxyNames
import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import org.yaml.snakeyaml.nodes.Tag
import org.yaml.snakeyaml.representer.Representer
import org.yaml.snakeyaml.resolver.Resolver
import java.util.regex.Pattern

/**
 * 结构化配置渲染：按 YAML 结构替换受管组/子规则/listener/规则。
 * 自定义规则和域名规则通过快照识别旧行，不再依赖 marker。
 */
object ConfigDocument {

    fun compile(
        base: String,
        sections: ManagedSections,
        previousCustomRules: List<String> = emptyList(),
        previousDomainRules: List<String> = emptyList(),
        extraProxies: List<Map<String, Any?>> = emptyList(),
        removeProxyNames: Set<String> = emptySet(),
        poolAliasNames: List<String> = emptyList()
    ): String {
        val clean = stripLegacyCustomRules(base)
        val options = DumperOptions().apply { defaultFlowStyle = DumperOptions.FlowStyle.BLOCK }
        val yaml = newYaml(options)
        val root = loadRoot(yaml, clean)

        stripInfoProxyNodes(root)
        val baseProxyNames = mergeProxies(root, extraProxies, removeProxyNames)
        augmentOrdinaryGroups(root, poolAliasNames, baseProxyNames)
        mergeGroups(root, sections)
        mergeListeners(root, sections)
        mergeSubRules(root, sections)
        mergeRules(root, sections, previousCustomRules, previousDomainRules)

        return yaml.dump(root)
    }

    /** 只替换 rules 中的自定义/域名规则，供设备子规则解析使用。 */
    fun withCustomRules(
        base: String,
        previousCustomRules: List<String>,
        customRuleLines: List<String>,
        previousDomainRules: List<String> = emptyList()
    ): String {
        val clean = stripLegacyCustomRules(base)
        val options = DumperOptions().apply { defaultFlowStyle = DumperOptions.FlowStyle.BLOCK }
        val yaml = newYaml(options)
        val root = loadRoot(yaml, clean)
        mergeRules(
            root,
            ManagedSections(customRuleLines = customRuleLines),
            previousCustomRules,
            previousDomainRules
        )
        return yaml.dump(root)
    }

    private fun newYaml(options: DumperOptions) =
        Yaml(SafeConstructor(), Representer(options), options, LoaderOptions(), Yaml12Resolver())

    private fun loadRoot(yaml: Yaml, text: String): MutableMap<String, Any?> {
        val loaded = try {
            yaml.load<Any?>(text)
        } catch (e: Exception) {
            throw IllegalArgumentException("配置 YAML 解析失败: ${e.message}", e)
        }
        @Suppress("UNCHECKED_CAST")
        return loaded as? MutableMap<String, Any?>
            ?: throw IllegalArgumentException("配置根节点不是映射")
    }

    /**
     * YAML 1.2 布尔解析：只把 true/false 当布尔值。
     * 避免 on/off/yes/no 等节点名或密码在回写时被改成 true/false。
     */
    private class Yaml12Resolver : Resolver() {
        override fun addImplicitResolvers() {
            addImplicitResolver(Tag.BOOL, yaml12Bool, "tTfF", 10)
            addImplicitResolver(Tag.INT, INT, "-+0123456789")
            addImplicitResolver(Tag.FLOAT, FLOAT, "-+0123456789.")
            addImplicitResolver(Tag.MERGE, MERGE, "<", 10)
            addImplicitResolver(Tag.NULL, NULL, "~nN\u0000", 10)
            addImplicitResolver(Tag.NULL, EMPTY, null, 10)
            addImplicitResolver(Tag.YAML, YAML, "!&*", 10)
        }
    }

    /**
     * 移除模板订阅自带的信息提示节点（剩余流量/套餐到期等），并同步从所有策略组里剔除引用，
     * 避免它们被 URLTest/Fallback 当成真实代理选中。
     */
    private fun stripInfoProxyNodes(root: MutableMap<String, Any?>) {
        val proxies = root["proxies"] as? MutableList<Any?> ?: return
        val removed = mutableSetOf<String>()
        proxies.removeAll { item ->
            val name = nameOf(item).orEmpty()
            if (name.isNotBlank() && ProxyNames.isInfoNode(name)) {
                removed += name
                true
            } else {
                false
            }
        }
        if (proxies.isEmpty()) root.remove("proxies") else root["proxies"] = proxies
        if (removed.isEmpty()) return

        val groups = root["proxy-groups"] as? List<*> ?: return
        groups.forEach { raw ->
            @Suppress("UNCHECKED_CAST")
            val group = raw as? MutableMap<String, Any?> ?: return@forEach
            val members = group["proxies"] as? List<*> ?: return@forEach
            val filtered = members.filterNot { it?.toString() in removed }
            if (filtered.size != members.size) group["proxies"] = filtered
        }
    }

    private fun mergeProxies(
        root: MutableMap<String, Any?>,
        extraProxies: List<Map<String, Any?>>,
        removeProxyNames: Set<String>
    ): Set<String> {
        @Suppress("UNCHECKED_CAST")
        val proxies = (root["proxies"] as? MutableList<Any?>) ?: mutableListOf()
        // 只清理本应用注入的池节点/上次注入的分支节点，保留订阅原始 proxies 不变
        proxies.removeAll { item ->
            val name = nameOf(item).orEmpty()
            NodePool.isManagedAlias(name) || name in removeProxyNames
        }
        val existing = proxies.mapNotNull { nameOf(it) }.toSet()
        // 与订阅原始节点同名时保留原始节点，避免重复定义
        proxies.addAll(extraProxies.filter { proxy ->
            val name = proxy["name"]?.toString().orEmpty()
            name.isNotBlank() && name !in existing
        })
        if (proxies.isEmpty()) root.remove("proxies") else root["proxies"] = proxies
        return existing
    }

    /**
     * 普通设备保守兜底：只给订阅原生策略组（select / url-test / fallback / load-balance）
     * 追加非模板订阅的池节点，不修改规则语义和嵌套组关系。
     * select 组同样追加，保证主选择组里可以手动选择跨订阅节点。
     */
    private fun augmentOrdinaryGroups(
        root: MutableMap<String, Any?>,
        poolAliasNames: List<String>,
        baseProxyNames: Set<String>
    ) {
        val aliases = poolAliasNames.filter { NodePool.isManagedAlias(it) }.distinct()
        val groups = root["proxy-groups"] as? List<*> ?: return
        groups.forEach { raw ->
            @Suppress("UNCHECKED_CAST")
            val group = raw as? MutableMap<String, Any?> ?: return@forEach
            val name = group["name"]?.toString().orEmpty()
            if (name.startsWith("__dev_") || name.startsWith("__dom_")) return@forEach
            val type = group["type"]?.toString()?.lowercase().orEmpty()
            if (type !in ORDINARY_POOL_GROUP_TYPES) return@forEach
            val members = (group["proxies"] as? List<*>)
                ?.mapNotNull { it?.toString() }
                ?: return@forEach
            val cleaned = members.filterNot { NodePool.isManagedAlias(it) }
            val hasBaseNode = cleaned.any { it in baseProxyNames }
            val next = if (hasBaseNode) (cleaned + aliases).distinct() else cleaned
            if (next != members) group["proxies"] = next
        }
    }

    /** 读取配置中所有 proxies 名称，供调用方区分原始节点与上次注入节点。 */
    fun proxyNames(text: String): Set<String> {
        val root = runCatching {
            Yaml(SafeConstructor()).load<Any?>(text) as? Map<*, *>
        }.getOrNull() ?: return emptySet()
        return (root["proxies"] as? List<*>)
            ?.mapNotNull { nameOf(it) }
            ?.toSet()
            .orEmpty()
    }

    private fun mergeGroups(root: MutableMap<String, Any?>, sections: ManagedSections) {
        @Suppress("UNCHECKED_CAST")
        val groups = (root["proxy-groups"] as? MutableList<Any?>) ?: mutableListOf()
        groups.removeAll {
            val name = nameOf(it).orEmpty()
            name.startsWith("__dev_") || name.startsWith("__dom_")
        }
        groups.addAll(parseList(sections.deviceGroups + sections.domainGroups))
        if (groups.isEmpty()) root.remove("proxy-groups") else root["proxy-groups"] = groups
    }

    private fun mergeListeners(root: MutableMap<String, Any?>, sections: ManagedSections) {
        @Suppress("UNCHECKED_CAST")
        val listeners = (root["listeners"] as? MutableList<Any?>) ?: mutableListOf()
        listeners.removeAll {
            val name = nameOf(it).orEmpty()
            name.startsWith("dev4-") || name.startsWith("dev6-")
        }
        listeners.addAll(parseList(sections.deviceListeners))
        if (listeners.isEmpty()) root.remove("listeners") else root["listeners"] = listeners
    }

    private fun mergeSubRules(root: MutableMap<String, Any?>, sections: ManagedSections) {
        @Suppress("UNCHECKED_CAST")
        val subRules = (root["sub-rules"] as? MutableMap<String, Any?>) ?: linkedMapOf()
        subRules.keys.removeIf { it == "domain_policy" || it.startsWith("devrule_") }
        sections.deviceSubRules.forEach { (name, rules) -> subRules[name] = rules }
        if (subRules.isEmpty()) root.remove("sub-rules") else root["sub-rules"] = subRules
    }

    private fun mergeRules(
        root: MutableMap<String, Any?>,
        sections: ManagedSections,
        previousCustomRules: List<String>,
        previousDomainRules: List<String>
    ) {
        @Suppress("UNCHECKED_CAST")
        val rules = (root["rules"] as? MutableList<Any?>) ?: mutableListOf()

        // 旧版本的 SUB-RULE 入口直接丢弃
        rules.removeAll {
            val line = (it as? String)?.trim().orEmpty()
            line.startsWith("SUB-RULE") && line.contains("domain_policy")
        }

        // 每条旧受管规则只移除一次（受管规则总在头部，优先命中头部这份），
        // 订阅里恰好相同的规则副本必须保留。
        val previousManaged = (previousDomainRules + previousCustomRules)
            .map { it.trim() }
            .filter { it.isNotBlank() }
        previousManaged.forEach { line ->
            val index = rules.indexOfFirst { (it as? String)?.trim() == line }
            if (index >= 0) rules.removeAt(index)
        }

        val domain = sections.domainRules.map { it.trim() }.filter { it.isNotBlank() }
        val custom = sections.customRuleLines.map { it.trim() }.filter { it.isNotBlank() }
        rules.addAll(0, domain)
        rules.addAll(domain.size, custom)
        root["rules"] = rules
    }

    private fun parseList(lines: List<String>): List<Map<String, Any?>> {
        if (lines.isEmpty()) return emptyList()
        val text = "items:\n" + lines.joinToString("\n") { "  $it" }
        val root = try {
            Yaml(SafeConstructor()).load<Any?>(text)
        } catch (e: Exception) {
            throw IllegalArgumentException("受管配置片段解析失败: ${e.message}", e)
        }
        val items = (root as? Map<*, *>)?.get("items")
        if (items !is List<*>) {
            throw IllegalArgumentException("受管配置片段格式不正确")
        }
        return items.map { item ->
            item as? Map<String, Any?> ?: throw IllegalArgumentException("受管配置片段格式不正确")
        }
    }

    private fun nameOf(item: Any?): String? =
        (item as? Map<*, *>)?.get("name")?.toString()
}

private val yaml12Bool = Pattern.compile("^(?:true|True|TRUE|false|False|FALSE)$")

private val ORDINARY_POOL_GROUP_TYPES = setOf("select", "url-test", "fallback", "load-balance")

/** 兼容旧版本配置：首次升级时把 marker 块去掉，规则由快照接管。 */
private fun stripLegacyCustomRules(text: String): String {
    var skipping = false
    return text.lineSequence().filterNot { line ->
        when (line.trim()) {
            "# >>> custom rules" -> {
                skipping = true
                true
            }
            "# <<< custom rules" -> {
                skipping = false
                true
            }
            else -> skipping
        }
    }.joinToString("\n")
}
