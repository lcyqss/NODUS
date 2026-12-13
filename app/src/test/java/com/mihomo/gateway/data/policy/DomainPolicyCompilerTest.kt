package com.mihomo.gateway.data.policy

import com.mihomo.gateway.model.DomainMatchKind
import com.mihomo.gateway.model.DomainPattern
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.DomainTargetMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainPolicyCompilerTest {

    private val policy = DomainPolicy(
        id = "d1",
        patterns = listOf(DomainPattern(DomainMatchKind.SUFFIX, "emby.wtf")),
        mode = DomainTargetMode.SELECTOR,
        order = 0
    )

    @Test
    fun `selector mode emits primary fallback and root group`() {
        val c = DomainPolicyCompiler.compile(
            listOf(ResolvedDomainTarget(policy, "__dom_d1", listOf("a"), listOf("b")))
        )
        assertEquals(3, c.groups.size)
        assertTrue(c.groups[2].contains("type: fallback"))
        assertEquals(listOf("DOMAIN-SUFFIX,emby.wtf,__dom_d1"), c.rules)
    }

    @Test
    fun `latency cap uses select root group`() {
        val capped = policy.copy(maxDelayMs = 150)
        val c = DomainPolicyCompiler.compile(
            listOf(ResolvedDomainTarget(capped, "__dom_d1", listOf("a"), listOf("b")))
        )
        assertTrue(c.groups[2].contains("type: select"))
    }

    @Test
    fun `existing mode emits rules only`() {
        val existing = policy.copy(mode = DomainTargetMode.EXISTING, existingTarget = "PROXY")
        val c = DomainPolicyCompiler.compile(
            listOf(ResolvedDomainTarget(existing, "PROXY"))
        )
        assertTrue(c.groups.isEmpty())
        assertEquals(listOf("DOMAIN-SUFFIX,emby.wtf,PROXY"), c.rules)
    }

    @Test
    fun `empty selector members are skipped`() {
        val c = DomainPolicyCompiler.compile(
            listOf(ResolvedDomainTarget(policy, "__dom_d1"))
        )
        assertTrue(c.groups.isEmpty())
        assertTrue(c.rules.isEmpty())
    }
}
