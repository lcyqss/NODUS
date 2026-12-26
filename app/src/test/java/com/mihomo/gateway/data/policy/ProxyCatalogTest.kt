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

    @Test
    fun `primary group prefers top-level selector over nested auto group`() {
        val chain = listOf(
            ProxyNode("自动选择", "URLTest", isGroup = true, now = "HK-01", all = listOf("HK-01")),
            ProxyNode("故障转移", "Fallback", isGroup = true, now = "HK-01", all = listOf("HK-01")),
            ProxyNode("示例订阅", "Selector", isGroup = true, now = "自动选择", all = listOf("自动选择", "故障转移", "HK-01")),
            ProxyNode("HK-01", "Vless")
        )
        assertEquals("示例订阅", ProxyCatalog.primaryGroupName(chain))

        // 没有任何组时返回 null；只有嵌套组时回退到「自动选择」
        assertEquals(null, ProxyCatalog.primaryGroupName(listOf(ProxyNode("HK-01", "Vless"))))
        assertEquals(
            "自动选择",
            ProxyCatalog.primaryGroupName(
                listOf(
                    ProxyNode("自动选择", "URLTest", isGroup = true, now = "HK-01", all = listOf("HK-01")),
                    ProxyNode("故障转移", "Fallback", isGroup = true, now = "HK-01", all = listOf("HK-01"))
                )
            )
        )
    }

    @Test
    fun `builtin targets are recognized case-insensitively`() {
        assertTrue(ProxyCatalog.isBuiltinTarget("direct"))
        assertTrue(ProxyCatalog.isBuiltinTarget("REJECT"))
        assertTrue(ProxyCatalog.isBuiltinTarget("GLOBAL"))
        assertTrue(ProxyCatalog.isBuiltinTarget("Compatible"))
        assertFalse(ProxyCatalog.isBuiltinTarget("HK-01"))
    }

    @Test
    fun `current node resolver follows nested groups and skips info nodes`() {
        val nodes = listOf(
            ProxyNode("剩余流量：100GB", "Vless"),
            ProxyNode("自动选择", "URLTest", isGroup = true, now = "HK-01", all = listOf("剩余流量：100GB", "HK-01")),
            ProxyNode("故障转移", "Fallback", isGroup = true, now = "剩余流量：100GB", all = listOf("剩余流量：100GB", "HK-01")),
            ProxyNode("主策略", "Selector", isGroup = true, now = "自动选择", all = listOf("自动选择", "故障转移", "HK-01")),
            ProxyNode("HK-01", "Vless")
        )
        val resolved = ProxyCatalog.resolveCurrentNode(nodes)
        assertEquals("主策略", resolved.groupName)
        assertEquals("HK-01", resolved.nodeName)
    }

    @Test
    fun `resolve node from specific group follows chain`() {
        val nodes = listOf(
            ProxyNode("__dom_x_p", "URLTest", isGroup = true, now = "JP-01", all = listOf("JP-01")),
            ProxyNode("__dom_x", "Fallback", isGroup = true, now = "__dom_x_p", all = listOf("__dom_x_p")),
            ProxyNode("JP-01", "Vless"),
            ProxyNode("剩余流量：100GB", "Vless")
        )
        assertEquals("JP-01", ProxyCatalog.resolveNodeFromGroup(nodes, "__dom_x"))
        assertEquals("JP-01", ProxyCatalog.resolveNodeFromGroup(nodes, "__dom_x_p"))
        assertEquals("JP-01", ProxyCatalog.resolveNodeFromGroup(nodes, "JP-01"))
        assertEquals(null, ProxyCatalog.resolveNodeFromGroup(nodes, "剩余流量：100GB"))
        assertEquals(null, ProxyCatalog.resolveNodeFromGroup(nodes, "missing"))
    }

    @Test
    fun `current node resolver ignores internal device and domain groups`() {
        val nodes = listOf(
            ProxyNode("__dev_x", "Selector", isGroup = true, now = "HK-01", all = listOf("HK-01")),
            ProxyNode("__dom_y", "URLTest", isGroup = true, now = "HK-01", all = listOf("HK-01")),
            ProxyNode("主策略", "Selector", isGroup = true, now = "HK-01", all = listOf("HK-01")),
            ProxyNode("HK-01", "Vless")
        )
        assertEquals("主策略", ProxyCatalog.resolveCurrentNode(nodes).groupName)
        assertTrue(ProxyCatalog.resolveCurrentNode(listOf(ProxyNode("HK-01", "Vless"))).nodeName == null)
    }
}
