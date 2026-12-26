package com.mihomo.gateway.data.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `compile orders domain before custom and keeps subscription rules`() {
        val compiled = ConfigCompiler.compile(base, sections)
        assertTrue(compiled.contains("__dev_x"))
        assertTrue(compiled.contains("devrule_x"))
        assertFalse(compiled.contains("domain_policy"))
        assertFalse(compiled.contains("SUB-RULE"))
        assertTrue(compiled.contains("__dom_x"))

        val domainRule = compiled.indexOf("DOMAIN-SUFFIX,dom.example")
        val custom = compiled.indexOf("DOMAIN-SUFFIX,custom.example")
        val subscription = compiled.indexOf("DOMAIN-SUFFIX,example.net")
        assertTrue(domainRule in 0 until custom)
        assertTrue(custom in 0 until subscription)
        assertFalse(compiled.contains("# >>> custom rules"))
    }

    @Test
    fun `snapshot removes previous custom rules`() {
        val once = ConfigCompiler.compile(base, sections)
        val next = sections.copy(customRuleLines = listOf("DOMAIN-SUFFIX,new.example,DIRECT"))
        val twice = ConfigCompiler.compile(once, next, previousCustomRules = sections.customRuleLines)
        assertFalse(twice.contains("custom.example"))
        assertTrue(twice.contains("new.example"))
    }

    @Test
    fun `legacy sub rule config is migrated out`() {
        val legacy = """
            proxy-groups:
              - { name: PROXY, type: select, proxies: [a] }
            rules:
              - SUB-RULE,(OR,((NETWORK,TCP),(NETWORK,UDP))),domain_policy
              - DOMAIN-SUFFIX,example.net,DIRECT
              - MATCH,PROXY
            sub-rules:
              domain_policy:
                - DOMAIN-SUFFIX,old.example,DIRECT
            proxies:
              - { name: a, type: ss, server: 1.1.1.1, port: 1, cipher: aes-128-gcm, password: x }
        """.trimIndent()
        val compiled = ConfigCompiler.compile(legacy, sections)
        assertFalse(compiled.contains("SUB-RULE"))
        assertFalse(compiled.contains("domain_policy"))
        assertFalse(compiled.contains("old.example"))
        assertTrue(compiled.contains("DOMAIN-SUFFIX,dom.example,__dom_x"))
    }

    @Test
    fun `compile is idempotent with same snapshot`() {
        val once = ConfigCompiler.compile(base, sections)
        val twice = ConfigCompiler.compile(once, sections, previousCustomRules = sections.customRuleLines, previousDomainRules = sections.domainRules)
        assertEquals(once.trimEnd(), twice.trimEnd())
    }

    @Test
    fun `identical subscription rule is not removed with managed snapshot`() {
        val baseWithSame = """
            proxies:
              - { name: a, type: ss, server: 1.1.1.1, port: 1, cipher: aes-128-gcm, password: x }
            rules:
              - DOMAIN-SUFFIX,example.com,DIRECT
              - MATCH,DIRECT
        """.trimIndent()
        val line = "DOMAIN-SUFFIX,example.com,DIRECT"
        val custom = ManagedSections(customRuleLines = listOf(line))
        val regex = Regex("DOMAIN-SUFFIX,example\\.com,DIRECT")

        val once = ConfigCompiler.compile(baseWithSame, custom)
        assertEquals(2, regex.findAll(once).count())

        val twice = ConfigCompiler.compile(
            once,
            custom,
            previousCustomRules = listOf(line)
        )
        assertEquals(2, regex.findAll(twice).count())

        val removed = ConfigCompiler.compile(
            twice,
            ManagedSections(),
            previousCustomRules = listOf(line)
        )
        assertEquals(1, regex.findAll(removed).count())
    }

    @Test
    fun `invalid yaml fails loudly instead of returning unchanged config`() {
        val bad = "proxies:\n  - { name: a, type: ss\nrules:\n  - MATCH,DIRECT"
        val error = runCatching { ConfigCompiler.compile(bad, ManagedSections()) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error!!.message!!.contains("YAML"))
    }

    @Test
    fun `yaml 1_2 keeps on off yes no as strings`() {
        val raw = """
            proxies:
              - { name: on, type: ss, server: 1.1.1.1, port: 1, cipher: aes-128-gcm, password: off }
            rules:
              - MATCH,DIRECT
        """.trimIndent()
        val out = ConfigCompiler.compile(raw, ManagedSections())
        assertTrue(out.contains("on"))
        assertTrue(out.contains("off"))
        assertFalse(out.contains("name: true"))
        assertFalse(out.contains("password: false"))
    }

    @Test
    fun `extra pool proxies are injected and replaced on recompile`() {
        val pooled = mapOf(
            "name" to "__nodus_pool_other_HK-01",
            "type" to "ss",
            "server" to "2.2.2.2",
            "port" to 443,
            "cipher" to "aes-128-gcm",
            "password" to "p"
        )
        val once = ConfigCompiler.compile(base, ManagedSections(), extraProxies = listOf(pooled))
        assertTrue(once.contains("__nodus_pool_other_HK-01"))
        assertTrue(once.contains("name: a"))

        val replacement = pooled + ("name" to "__nodus_pool_other_JP-01")
        val twice = ConfigCompiler.compile(once, ManagedSections(), extraProxies = listOf(replacement))
        assertFalse(twice.contains("__nodus_pool_other_HK-01"))
        assertTrue(twice.contains("__nodus_pool_other_JP-01"))
        assertTrue(twice.contains("name: a"))
    }

    @Test
    fun `ordinary strategy groups get pool nodes and stale aliases are removed`() {
        val baseWithGroups = """
            proxy-groups:
              - { name: PROXY, type: select, proxies: [AUTO, a] }
              - { name: AUTO, type: url-test, proxies: [a] }
              - { name: FB, type: fallback, proxies: [a] }
              - { name: GROUPONLY, type: fallback, proxies: [AUTO] }
            rules:
              - MATCH,PROXY
            proxies:
              - { name: a, type: ss, server: 1.1.1.1, port: 1, cipher: aes-128-gcm, password: x }
        """.trimIndent()
        val alias = "__nodus_pool_other_HK-01"
        val augmented = ConfigCompiler.compile(
            baseWithGroups,
            ManagedSections(),
            poolAliasNames = listOf(alias)
        )
        val autoSection = augmented.substringAfter("name: AUTO").substringBefore("- { name: FB")
        val fbSection = augmented.substringAfter("name: FB").substringBefore("- { name: GROUPONLY")
        val selectSection = augmented.substringAfter("name: PROXY").substringBefore("name: AUTO")
        val groupOnlySection = augmented.substringAfter("name: GROUPONLY").substringBefore("rules:")
        assertTrue(autoSection.contains(alias))
        assertTrue(fbSection.contains(alias))
        assertTrue(selectSection.contains(alias))
        assertFalse(groupOnlySection.contains(alias))

        val cleaned = ConfigCompiler.compile(augmented, ManagedSections(), poolAliasNames = emptyList())
        assertFalse(cleaned.contains(alias))
    }

    @Test
    fun `info nodes are stripped from template proxies and strategy groups`() {
        val raw = """
            proxy-groups:
              - { name: PROXY, type: select, proxies: [AUTO, 剩余流量：423.03 GB, HK-01] }
              - { name: AUTO, type: url-test, proxies: [剩余流量：423.03 GB, HK-01, 套餐到期：2027-03-07] }
              - { name: FB, type: fallback, proxies: [套餐到期：2027-03-07, HK-01] }
            rules:
              - MATCH,PROXY
            proxies:
              - { name: 剩余流量：423.03 GB, type: vless, server: 1.1.1.1, port: 443, uuid: x }
              - { name: 套餐到期：2027-03-07, type: vless, server: 1.1.1.1, port: 443, uuid: x }
              - { name: HK-01, type: ss, server: 1.1.1.1, port: 1, cipher: aes-128-gcm, password: x }
        """.trimIndent()
        val compiled = ConfigCompiler.compile(raw, ManagedSections())
        assertFalse(compiled.contains("剩余流量"))
        assertFalse(compiled.contains("套餐到期"))
        assertTrue(compiled.contains("HK-01"))
        assertTrue(compiled.contains("AUTO"))
        assertEquals(1, Regex("name: HK-01").findAll(compiled).count())

        val twice = ConfigCompiler.compile(compiled, ManagedSections())
        assertEquals(compiled.trimEnd(), twice.trimEnd())
    }

    @Test
    fun `previously injected original-name snapshot proxy can be removed and kept original wins`() {
        val archivedOld = mapOf(
            "name" to "OLD-NODE",
            "type" to "ss",
            "server" to "3.3.3.3",
            "port" to 443,
            "cipher" to "aes-128-gcm",
            "password" to "p"
        )
        val first = ConfigCompiler.compile(base, ManagedSections(), extraProxies = listOf(archivedOld))
        assertTrue(first.contains("OLD-NODE"))

        val duplicateBase = mapOf(
            "name" to "a",
            "type" to "ss",
            "server" to "9.9.9.9",
            "port" to 443,
            "cipher" to "aes-128-gcm",
            "password" to "p"
        )
        val second = ConfigCompiler.compile(
            first,
            ManagedSections(),
            extraProxies = listOf(archivedOld, duplicateBase),
            removeProxyNames = setOf("OLD-NODE")
        )
        assertTrue(second.contains("OLD-NODE"))
        assertEquals(1, Regex("name: a\\b").findAll(second).count())
    }
}
