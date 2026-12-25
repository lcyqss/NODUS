package com.mihomo.gateway.data.policy

import com.mihomo.gateway.model.DevicePolicy
import com.mihomo.gateway.model.DeviceRoutingMode
import com.mihomo.gateway.model.DomainMatchKind
import com.mihomo.gateway.model.DomainPattern
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.DomainTargetMode
import com.mihomo.gateway.model.RuleInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyPathSimulatorTest {

    private fun rule(type: String, payload: String, proxy: String = "PROXY") =
        RuleInfo(type, payload, proxy)

    private fun device(
        mac: String = "AA:BB:CC:DD:EE:FF",
        mode: DeviceRoutingMode,
        label: String = "手机"
    ) = DevicePolicy(id = "d1", mac = mac, label = label, mode = mode)

    private fun domain(
        vararg patterns: DomainPattern,
        name: String = "测试域名策略",
        mode: DomainTargetMode = DomainTargetMode.EXISTING,
        existingTarget: String = "REJECT",
        order: Int = 0,
        enabled: Boolean = true
    ) = DomainPolicy(
        id = "dom1",
        name = name,
        enabled = enabled,
        order = order,
        patterns = patterns.toList(),
        mode = mode,
        existingTarget = existingTarget
    )

    @Test
    fun deviceDirectBypassesRulesAndDomainPolicies() {
        val result = PolicyPathSimulator.simulate(
            query = "api.example.com",
            clientMac = "aa:bb:cc:dd:ee:ff",
            rules = listOf(rule("DOMAIN-SUFFIX", "example.com", "PROXY")),
            devicePolicies = listOf(device(mode = DeviceRoutingMode.DIRECT, label = "NAS")),
            domainPolicies = listOf(domain(DomainPattern(DomainMatchKind.SUFFIX, "example.com")))
        )
        assertEquals(PolicySourceKind.DEVICE_DIRECT, result.source.kind)
        assertEquals("DIRECT", result.effectiveTarget)
        assertFalse(result.rulesEvaluated)
        assertNull(result.matchedRule)
        assertTrue(result.steps.any { it.contains("NAS") })
        assertTrue(result.steps.any { it.contains("绕过 NODUS") })
    }

    @Test
    fun deviceGlobalModeSkipsRuleMatching() {
        val result = PolicyPathSimulator.simulate(
            query = "www.google.com",
            clientIp = "192.168.1.20",
            clientMac = "AA:BB:CC:DD:EE:FF",
            rules = listOf(rule("DOMAIN-SUFFIX", "google.com", "PROXY")),
            devicePolicies = listOf(device(mode = DeviceRoutingMode.GLOBAL))
        )
        assertEquals(PolicySourceKind.DEVICE_POLICY, result.source.kind)
        assertFalse(result.rulesEvaluated)
        assertEquals("设备策略组", result.effectiveTarget)
        assertNull(result.matchedRule)
    }

    @Test
    fun deviceRuleModeStripsDomainRulesAndRewritesTarget() {
        val domainRule = domain(
            DomainPattern(DomainMatchKind.SUFFIX, "ads.com"),
            name = "广告",
            existingTarget = "REJECT"
        )
        val rules = listOf(
            rule("DOMAIN-SUFFIX", "ads.com", "REJECT"),
            rule("DOMAIN-SUFFIX", "ads.com", "PROXY"),
            rule("MATCH", "", "DIRECT")
        )
        val rewritten = PolicyPathSimulator.simulate(
            query = "ads.com",
            clientMac = "AA:BB:CC:DD:EE:FF",
            rules = rules,
            devicePolicies = listOf(device(mode = DeviceRoutingMode.RULE)),
            domainPolicies = listOf(domainRule)
        )
        assertTrue(rewritten.rulesEvaluated)
        assertEquals(0, rewritten.matchedIndex)
        assertEquals("PROXY", rewritten.matchedRule?.proxy)
        assertTrue(rewritten.targetRewritten)
        assertTrue(rewritten.effectiveTarget.contains("设备策略组"))
        assertTrue(rewritten.effectiveTarget.contains("PROXY"))

        val keepDirect = PolicyPathSimulator.simulate(
            query = "other.com",
            clientMac = "AA:BB:CC:DD:EE:FF",
            rules = rules,
            devicePolicies = listOf(device(mode = DeviceRoutingMode.RULE)),
            domainPolicies = listOf(domainRule)
        )
        assertEquals("DIRECT", keepDirect.effectiveTarget)
        assertFalse(keepDirect.targetRewritten)
        assertEquals("MATCH", keepDirect.matchedRule?.type)
    }

    @Test
    fun domainPolicyExistingTargetWinsBeforeRules() {
        val result = PolicyPathSimulator.simulate(
            query = "https://cdn.ads.example.com/x",
            rules = listOf(
                rule("DOMAIN-SUFFIX", "ads.example.com", "REJECT"),
                rule("DOMAIN-SUFFIX", "example.com", "PROXY"),
                rule("MATCH", "", "DIRECT")
            ),
            domainPolicies = listOf(
                domain(
                    DomainPattern(DomainMatchKind.KEYWORD, "ads"),
                    name = "广告拦截",
                    existingTarget = "REJECT"
                )
            )
        )
        assertEquals(PolicySourceKind.DOMAIN_POLICY, result.source.kind)
        assertFalse(result.rulesEvaluated)
        assertEquals("REJECT", result.effectiveTarget)
        assertEquals("DOMAIN-KEYWORD,ads", result.matchedPattern)
        assertTrue(result.steps.any { it.contains("广告拦截") })
        assertTrue(result.steps.any { it.contains("最终规则最前") })
    }

    @Test
    fun deviceRuleBranchHandlesMihomoApiTypesAndStripsDomainRules() {
        val domainRule = domain(
            DomainPattern(DomainMatchKind.SUFFIX, "ads.com"),
            name = "广告",
            existingTarget = "REJECT"
        )
        val rules = listOf(
            rule("DomainSuffix", "ads.com", "REJECT"),
            rule("DomainSuffix", "ads.com", "PROXY"),
            rule("Match", "", "DIRECT")
        )
        val result = PolicyPathSimulator.simulate(
            query = "ads.com",
            clientMac = "AA:BB:CC:DD:EE:FF",
            rules = rules,
            devicePolicies = listOf(device(mode = DeviceRoutingMode.RULE)),
            domainPolicies = listOf(domainRule)
        )
        assertTrue(result.rulesEvaluated)
        assertEquals(0, result.matchedIndex)
        assertEquals("PROXY", result.matchedRule?.proxy)
        assertTrue(result.targetRewritten)
        assertTrue(result.effectiveTarget.contains("设备策略组"))
    }

    @Test
    fun domainPolicySelectorReportsFriendlyGroupWithoutInternalName() {
        val selector = domain(
            DomainPattern(DomainMatchKind.SUFFIX, "google.com"),
            name = "Google 分流",
            mode = DomainTargetMode.SELECTOR
        )
        val result = PolicyPathSimulator.simulate(
            query = "www.google.com",
            rules = listOf(rule("DOMAIN-SUFFIX", "google.com", "${selector.groupName}_p")),
            domainPolicies = listOf(selector)
        )
        assertEquals(PolicySourceKind.DOMAIN_POLICY, result.source.kind)
        assertFalse(result.rulesEvaluated)
        assertTrue(result.effectiveTarget.contains("域名策略组"))
        assertFalse(result.effectiveTarget.contains(selector.groupName))
        assertTrue(result.steps.none { it.contains(selector.groupName) })
        assertTrue(result.steps.any { it.contains("选择器") })
    }

    @Test
    fun ordinaryDeviceFallsBackToFinalRules() {
        val result = PolicyPathSimulator.simulate(
            query = "api.example.com",
            rules = listOf(
                rule("GEOIP", "CN", "DIRECT"),
                rule("DOMAIN-SUFFIX", "example.com", "PROXY"),
                rule("MATCH", "", "DIRECT")
            ),
            domainPolicies = listOf(domain(DomainPattern(DomainMatchKind.SUFFIX, "other.com")))
        )
        assertEquals(PolicySourceKind.ORDINARY, result.source.kind)
        assertTrue(result.rulesEvaluated)
        assertEquals(1, result.matchedIndex)
        assertEquals("PROXY", result.effectiveTarget)
        assertTrue(result.uncertain)
        assertEquals(1, result.skipped.size)
    }

    @Test
    fun stripDomainPrefixOnlyRemovesMatchingLeadingRules() {
        val policies = listOf(
            domain(
                DomainPattern(DomainMatchKind.SUFFIX, "a.com"),
                DomainPattern(DomainMatchKind.SUFFIX, "b.com"),
                existingTarget = "PROXY"
            )
        )
        val rules = listOf(
            rule("DOMAIN-SUFFIX", "a.com", "PROXY"),
            rule("DOMAIN-SUFFIX", "b.com", "PROXY"),
            rule("DOMAIN-SUFFIX", "c.com", "DIRECT")
        )
        val stripped = PolicyPathSimulator.stripDomainPolicyPrefix(rules, policies)
        assertEquals(1, stripped.size)
        assertEquals("c.com", stripped.first().payload)

        // 规则尚未包含域名策略规则时不剥离任何内容
        val stale = listOf(rule("MATCH", "", "DIRECT"))
        assertEquals(stale, PolicyPathSimulator.stripDomainPolicyPrefix(stale, policies))

        // 禁用策略不参与剥离
        val disabled = policies.map { it.copy(enabled = false) }
        assertEquals(rules, PolicyPathSimulator.stripDomainPolicyPrefix(rules, disabled))
    }
}
