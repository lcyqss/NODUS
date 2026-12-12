package com.mihomo.gateway.data.config

import com.mihomo.gateway.data.repo.RuleConfig

/**
 * 受管配置片段的唯一编排点。
 *
 * 目前仍复用各模块的纯文本渲染函数，但把“剥离旧片段 + 按固定顺序写回”
 * 收敛到一个地方，作为后续完整 ConfigCompiler 的基础。
 */
data class ManagedSections(
    val customRuleLines: List<String> = emptyList(),
    val deviceGroups: List<String> = emptyList(),
    val deviceSubRules: List<Pair<String, List<String>>> = emptyList(),
    val deviceListeners: List<String> = emptyList(),
    val domainGroups: List<String> = emptyList(),
    val domainRules: List<String> = emptyList()
)

data class DeviceContribution(
    val groups: List<String> = emptyList(),
    val subRules: List<Pair<String, List<String>>> = emptyList(),
    val listeners: List<String> = emptyList(),
    val macPolicy: String = "",
    val directDns: String = ""
)

data class DomainContribution(
    val groups: List<String> = emptyList(),
    val rules: List<String> = emptyList()
)

object ConfigCompiler {

    /** 去掉所有受管块，得到订阅/基础配置。 */
    fun stripManaged(text: String): String {
        var base = RuleConfig.strip(text)
        base = DevicePolicyConfig.strip(base)
        base = DomainPolicyConfig.strip(base)
        return base
    }

    /**
     * 固定顺序：
     * 设备组/子规则/listener → 域名组/子规则/入口规则 → 自定义规则。
     */
    fun compile(base: String, sections: ManagedSections): String {
        var text = stripManaged(base)

        text = DevicePolicyConfig.injectGroups(text, sections.deviceGroups)
        text = DevicePolicyConfig.injectSubRules(text, sections.deviceSubRules)
        text = DevicePolicyConfig.injectListeners(text, sections.deviceListeners)

        if (sections.domainRules.isNotEmpty()) {
            text = DomainPolicyConfig.injectGroups(text, sections.domainGroups)
            text = DomainPolicyConfig.injectSubRules(text, sections.domainRules)
            text = DomainPolicyConfig.injectRule(text)
        }

        text = RuleConfig.inject(text, sections.customRuleLines)
        return text
    }
}
