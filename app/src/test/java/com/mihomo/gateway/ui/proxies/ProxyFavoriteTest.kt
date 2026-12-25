package com.mihomo.gateway.ui.proxies

import com.mihomo.gateway.model.ProxyNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyFavoriteTest {

    @Test
    fun favoriteUsesStablePoolKeyButStillRecognizesLegacyAlias() {
        val node = ProxyNode(
            name = "__nodus_pool_abcd1234_9f8e7d6c_HK-01",
            type = "Vless",
            poolKey = "sub-1:HK-01"
        )
        assertEquals("sub-1:HK-01", proxyFavoriteKey(node))
        assertTrue(isFavoriteProxy(node, setOf("sub-1:HK-01")))
        assertTrue(isFavoriteProxy(node, setOf(node.name)))
        assertFalse(isFavoriteProxy(node, setOf("other:HK-01")))
    }

    @Test
    fun nodeWithoutPoolKeyFallsBackToAliasName() {
        val node = ProxyNode(name = "HK-01", type = "Vless")
        assertEquals("HK-01", proxyFavoriteKey(node))
        assertTrue(isFavoriteProxy(node, setOf("HK-01")))
    }
}
