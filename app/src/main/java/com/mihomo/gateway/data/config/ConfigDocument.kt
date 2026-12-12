package com.mihomo.gateway.data.config

import com.mihomo.gateway.data.repo.RuleConfig
import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import org.yaml.snakeyaml.representer.Representer

/**
 * 结构化配置渲染：按 YAML 结构替换受管组/子规则/listener/入口规则，
 * 不再依赖 device/domain 的文本 marker。
 *
 * 自定义规则仍使用 RuleConfig 的标记块，作为删除旧规则的依据。
 */
object ConfigDocument {

    fun compile(base: String, sections: ManagedSections): String {
        val clean = RuleConfig.strip(base)
        val root = runCatching {
            Yaml(SafeConstructor()).load<MutableMap<String, Any?>>(clean)
        }.getOrNull() ?: return clean

        mergeGroups(root, sections)
        mergeListeners(root, sections)
        mergeSubRules(root, sections)
        mergeRules(root, sections)

        val options = DumperOptions().apply { defaultFlowStyle = DumperOptions.FlowStyle.BLOCK }
        return Yaml(SafeConstructor(), Representer(options), options).dump(root)
    }

    private fun mergeGroups(root: MutableMap<String, Any?>, sections: ManagedSections) {
        @Suppress("UNCHECKED_CAST")
        val groups = (root["proxy-groups"] as? MutableList<Any?>) ?: mutableListOf()
        groups.removeAll { nameOf(it)?.startsWith("__dev_") == true || nameOf(it)?.startsWith("__dom_") == true }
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
        if (sections.domainRules.isNotEmpty()) {
            subRules["domain_policy"] = sections.domainRules
        }
        if (subRules.isEmpty()) root.remove("sub-rules") else root["sub-rules"] = subRules
    }

    private fun mergeRules(root: MutableMap<String, Any?>, sections: ManagedSections) {
        @Suppress("UNCHECKED_CAST")
        val rules = (root["rules"] as? MutableList<Any?>) ?: mutableListOf()
        rules.removeAll {
            val line = (it as? String)?.trim().orEmpty()
            line.startsWith("SUB-RULE") && line.contains("domain_policy")
        }
        if (sections.domainRules.isNotEmpty()) {
            // 域名策略必须高于订阅规则，自定义规则再插到它后面
            rules.add(0, "SUB-RULE,(OR,((NETWORK,TCP),(NETWORK,UDP))),domain_policy")
        }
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
