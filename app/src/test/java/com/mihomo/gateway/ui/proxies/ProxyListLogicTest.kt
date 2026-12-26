package com.mihomo.gateway.ui.proxies

import com.mihomo.gateway.model.ProxyNode
import org.junit.Assert.assertEquals
import org.junit.Test

class ProxyListLogicTest {

    private fun node(name: String, delay: Int? = null, poolKey: String = "") =
        ProxyNode(name = name, type = "Vless", delay = delay, poolKey = poolKey)

    @Test
    fun `query filters by raw name case-insensitively`() {
        val members = listOf(node("HK-01"), node("jp-02"), node("HK-03"))
        val result = filterProxyMembers(
            members = members,
            query = "hk",
            sortMode = SortMode.Default,
            delays = emptyMap(),
            failed = emptySet(),
            hideUnavailable = false,
            favorites = emptySet(),
            favoritesFirst = false
        )
        assertEquals(listOf("HK-01", "HK-03"), result.map { it.name })
    }

    @Test
    fun `hideUnavailable removes failed and no-delay nodes`() {
        val members = listOf(
            node("A", delay = 100),
            node("B", delay = null),
            node("C", delay = 200),
            node("D", delay = 300)
        )
        val result = filterProxyMembers(
            members = members,
            query = "",
            sortMode = SortMode.Default,
            delays = mapOf("C" to 180),
            failed = setOf("D"),
            hideUnavailable = true,
            favorites = emptySet(),
            favoritesFirst = false
        )
        assertEquals(listOf("A", "C"), result.map { it.name })
    }

    @Test
    fun `delay sort uses live delay first then static delay and name`() {
        val members = listOf(
            node("C", delay = 20),
            node("A", delay = 200),
            node("B", delay = 200),
            node("D", delay = 400)
        )
        val result = filterProxyMembers(
            members = members,
            query = "",
            sortMode = SortMode.Delay,
            delays = mapOf("D" to 30),
            failed = emptySet(),
            hideUnavailable = false,
            favorites = emptySet(),
            favoritesFirst = false
        )
        assertEquals(listOf("C", "D", "A", "B"), result.map { it.name })
    }

    @Test
    fun `name sort lowercases and favorites stay pinned stably`() {
        val members = listOf(
            node("b", poolKey = "sub:b"),
            node("A", poolKey = "sub:a"),
            node("c", poolKey = "sub:c"),
            node("d", poolKey = "sub:d")
        )
        val favorites = setOf("sub:c", "sub:a")

        val nameSorted = filterProxyMembers(
            members = members,
            query = "",
            sortMode = SortMode.Name,
            delays = emptyMap(),
            failed = emptySet(),
            hideUnavailable = false,
            favorites = emptySet(),
            favoritesFirst = false
        )
        assertEquals(listOf("A", "b", "c", "d"), nameSorted.map { it.name })

        val pinned = filterProxyMembers(
            members = members,
            query = "",
            sortMode = SortMode.Name,
            delays = emptyMap(),
            failed = emptySet(),
            hideUnavailable = false,
            favorites = favorites,
            favoritesFirst = true
        )
        assertEquals(listOf("A", "c", "b", "d"), pinned.map { it.name })
    }

    @Test
    fun `group type labels cover known types and fallback raw type`() {
        assertEquals("手动", proxyGroupTypeLabel("Selector"))
        assertEquals("自动测速", proxyGroupTypeLabel("URLTest"))
        assertEquals("故障转移", proxyGroupTypeLabel("Fallback"))
        assertEquals("负载均衡", proxyGroupTypeLabel("load-balance"))
        assertEquals("链式", proxyGroupTypeLabel("Relay"))
        assertEquals("CustomType", proxyGroupTypeLabel("CustomType"))
    }
}
