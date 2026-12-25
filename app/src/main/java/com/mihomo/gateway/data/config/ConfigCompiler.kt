package com.mihomo.gateway.data.config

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

    /**
     * 固定顺序：
     * 域名入口规则 → 自定义规则 → 订阅规则。
     */
    fun compile(
        base: String,
        sections: ManagedSections,
        previousCustomRules: List<String> = emptyList(),
        previousDomainRules: List<String> = emptyList(),
        extraProxies: List<Map<String, Any?>> = emptyList(),
        removeProxyNames: Set<String> = emptySet(),
        poolAliasNames: List<String> = emptyList()
    ): String = ConfigDocument.compile(
        base,
        sections,
        previousCustomRules,
        previousDomainRules,
        extraProxies,
        removeProxyNames,
        poolAliasNames
    )
}
