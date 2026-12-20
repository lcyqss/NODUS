package com.mihomo.gateway.data.policy

import com.mihomo.gateway.data.catalog.NodeInfo
import com.mihomo.gateway.model.DevicePolicy
import com.mihomo.gateway.model.DeviceRoutingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DevicePolicyCompilerTest {

    private fun plan(mode: DeviceRoutingMode) = PolicyRuntime(
        policy = DevicePolicy(id = "p1", mac = "AA:BB:CC:DD:EE:FF", mode = mode),
        ip = "10.0.0.2",
        primaryNodes = listOf(NodeInfo("a", "ss")),
        fallbackNodes = listOf(NodeInfo("b", "ss")),
        targetGroup = "__dev_p1",
        error = null
    )

    @Test
    fun `global mode emits groups and listeners without sub rules`() {
        val c = DevicePolicyCompiler.compile(listOf(plan(DeviceRoutingMode.GLOBAL)), listOf("MATCH,OLD"))
        assertEquals(listOf("__dev_p1_p", "__dev_p1_f", "__dev_p1"), c.groups.map { it.substringAfter("name: ").substringBefore(",") })
        assertEquals(2, c.listeners.size)
        assertTrue(c.listeners[0].contains("proxy: '__dev_p1'"))
        assertTrue(c.subRules.isEmpty())
        assertTrue(c.macPolicy.startsWith("aa:bb:cc:dd:ee:ff\tglobal\t7910\t7911"))
    }

    @Test
    fun `rule mode emits devrule and drops sub rule`() {
        val c = DevicePolicyCompiler.compile(
            listOf(plan(DeviceRoutingMode.RULE)),
            listOf("DOMAIN-SUFFIX,a.com,OLD", "SUB-RULE,(NETWORK,TCP),other", "MATCH,OLD")
        )
        assertEquals(1, c.subRules.size)
        assertEquals("devrule_p1", c.subRules[0].first)
        assertEquals(listOf("DOMAIN-SUFFIX,a.com,__dev_p1", "MATCH,__dev_p1"), c.subRules[0].second)
        assertTrue(c.listeners[0].contains("rule: 'devrule_p1'"))
    }

    @Test
    fun `rule mode rewrites logical rule targets only`() {
        val c = DevicePolicyCompiler.compile(
            listOf(plan(DeviceRoutingMode.RULE)),
            listOf(
                "AND,((DOMAIN,a.com),(NETWORK,TCP)),OLD",
                "NOT,((DOMAIN,b.com)),DIRECT",
                "OR,((DOMAIN,c.com),(IP-CIDR,1.1.1.1/32,no-resolve)),OLD,no-resolve"
            )
        )
        assertEquals(
            listOf(
                "AND,((DOMAIN,a.com),(NETWORK,TCP)),__dev_p1",
                "NOT,((DOMAIN,b.com)),DIRECT",
                "OR,((DOMAIN,c.com),(IP-CIDR,1.1.1.1/32,no-resolve)),__dev_p1,no-resolve"
            ),
            c.subRules[0].second
        )
    }
}
