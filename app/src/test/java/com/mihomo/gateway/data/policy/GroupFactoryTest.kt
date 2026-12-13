package com.mihomo.gateway.data.policy

import org.junit.Assert.assertEquals
import org.junit.Test

class GroupFactoryTest {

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
}
