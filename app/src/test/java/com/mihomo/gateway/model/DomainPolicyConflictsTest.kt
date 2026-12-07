package com.mihomo.gateway.model

import org.junit.Assert.assertTrue
import org.junit.Test

class DomainPolicyConflictsTest {

    private fun policy(id: String, vararg patterns: DomainPattern) = DomainPolicy(
        id = id,
        patterns = patterns.toList()
    )

    @Test
    fun `duplicate domain is reported`() {
        val list = listOf(
            policy("a", DomainPattern(DomainMatchKind.SUFFIX, "example.com")),
            policy("b", DomainPattern(DomainMatchKind.SUFFIX, "example.com"))
        )
        val conflicts = DomainPolicyConflicts.find(list)
        assertTrue(conflicts.any { it.contains("重复域名 example.com") })
    }

    @Test
    fun `suffix covers narrower domain`() {
        val list = listOf(
            policy("a", DomainPattern(DomainMatchKind.SUFFIX, "example.com")),
            policy("b", DomainPattern(DomainMatchKind.DOMAIN, "api.example.com"))
        )
        val conflicts = DomainPolicyConflicts.find(list)
        assertTrue(conflicts.any { it.contains("已覆盖") })
    }

    @Test
    fun `keyword overlap is reported`() {
        val list = listOf(
            policy("a", DomainPattern(DomainMatchKind.KEYWORD, "googlevideo")),
            policy("b", DomainPattern(DomainMatchKind.SUFFIX, "rr1.googlevideo.com"))
        )
        val conflicts = DomainPolicyConflicts.find(list)
        assertTrue(conflicts.any { it.contains("关键字") })
    }

    @Test
    fun `duplicate inside one policy is reported`() {
        val list = listOf(
            policy(
                "a",
                DomainPattern(DomainMatchKind.SUFFIX, "example.com"),
                DomainPattern(DomainMatchKind.SUFFIX, "example.com")
            )
        )
        val conflicts = DomainPolicyConflicts.find(list)
        assertTrue(conflicts.any { it.contains("同一策略内重复域名") })
    }

    @Test
    fun `disabled policies are ignored`() {
        val list = listOf(
            policy("a", DomainPattern(DomainMatchKind.SUFFIX, "example.com")),
            policy("b", DomainPattern(DomainMatchKind.SUFFIX, "example.com")).copy(enabled = false)
        )
        val conflicts = DomainPolicyConflicts.find(list)
        assertTrue(conflicts.isEmpty())
    }
}
