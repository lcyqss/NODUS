package com.mihomo.gateway.data.catalog

import com.mihomo.gateway.model.ProviderInfo
import com.mihomo.gateway.model.ProxyNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateProviderFilterTest {

    private fun node(name: String, group: Boolean = false) = ProxyNode(name, if (group) "Selector" else "Vless", isGroup = group)

    private fun provider(name: String, vararg names: String) = ProviderInfo(
        name = name,
        type = "Vless",
        vehicleType = "HTTP",
        nodeCount = names.size,
        updatedAt = "",
        testUrl = "",
        proxyNames = names.toList()
    )

    @Test
    fun templateWithoutConfiguredProvidersHasNoProviderNodes() {
        val result = filterTemplateProviderProxies(
            live = listOf(node("DIRECT"), node("REJECT"), node("HK-01")),
            providers = listOf(provider("p1", "HK-02")),
            configuredProviders = emptySet(),
            knownNames = emptySet()
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun providerApiNamesAttributeOnlyConfiguredProviderNodes() {
        val live = listOf(
            node("HK-01"), // template local
            node("P1-A"), node("P1-B"), // provider p1
            node("OLD-PROVIDER-NODE"), // stale provider from previous template
            node("DIRECT"),
            node("GROUPS", group = true)
        )
        val result = filterTemplateProviderProxies(
            live = live,
            providers = listOf(
                provider("p1", "P1-A", "P1-B"),
                provider("old", "OLD-PROVIDER-NODE")
            ),
            configuredProviders = setOf("p1"),
            knownNames = setOf("HK-01")
        )
        assertEquals(listOf("P1-A", "P1-B"), result.map { it.name })
    }

    @Test
    fun staleProviderApiWithoutConfiguredNameReturnsEmpty() {
        val result = filterTemplateProviderProxies(
            live = listOf(node("OLD-A"), node("OLD-B")),
            providers = listOf(provider("old", "OLD-A", "OLD-B")),
            configuredProviders = setOf("new"),
            knownNames = emptySet()
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun fallbackFilterExcludesBuiltinsInfoAliasesAndKnownNames() {
        val live = listOf(
            node("DIRECT"),
            node("REJECT"),
            node("REJECT-DROP"),
            node("PASS"),
            node("COMPATIBLE"),
            node("GLOBAL"),
            node("RETURN"),
            node("剩余流量：100GB"),
            node("__nodus_pool_abcd1234_0001_HK-01"),
            node("__dev_x", group = true),
            node("HK-01"), // known template local node
            node("PROVIDER-01"),
            node("OLD-SUB-NODE") // 不在缓存中的历史节点，仅 Provider 接口失败时兜底
        )
        val result = filterTemplateProviderProxies(
            live = live,
            providers = null,
            configuredProviders = setOf("p1"),
            knownNames = setOf("HK-01")
        )
        assertEquals(listOf("PROVIDER-01", "OLD-SUB-NODE"), result.map { it.name })
    }
}
