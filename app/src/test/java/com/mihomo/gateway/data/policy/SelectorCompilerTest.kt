package com.mihomo.gateway.data.policy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectorCompilerTest {

    @Test
    fun `auto strategy uses fallback root`() {
        val c = SelectorCompiler.compile(SelectorPlan("__dom_x", listOf("a"), listOf("b"), 0))
        assertEquals("__dom_x", c.target)
        assertEquals(listOf("__dom_x_p", "__dom_x_f", "__dom_x"), c.groups.map { it.name })
        assertEquals(PolicyGroupType.FALLBACK, c.groups.last().type)
    }

    @Test
    fun `latency strategy uses select root`() {
        val c = SelectorCompiler.compile(SelectorPlan("__dom_x", listOf("a"), listOf("b"), 150))
        assertEquals(PolicyGroupType.SELECT, c.groups.last().type)
    }

    @Test
    fun `single side targets leaf group`() {
        val primary = SelectorCompiler.compile(SelectorPlan("__dom_x", listOf("a"), emptyList()))
        assertEquals("__dom_x_p", primary.target)
        val fallback = SelectorCompiler.compile(SelectorPlan("__dom_x", emptyList(), listOf("b")))
        assertEquals("__dom_x_f", fallback.target)
    }

    @Test
    fun `empty plan has no target`() {
        val c = SelectorCompiler.compile(SelectorPlan("__dom_x", emptyList(), emptyList()))
        assertNull(c.target)
        assertTrue(c.groups.isEmpty())
    }

    @Test
    fun `duplicate nodes are removed`() {
        val c = SelectorCompiler.compile(SelectorPlan("__dom_x", listOf("a", "a"), emptyList()))
        assertEquals(1, c.groups[0].members.size)
    }
}
