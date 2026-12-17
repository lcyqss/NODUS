package com.mihomo.gateway.model

import org.junit.Assert.assertEquals
import org.junit.Test

class CustomRuleTest {

    @Test
    fun `domain rules ignore stale no-resolve flag`() {
        val rule = CustomRule(
            id = "r1",
            kind = RuleKind.DOMAIN_SUFFIX,
            value = "lckfb.com",
            target = "DIRECT",
            noResolve = true
        )
        assertEquals("DOMAIN-SUFFIX,lckfb.com,DIRECT", rule.toRuleLine())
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
}
