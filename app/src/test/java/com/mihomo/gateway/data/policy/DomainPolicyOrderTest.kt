package com.mihomo.gateway.data.policy

import com.mihomo.gateway.model.DomainPolicy
import org.junit.Assert.assertEquals
import org.junit.Test

class DomainPolicyOrderTest {

    private fun policy(id: String, order: Int) = DomainPolicy(id = id, order = order)

    @Test
    fun `editing keeps position`() {
        val current = listOf(policy("a", 0), policy("b", 1), policy("c", 2))
        val merged = mergeDomainPolicies(current, policy("b", 1).copy(name = "edited"))
        assertEquals(listOf("a", "b", "c"), merged.map { it.id })
        assertEquals(listOf(0, 1, 2), merged.map { it.order })
        assertEquals("edited", merged[1].name)
    }

    @Test
    fun `new policy is appended`() {
        val current = listOf(policy("a", 0), policy("b", 1))
        val merged = mergeDomainPolicies(current, policy("new", 0))
        assertEquals(listOf("a", "b", "new"), merged.map { it.id })
        assertEquals(listOf(0, 1, 2), merged.map { it.order })
    }
}
