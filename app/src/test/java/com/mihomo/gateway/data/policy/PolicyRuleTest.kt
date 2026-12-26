package com.mihomo.gateway.data.policy

import com.mihomo.gateway.model.CustomRule
import com.mihomo.gateway.model.DomainMatchKind
import com.mihomo.gateway.model.DomainPattern
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.RuleKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyRuleTest {

    @Test
    fun `custom rule adapters keep wire output`() {
        val rules = listOf(
            CustomRule("1", RuleKind.DOMAIN_SUFFIX, "example.com", "PROXY"),
            CustomRule("2", RuleKind.IP_CIDR, "1.1.1.1/32", "DIRECT", noResolve = true),
            CustomRule("3", RuleKind.SRC_IP_CIDR, "10.0.0.0/8", "REJECT")
        )
        rules.forEach {
            assertEquals(it.toRuleLine(), it.toPolicyRule().toRuleLine())
        }
        assertEquals(PolicyScope.ALL, rules[0].toPolicyRule().scope)
    }

    @Test
    fun `domain policy becomes normal scoped rules`() {
        val policy = DomainPolicy(
            id = "p1",
            patterns = listOf(
                DomainPattern(DomainMatchKind.SUFFIX, "emby.wtf"),
                DomainPattern(DomainMatchKind.KEYWORD, "imetyou")
            ),
            order = 2
        )
        val rules = policy.toPolicyRules("__dom_p1")
        assertEquals(2, rules.size)
        assertTrue(rules.all { it.scope == PolicyScope.NORMAL })
        assertEquals(
            listOf(
                "DOMAIN-SUFFIX,emby.wtf,__dom_p1",
                "DOMAIN-KEYWORD,imetyou,__dom_p1"
            ),
            PolicyRuleCompiler.lines(rules)
        )
    }

    @Test
    fun `compiler filters disabled rules and scope`() {
        val rules = listOf(
            PolicyRule("a", PolicyScope.ALL, PolicyMatch.Domain(DomainMatchKind.DOMAIN, "a.com"), PolicyTarget.Direct),
            PolicyRule("b", PolicyScope.NORMAL, PolicyMatch.Domain(DomainMatchKind.DOMAIN, "b.com"), PolicyTarget.Direct),
            PolicyRule("c", PolicyScope.NORMAL, PolicyMatch.Domain(DomainMatchKind.DOMAIN, "c.com"), PolicyTarget.Direct, enabled = false)
        )
        assertEquals(listOf("DOMAIN,b.com,DIRECT"), PolicyRuleCompiler.lines(rules, PolicyScope.NORMAL))
    }

    @Test
    fun `legacy template alias targets are canonicalized before compile`() {
        val legacy = "__nodus_pool_sub_aaa_a1b2c3d4_HK-01"
        val aliases = mapOf(legacy to "HK-01")
        val rule = CustomRule("1", RuleKind.DOMAIN, "example.com", legacy).toPolicyRule()
        assertEquals("DOMAIN,example.com,HK-01", rule.withCanonicalTarget(aliases).toRuleLine())
        assertEquals(
            "DOMAIN,example.com,DIRECT",
            CustomRule("2", RuleKind.DOMAIN, "example.com", "DIRECT").toPolicyRule()
                .withCanonicalTarget(aliases)
                .toRuleLine()
        )
        assertEquals(
            "DOMAIN,example.com,OTHER",
            CustomRule("3", RuleKind.DOMAIN, "example.com", "OTHER").toPolicyRule()
                .withCanonicalTarget(aliases)
                .toRuleLine()
        )
    }
}
