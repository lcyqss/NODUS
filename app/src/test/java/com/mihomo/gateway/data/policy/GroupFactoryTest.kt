package com.mihomo.gateway.data.policy

import org.junit.Assert.assertEquals
import org.junit.Test

class GroupFactoryTest {

    @Test
    fun `device primary and fallback produce three groups`() {
        val groups = GroupFactory.deviceGroups("__dev_x", listOf("a"), listOf("b"), 0)
        assertEquals(listOf("__dev_x_p", "__dev_x_f", "__dev_x"), groups.map { it.name })
        assertEquals(PolicyGroupType.FALLBACK, groups[2].type)
    }

    @Test
    fun `device single side does not create fallback group`() {
        val groups = GroupFactory.deviceGroups("__dev_x", listOf("a"), emptyList(), 0)
        assertEquals(listOf("__dev_x_p"), groups.map { it.name })
        assertEquals("__dev_x_p", GroupFactory.rootName("__dev_x", listOf("a"), emptyList()))
    }

    @Test
    fun `render escapes single quotes`() {
        val line = GroupFactory.render(
            PolicyGroup("g", PolicyGroupType.URL_TEST, listOf("a'b"))
        )
        assertEquals(
            "- { name: g, type: url-test, proxies: ['a''b'], " +
                "url: 'https://www.gstatic.com/generate_204', interval: 300 }",
            line
        )
    }

    @Test
    fun `domain fallback keeps fallback type`() {
        val line = GroupFactory.render(GroupFactory.domainFallback("__dom_x", listOf("a")))
        assertEquals("fallback", GroupFactory.domainFallback("__dom_x", listOf("a")).type.wire)
        assertEquals(true, line.contains("type: fallback"))
    }
}
