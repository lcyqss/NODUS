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
}
