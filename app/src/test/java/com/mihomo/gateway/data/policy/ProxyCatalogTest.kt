package com.mihomo.gateway.data.policy

import com.mihomo.gateway.model.ProxyNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyCatalogTest {

    private val proxies = listOf(
        ProxyNode("PROXY", "Selector", isGroup = true),
        ProxyNode("__dev_x", "Selector", isGroup = true),
        ProxyNode("剩余流量：100GB", "Vless"),
        ProxyNode("HK-01", "Vless"),
        ProxyNode("US-01", "Vless")
    )

    @Test
    fun `group names exclude internal and info nodes`() {
        assertEquals(listOf("PROXY"), ProxyCatalog.groupNames(proxies))
    }

    @Test
    fun `target names include direct reject groups and nodes`() {
        assertEquals(
            listOf("DIRECT", "REJECT", "PROXY", "HK-01", "US-01"),
            ProxyCatalog.targetNames(proxies)
        )
    }

    @Test
    fun `node limit only applies to nodes`() {
        assertEquals(
            listOf("DIRECT", "REJECT", "PROXY", "HK-01"),
            ProxyCatalog.targetNames(proxies, nodeLimit = 1)
        )
    }

    @Test
    fun `internal and hidden targets are rejected`() {
        assertFalse(ProxyCatalog.isSelectableTarget("__dom_x"))
        assertFalse(ProxyCatalog.isSelectableTarget("PASS"))
        assertTrue(ProxyCatalog.isSelectableTarget("PROXY"))
    }
}
