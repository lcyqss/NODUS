package com.mihomo.gateway.data.backup

import com.mihomo.gateway.model.CustomRule
import com.mihomo.gateway.model.RuleKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleExportCodecTest {

    @Test
    fun roundTripPreservesRuleFields() {
        val source = listOf(
            CustomRule(
                id = "1",
                kind = RuleKind.DOMAIN_SUFFIX,
                value = "example.com",
                target = "DIRECT",
                enabled = false,
                noResolve = false
            ),
            CustomRule(
                id = "2",
                kind = RuleKind.IP_CIDR,
                value = "10.0.0.0/8",
                target = "REJECT",
                enabled = true,
                noResolve = true
            )
        )
        val decoded = RuleExportCodec.decode(RuleExportCodec.encode(source)).getOrThrow()
        assertEquals(2, decoded.items.size)
        assertEquals(0, decoded.skipped)
        assertEquals(RuleKind.DOMAIN_SUFFIX, decoded.items[0].kind)
        assertEquals("example.com", decoded.items[0].value)
        assertEquals("DIRECT", decoded.items[0].target)
        assertEquals(false, decoded.items[0].enabled)
        assertEquals(RuleKind.IP_CIDR, decoded.items[1].kind)
        assertEquals(true, decoded.items[1].noResolve)
    }

    @Test
    fun decodeSkipsInvalidItemsAndReportsFailureForBadJson() {
        val raw = """
            {
              "rules": [
                {"kind":"DOMAIN","value":"ok.com","target":"DIRECT"},
                {"kind":"UNKNOWN","value":"bad.com","target":"DIRECT"},
                {"kind":"DOMAIN","value":" ","target":"DIRECT"},
                "not-an-object"
              ]
            }
        """.trimIndent()
        val decoded = RuleExportCodec.decode(raw).getOrThrow()
        assertEquals(listOf("ok.com"), decoded.items.map { it.value })
        assertEquals(3, decoded.skipped)

        assertTrue(RuleExportCodec.decode("not json").isFailure)
        assertTrue(RuleExportCodec.decode("{}").isFailure)
    }
}
