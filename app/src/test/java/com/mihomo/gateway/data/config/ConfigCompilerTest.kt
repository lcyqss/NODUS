package com.mihomo.gateway.data.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigCompilerTest {

    private val base = """
        proxy-groups:
          - { name: PROXY, type: select, proxies: [a] }
        rules:
          - DOMAIN-SUFFIX,example.net,DIRECT
          - MATCH,PROXY
        proxies:
          - { name: a, type: ss, server: 1.1.1.1, port: 1, cipher: aes-128-gcm, password: x }
    """.trimIndent()

    private val sections = ManagedSections(
        customRuleLines = listOf("DOMAIN-SUFFIX,custom.example,PROXY"),
        deviceGroups = listOf("- { name: __dev_x, type: select, proxies: ['a'] }"),
        deviceSubRules = listOf("devrule_x" to listOf("DOMAIN-SUFFIX,dev.example,DIRECT")),
        deviceListeners = listOf(
            "- { name: 'dev4-x', type: redir, port: 7910, listen: 0.0.0.0, proxy: '__dev_x' }"
        ),
        domainGroups = listOf("- { name: __dom_x, type: fallback, proxies: ['a'] }"),
        domainRules = listOf("DOMAIN-SUFFIX,dom.example,__dom_x")
    )

    @Test
    fun `compile orders managed blocks deterministically`() {
        val compiled = ConfigCompiler.compile(base, sections)

        assertTrue(compiled.contains("__dev_x"))
        assertTrue(compiled.contains("devrule_x"))
        assertTrue(compiled.contains("domain_policy:"))
        assertTrue(compiled.contains("__dom_x"))
        assertTrue(compiled.contains("custom.example"))

        val domainRule = compiled.indexOf("SUB-RULE,(OR,((NETWORK,TCP),(NETWORK,UDP))),domain_policy")
        val custom = compiled.indexOf("# >>> custom rules")
        assertTrue(domainRule in 0 until custom)
    }

    @Test
    fun `compile is idempotent after stripping managed blocks`() {
        val once = ConfigCompiler.compile(base, sections)
        val twice = ConfigCompiler.compile(ConfigCompiler.stripManaged(once), sections)
        assertEquals(once.trimEnd(), twice.trimEnd())
    }

    @Test
    fun `strip removes all managed markers`() {
        val compiled = ConfigCompiler.compile(base, sections)
        val stripped = ConfigCompiler.stripManaged(compiled)
        assertTrue(!stripped.contains("domain policy"))
        assertTrue(!stripped.contains("device policy"))
        assertTrue(!stripped.contains("custom rules"))
        assertTrue(stripped.contains("MATCH,PROXY"))
    }
}
