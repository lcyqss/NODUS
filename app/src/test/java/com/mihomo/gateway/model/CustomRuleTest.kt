package com.mihomo.gateway.model

import org.junit.Assert.assertEquals
import org.junit.Test

class CustomRuleTest {

    @Test
    fun `domain rules ignore stale no-resolve flag`() {
        val rule = CustomRule(
            id = "r1",
            kind = RuleKind.DOMAIN_SUFFIX,
            value = "example.com",
            target = "DIRECT",
            noResolve = true
        )
        assertEquals("DOMAIN-SUFFIX,example.com,DIRECT", rule.toRuleLine())
    }

    @Test
    fun `ip rules keep no-resolve`() {
        val rule = CustomRule(
            id = "r2",
            kind = RuleKind.IP_CIDR,
            value = "1.1.1.1/32",
            target = "DIRECT",
            noResolve = false
        )
        assertEquals("IP-CIDR,1.1.1.1/32,DIRECT,no-resolve", rule.toRuleLine())
    }

    @Test
    fun `api camel case rule types share display and match keys`() {
        assertEquals("DOMAIN-SUFFIX", displayRuleType("DomainSuffix"))
        assertEquals("DOMAIN-KEYWORD", displayRuleType("DomainKeyword"))
        assertEquals("IP-CIDR", displayRuleType("IPCIDR"))
        assertEquals("SRC-IP-CIDR", displayRuleType("SrcIPCIDR"))
        assertEquals("DOMAIN-SUFFIX", displayRuleType("DOMAIN-SUFFIX"))
        assertEquals(
            ruleMatchKey("DomainSuffix", "Example.COM"),
            ruleMatchKey("DOMAIN-SUFFIX", "example.com")
        )
        assertEquals(ruleMatchKey("IPCIDR", "10.0.0.0/8"), ruleMatchKey("IP-CIDR", "10.0.0.0/8"))
    }

    @Test
    fun `rule validation rejects malformed cidr and domain input`() {
        assertEquals(null, validateRuleInput(RuleKind.IP_CIDR, "192.168.1.0/24", "DIRECT"))
        assertEquals(null, validateRuleInput(RuleKind.IP_CIDR, "0.0.0.0/0", "DIRECT"))
        assertEquals("IPv4 地址每段需为 0–255", validateRuleInput(RuleKind.IP_CIDR, "999.1.1.1/24", "DIRECT"))
        assertEquals("IPv4 前缀需为 0–32", validateRuleInput(RuleKind.IP_CIDR, "1.2.3.4/33", "DIRECT"))
        assertEquals("IPv4 网段格式应为 a.b.c.d/前缀", validateRuleInput(RuleKind.IP_CIDR, "1.2.3.4", "DIRECT"))

        assertEquals(null, validateRuleInput(RuleKind.IP_CIDR6, "2001:db8::/32", "DIRECT"))
        assertEquals("IPv6 前缀需为 0–128", validateRuleInput(RuleKind.IP_CIDR6, "2001:db8::/129", "DIRECT"))
        assertEquals("IPv6 网段格式应为 地址/前缀", validateRuleInput(RuleKind.IP_CIDR6, "not-an-ip/64", "DIRECT"))

        assertEquals(null, validateRuleInput(RuleKind.DOMAIN_SUFFIX, "example.com", "DIRECT"))
        assertEquals("只填写域名，不要带协议或路径", validateRuleInput(RuleKind.DOMAIN_SUFFIX, "https://example.com/a", "DIRECT"))
        assertEquals("内容不能包含空格、逗号或控制字符", validateRuleInput(RuleKind.DOMAIN_KEYWORD, "a,b", "REJECT"))
        assertEquals("目标策略不能为空", validateRuleInput(RuleKind.DOMAIN, "example.com", " "))
    }
}
