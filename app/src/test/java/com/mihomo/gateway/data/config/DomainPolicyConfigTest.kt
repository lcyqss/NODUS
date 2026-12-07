package com.mihomo.gateway.data.config

import com.mihomo.gateway.model.DomainMatchKind
import com.mihomo.gateway.model.DomainPattern
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.DomainPolicyCodec
import com.mihomo.gateway.model.DomainTargetMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainPolicyConfigTest {

    private val base = """
        proxy-groups:
          - { name: PROXY, type: select, proxies: [a] }
        rules:
          - DOMAIN-SUFFIX,example.net,DIRECT
          - MATCH,PROXY
        proxies:
          - { name: a, type: ss, server: 1.1.1.1, port: 1, cipher: aes-128-gcm, password: x }
    """.trimIndent()

    @Test
    fun `inject then strip roundtrip`() {
        var text = DomainPolicyConfig.injectGroups(
            base,
            listOf("- { name: __dom_x, type: fallback, proxies: ['a'], url: 'https://x', interval: 300 }")
        )
        text = DomainPolicyConfig.injectSubRules(
            text,
            listOf("DOMAIN-SUFFIX,openai.com,__dom_x")
        )
        text = DomainPolicyConfig.injectRule(text)

        assertTrue(text.contains(DomainPolicyConfig.RULE_LINE))
        assertTrue(text.contains("sub-rules:"))
        assertTrue(text.contains("domain_policy:"))
        assertTrue(text.contains("__dom_x"))

        val stripped = DomainPolicyConfig.strip(text)
        assertTrue(!stripped.contains("domain_policy"))
        assertTrue(!stripped.contains("__dom_x"))
        assertTrue(!stripped.contains("SUB-RULE"))
    }

    @Test
    fun `domain block coexists with device sub rules`() {
        val withDevice = base + "\nsub-rules:\n  devrule_x:\n    - 'DOMAIN-SUFFIX,corp.example,DIRECT'\n"
        var text = DomainPolicyConfig.injectSubRules(
            withDevice,
            listOf("DOMAIN-SUFFIX,openai.com,__dom_x")
        )
        text = DomainPolicyConfig.injectRule(text)
        assertTrue(text.contains("devrule_x"))
        assertTrue(text.contains("domain_policy"))

        val stripped = DomainPolicyConfig.strip(text)
        assertTrue(stripped.contains("devrule_x"))
        assertTrue(!stripped.contains("domain_policy"))
    }

    @Test
    fun `codec roundtrip`() {
        val policy = DomainPolicy(
            id = "11111111-2222-3333-4444-555555555555",
            name = "流媒体",
            patterns = listOf(DomainPattern(DomainMatchKind.SUFFIX, "netflix.com")),
            mode = DomainTargetMode.SELECTOR,
            existingTarget = "DIRECT",
            order = 2
        )
        val decoded = DomainPolicyCodec.decode(DomainPolicyCodec.encode(listOf(policy))).single()
        assertEquals(policy.id, decoded.id)
        assertEquals("流媒体", decoded.name)
        assertEquals(DomainMatchKind.SUFFIX, decoded.patterns.single().kind)
        assertEquals("netflix.com", decoded.patterns.single().value)
        assertEquals(DomainTargetMode.SELECTOR, decoded.mode)
        assertEquals(2, decoded.order)
        assertEquals("__dom_11111111", decoded.groupName)
    }
}
