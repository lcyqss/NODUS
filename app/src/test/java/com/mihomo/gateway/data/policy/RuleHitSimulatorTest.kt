package com.mihomo.gateway.data.policy

import com.mihomo.gateway.model.RuleInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleHitSimulatorTest {

    private fun rule(type: String, payload: String, proxy: String = "PROXY") = RuleInfo(type, payload, proxy)

    @Test
    fun matchesDomainSuffixAndKeywordInOrder() {
        val rules = listOf(
            rule("GEOIP", "CN", "DIRECT"),
            rule("DOMAIN-SUFFIX", "example.com", "PROXY"),
            rule("DOMAIN-KEYWORD", "ads", "REJECT"),
            rule("MATCH", "", "DIRECT")
        )
        val hit = RuleHitSimulator.simulate(rules, "https://api.example.com/path")
        assertEquals("example.com", hit.matched?.payload)
        assertEquals(1, hit.matchedIndex)
        assertTrue(hit.uncertain)
        assertEquals(listOf("GEOIP"), hit.skipped.map { it.type })

        val keyword = RuleHitSimulator.simulate(rules.drop(1), "ads.example.net")
        assertEquals("DOMAIN-KEYWORD", keyword.matched?.type)
        assertEquals("REJECT", keyword.matched?.proxy)
        assertFalse(keyword.uncertain)
    }

    @Test
    fun matchesExactDomainAndIpCidr() {
        val rules = listOf(
            rule("DOMAIN", "a.example.com", "A"),
            rule("IP-CIDR", "10.0.0.0/8", "B"),
            rule("MATCH", "", "DIRECT")
        )
        assertEquals("A", RuleHitSimulator.simulate(rules, "a.example.com").matched?.proxy)
        val ipHit = RuleHitSimulator.simulate(rules, "10.2.3.4")
        assertEquals("B", ipHit.matched?.proxy)
        assertEquals(1, ipHit.matchedIndex)
        assertEquals("DIRECT", RuleHitSimulator.simulate(rules, "192.168.1.1").matched?.proxy)
    }

    @Test
    fun matchesSourceIpRuleAndNormalizesHost() {
        val rules = listOf(
            rule("SRC-IP-CIDR", "192.168.0.0/16", "LAN"),
            rule("DOMAIN", "example.com", "WAN"),
            rule("MATCH", "", "DIRECT")
        )
        val hit = RuleHitSimulator.simulate(rules, "EXAMPLE.COM.", "192.168.1.20")
        assertEquals("LAN", hit.matched?.proxy)
        val wan = RuleHitSimulator.simulate(rules, "http://example.com:443/a", "8.8.8.8")
        assertEquals("WAN", wan.matched?.proxy)
        assertEquals("example.com", RuleHitSimulator.normalizeHost("HTTP://Example.COM.:443/a"))
        assertEquals("::1", RuleHitSimulator.normalizeHost("[::1]:443"))
    }

    @Test
    fun matchesMihomoApiCamelCaseRuleTypes() {
        val rules = listOf(
            rule("DomainSuffix", "example.com", "PROXY"),
            rule("DomainKeyword", "ads", "REJECT"),
            rule("IPCIDR", "10.0.0.0/8", "LAN"),
            rule("SrcIPCIDR", "192.168.1.0/24", "LOCAL"),
            rule("Match", "", "DIRECT")
        )
        val suffix = RuleHitSimulator.simulate(rules, "api.example.com")
        assertEquals("PROXY", suffix.matched?.proxy)
        assertEquals(0, suffix.matchedIndex)
        assertFalse(suffix.uncertain)

        val keyword = RuleHitSimulator.simulate(rules.drop(1), "cdn.ads.net")
        assertEquals("REJECT", keyword.matched?.proxy)
        assertEquals(0, keyword.matchedIndex)

        val ip = RuleHitSimulator.simulate(rules.drop(2), "10.2.3.4")
        assertEquals("LAN", ip.matched?.proxy)

        val src = RuleHitSimulator.simulate(rules.drop(3), "example.org", "192.168.1.9")
        assertEquals("LOCAL", src.matched?.proxy)

        val match = RuleHitSimulator.simulate(rules.drop(4), "anything.example")
        assertEquals("DIRECT", match.matched?.proxy)
        assertTrue(match.skipped.isEmpty())
    }

    @Test
    fun reportsNoMatchAndSkippedRules() {
        val rules = listOf(
            rule("RULE-SET", "ads", "REJECT"),
            rule("DOMAIN", "other.com", "PROXY")
        )
        val result = RuleHitSimulator.simulate(rules, "example.com")
        assertNull(result.matched)
        assertEquals(1, result.skipped.size)
        assertEquals("RULE-SET", result.skipped.first().type)
        assertTrue(result.uncertain)
    }
}
