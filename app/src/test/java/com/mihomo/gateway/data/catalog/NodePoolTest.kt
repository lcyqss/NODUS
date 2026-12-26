package com.mihomo.gateway.data.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NodePoolTest {

    @Test
    fun parsesProxiesAndInlineProviderPayload() {
        val yaml = """
            proxies:
              - { name: HK-01, type: ss, server: 1.1.1.1, port: 443, cipher: aes-128-gcm, password: p }
              - { name: 剩余流量, type: ss, server: 1.1.1.1, port: 443, cipher: aes-128-gcm, password: p }
            proxy-providers:
              inline:
                type: inline
                payload:
                  - { name: JP-01, type: vmess, server: 2.2.2.2, port: 443, uuid: u }
        """.trimIndent()
        val parsed = NodePoolParser.parse(yaml)
        assertEquals(listOf("HK-01", "JP-01"), parsed.map { it.sourceName })
        assertEquals("ss", parsed[0].type)
        assertEquals("2.2.2.2", parsed[1].fields["server"])
    }

    @Test
    fun templateLocalKeepsOriginalNameAndOtherSubscriptionsAreNamespaced() {
        val template = NodePool.alias("sub-aaa", "HK-01", isTemplate = true, fingerprint = "a1b2c3d4")
        val other = NodePool.alias("sub-bbb", "HK-01", isTemplate = false, fingerprint = "a1b2c3d4")
        val changed = NodePool.alias("sub-aaa", "HK-01", isTemplate = true, fingerprint = "ffffffff")
        val legacy = NodePool.legacyAlias("sub-aaa", "HK-01", "a1b2c3d4")
        val legacyChanged = NodePool.legacyAlias("sub-aaa", "HK-01", "ffffffff")
        assertEquals("HK-01", template)
        assertEquals(template, changed)
        assertTrue(other.startsWith(NodePool.ALIAS_PREFIX))
        assertNotEquals(template, other)
        assertNotEquals(legacy, legacyChanged)
        assertFalse(NodePool.isManagedAlias(template))
        assertTrue(NodePool.isManagedAlias(other))
        assertTrue(NodePool.isManagedAlias(legacy))
        assertTrue(other.endsWith("HK-01"))
    }

    @Test
    fun legacyAliasResolvesToCanonicalTemplateNameAndDisplay() {
        val legacy = NodePool.legacyAlias("sub-aaa", "HK-01", "a1b2c3d4")
        val snapshot = NodePoolSnapshot(legacyAliases = mapOf(legacy to "HK-01"))
        assertEquals("HK-01", snapshot.canonicalName(legacy))
        assertEquals("HK-01", snapshot.canonicalName("HK-01"))

        val names = NodeDisplayNames.map(
            listOf(
                NodeInfo(
                    name = "HK-01",
                    type = "ss",
                    key = "sub-aaa:HK-01",
                    sourceName = "HK-01",
                    displayName = "HK-01",
                    frozenAlias = legacy
                )
            )
        )
        assertEquals("HK-01", NodeDisplayNames.resolve("HK-01", names))
        assertEquals("HK-01", NodeDisplayNames.resolve(legacy, names))
    }

    @Test
    fun stableKeyCombinesSubscriptionAndOriginalName() {
        assertEquals("sub-a:HK-01", NodePool.key("sub-a", "HK-01"))
        assertNotEquals(NodePool.key("sub-a", "HK-01"), NodePool.key("sub-b", "HK-01"))
    }

    @Test
    fun mergeDefinitionsKeepsInlineProviderNodesAndRemoteSidecar() {
        val local = NodePoolParser.parse(
            """
            proxies:
              - { name: LOCAL-01, type: ss, server: 1.1.1.1, port: 443, cipher: aes-128-gcm, password: p }
            proxy-providers:
              inline:
                type: inline
                payload:
                  - { name: INLINE-01, type: ss, server: 2.2.2.2, port: 443, cipher: aes-128-gcm, password: p }
            """.trimIndent()
        )
        val remote = NodePoolParser.parseProvider(
            """
            proxies:
              - { name: REMOTE-01, type: vmess, server: 3.3.3.3, port: 443, uuid: u }
            """.trimIndent()
        )
        val merged = NodePoolParser.mergeDefinitions(local, remote)
        assertEquals(listOf("LOCAL-01", "INLINE-01", "REMOTE-01"), merged.map { it.sourceName })
        assertTrue(merged.first { it.sourceName == "INLINE-01" }.fromProvider)
        assertTrue(merged.first { it.sourceName == "REMOTE-01" }.fromProvider)
    }

    @Test
    fun cacheFileNamesCoverYamlAndProviderSidecar() {
        val names = NodePool.cacheFileNames("sub-a")
        assertEquals(listOf("${com.mihomo.gateway.model.SubscriptionCodec.cacheId("sub-a")}.yaml",
            "${com.mihomo.gateway.model.SubscriptionCodec.cacheId("sub-a")}.providers.json"), names)
    }

    @Test
    fun fingerprintChangesWithNodeDefinition() {
        val base = mapOf("name" to "HK-01", "type" to "ss", "server" to "1.1.1.1", "port" to 443)
        val fp = NodePool.definitionFingerprint("ss", base)
        val changed = NodePool.definitionFingerprint("ss", base + ("server" to "2.2.2.2"))
        assertNotEquals(fp, changed)
        assertEquals(fp, NodePool.definitionFingerprint("ss", base.entries.reversed().associate { it.key to it.value }))
        assertTrue(NodePool.isManagedAlias(NodePool.alias("sub-a", "HK-01", fingerprint = fp)))
    }

    @Test
    fun providerNodesAreManagedEvenForTemplateSubscription() {
        val providerAlias = NodePool.alias(
            "sub-aaa",
            "HK-01",
            isTemplate = true,
            fromProvider = true,
            fingerprint = "deadbeef"
        )
        assertTrue(providerAlias.startsWith(NodePool.ALIAS_PREFIX))
        assertNotEquals("HK-01", providerAlias)
        assertTrue(providerAlias.contains("deadbeef"))
    }

    @Test
    fun providerCacheEntriesRoundTripAndDecodeDefinitions() {
        val hk = PoolProxyDefinition(
            "HK-01",
            "ss",
            mapOf("name" to "HK-01", "server" to "1.1.1.1", "port" to 443),
            fromProvider = true
        )
        val jp = PoolProxyDefinition(
            "JP-01",
            "vmess",
            mapOf("name" to "JP-01", "server" to "2.2.2.2", "uuid" to "u"),
            fromProvider = true
        )
        val entries = listOf(
            ProviderCacheEntry(
                "p1:aaaa", "p1", "aaaa", 100L, listOf(hk),
                etag = "\"etag-1\"", intervalSec = 1800, lastError = "HTTP 503"
            ),
            ProviderCacheEntry(
                "p2:bbbb", "p2", "bbbb", 200L, listOf(jp),
                lastModified = "Wed, 01 Jan 2026 00:00:00 GMT"
            )
        )
        val raw = ProviderCacheCodec.encodeEntries(entries)
        assertEquals(entries, ProviderCacheCodec.decodeEntries(raw))
        assertEquals(listOf("HK-01", "JP-01"), ProviderCacheCodec.decodeDefinitions(raw).map { it.sourceName })
        assertEquals(2, ProviderCacheCodec.decodeNodeCount(raw))
        // 旧版数组侧车仍可读取
        val legacy = PoolProxyCacheCodec.encode(listOf(hk))
        assertEquals(listOf("HK-01"), ProviderCacheCodec.decodeDefinitions(legacy).map { it.sourceName })
    }

    @Test
    fun providerSourcesIncludeNameAndStableKey() {
        val sources = NodePoolParser.providerSources(
            """
            proxy-providers:
              provider-a:
                type: http
                url: https://example.com/a.yaml
                interval: 1800
              provider-b:
                type: http
                url: https://example.com/b.yaml
            """.trimIndent()
        )
        assertEquals(listOf("provider-a", "provider-b"), sources.map { it.name })
        assertEquals(1800, sources[0].intervalSec)
        assertEquals(0, sources[1].intervalSec)
        assertEquals(sources.map { it.key }, NodePoolParser.providerSources(
            """
            proxy-providers:
              provider-a:
                type: http
                url: https://example.com/a.yaml
              provider-b:
                type: http
                url: https://example.com/b.yaml
            """.trimIndent()
        ).map { it.key })
    }

    @Test
    fun parsesRemoteProviderUrlsAndProviderPayload() {
        val subscription = """
            proxy-providers:
              remote:
                type: http
                url: https://example.com/provider.yaml
              local:
                type: inline
                payload:
                  - { name: HK-01, type: ss, server: 1.1.1.1, port: 443, cipher: aes-128-gcm, password: p }
        """.trimIndent()
        assertEquals(listOf("https://example.com/provider.yaml"), NodePoolParser.providerUrls(subscription))

        val provider = """
            proxies:
              - { name: SG-01, type: vmess, server: 2.2.2.2, port: 443, uuid: u, alpn: [h2, http/1.1] }
        """.trimIndent()
        val parsed = NodePoolParser.parseProvider(provider)
        assertEquals(listOf("SG-01"), parsed.map { it.sourceName })
        assertTrue(parsed.single().fromProvider)
        assertEquals(listOf("h2", "http/1.1"), parsed.single().fields["alpn"])

        val encoded = PoolProxyCacheCodec.encode(parsed)
        val decoded = PoolProxyCacheCodec.decode(encoded)
        assertEquals(parsed, decoded)
    }

    @Test
    fun providerNamesListsRemoteAndInlineDeclarationsOnly() {
        val subscription = """
            proxies:
              - { name: HK-01, type: ss, server: 1.1.1.1, port: 443, cipher: aes-128-gcm, password: p }
            proxy-providers:
              remote:
                type: http
                url: https://example.com/provider.yaml
              local:
                type: inline
                payload:
                  - { name: HK-02, type: ss, server: 2.2.2.2, port: 443, cipher: aes-128-gcm, password: p }
        """.trimIndent()
        assertEquals(setOf("remote", "local"), NodePoolParser.providerNames(subscription))
        assertTrue(NodePoolParser.providerNames("proxies: []").isEmpty())
    }
}
