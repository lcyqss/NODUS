package com.mihomo.gateway.data.config

import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import org.yaml.snakeyaml.representer.Representer

/**
 * 结构化配置渲染：按 YAML 结构替换受管组/子规则/listener/规则。
 * 自定义规则和域名规则通过快照识别旧行，不再依赖 marker。
 */
object ConfigDocument {

    fun compile(
        base: String,
        sections: ManagedSections,
        previousCustomRules: List<String> = emptyList(),
        previousDomainRules: List<String> = emptyList()
    ): String {
        val clean = stripLegacyCustomRules(base)
        val root = runCatching {
            Yaml(SafeConstructor()).load<MutableMap<String, Any?>>(clean)
        }.getOrNull() ?: return clean

        mergeGroups(root, sections)
        mergeListeners(root, sections)
        mergeSubRules(root, sections)
        mergeRules(root, sections, previousCustomRules, previousDomainRules)

        val options = DumperOptions().apply { defaultFlowStyle = DumperOptions.FlowStyle.BLOCK }
        return Yaml(SafeConstructor(), Representer(options), options).dump(root)
    }

    /** 只替换 rules 中的自定义/域名规则，供设备子规则解析使用。 */
    fun withCustomRules(
        base: String,
        previousCustomRules: List<String>,
        customRuleLines: List<String>,
        previousDomainRules: List<String> = emptyList()
    ): String {
        val clean = stripLegacyCustomRules(base)
        val root = runCatching {
            Yaml(SafeConstructor()).load<MutableMap<String, Any?>>(clean)
        }.getOrNull() ?: return clean
        mergeRules(
            root,
            ManagedSections(customRuleLines = customRuleLines),
            previousCustomRules,
            previousDomainRules
        )
        val options = DumperOptions().apply { defaultFlowStyle = DumperOptions.FlowStyle.BLOCK }
        return Yaml(SafeConstructor(), Representer(options), options).dump(root)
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

        val previous = (previousCustomRules + previousDomainRules)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toSet()
        if (previous.isNotEmpty()) {
            rules.removeAll { (it as? String)?.trim() in previous }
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
        val root = runCatching {
            Yaml(SafeConstructor()).load<Map<String, Any?>>(text)
        }.getOrNull() ?: return emptyList()
        @Suppress("UNCHECKED_CAST")
        return (root["items"] as? List<Map<String, Any?>>).orEmpty()
    }

    private fun nameOf(item: Any?): String? =
        (item as? Map<*, *>)?.get("name")?.toString()
}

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
