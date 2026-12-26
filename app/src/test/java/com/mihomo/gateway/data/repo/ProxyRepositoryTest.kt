package com.mihomo.gateway.data.repo

import com.mihomo.gateway.data.api.MihomoApi
import com.mihomo.gateway.data.catalog.NodeCatalogRepository
import com.mihomo.gateway.data.catalog.NodeInfo
import com.mihomo.gateway.data.catalog.NodePoolSnapshot
import com.mihomo.gateway.model.ConfigInfo
import com.mihomo.gateway.model.ConnectionInfo
import com.mihomo.gateway.model.LogEntry
import com.mihomo.gateway.model.ProviderInfo
import com.mihomo.gateway.model.ProxyNode
import com.mihomo.gateway.model.RuleInfo
import com.mihomo.gateway.model.Traffic
import com.mihomo.gateway.model.VersionInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyRepositoryTest {

    private open class FakeApi : MihomoApi {
        var proxiesCalls = 0
        var nodes: List<ProxyNode> = emptyList()
        val selected = mutableListOf<Pair<String, String>>()

        override suspend fun proxies(): Result<List<ProxyNode>> {
            proxiesCalls++
            return Result.success(nodes)
        }

        override suspend fun select(group: String, name: String): Result<Unit> {
            selected += group to name
            return Result.success(Unit)
        }

        override suspend fun version(): Result<VersionInfo> = TODO()
        override suspend fun configs(): Result<ConfigInfo> = TODO()
        override suspend fun delay(name: String, timeoutMs: Int, url: String): Result<Int> = TODO()
        override suspend fun connections(): Result<List<ConnectionInfo>> = TODO()
        override suspend fun closeConnection(id: String): Result<Unit> = TODO()
        override suspend fun closeAllConnections(): Result<Unit> = TODO()
        override suspend fun rules(): Result<List<RuleInfo>> = TODO()
        override suspend fun providers(): Result<List<ProviderInfo>> = TODO()
        override suspend fun providerHealthCheck(name: String): Result<Unit> = TODO()
        override suspend fun dnsQuery(name: String, type: String): Result<List<String>> = TODO()
        override suspend fun groupDelay(group: String, timeoutMs: Int, url: String): Result<Map<String, Int>> = TODO()
        override suspend fun reloadConfigs(): Result<Unit> = TODO()
        override suspend fun setMode(mode: String): Result<Unit> = TODO()
        override suspend fun restartCore(): Result<Unit> = TODO()
        override suspend fun flushFakeIp(): Result<Unit> = TODO()
        override suspend fun flushDns(): Result<Unit> = TODO()
        override fun trafficFlow(): Flow<Traffic> = emptyFlow()
        override fun memoryFlow(): Flow<Long> = emptyFlow()
        override fun logFlow(level: String): Flow<LogEntry> = emptyFlow()
    }

    private class FakeCatalog(private val nodes: List<NodeInfo>) : NodeCatalogRepository {
        override suspend fun snapshot(): NodePoolSnapshot = NodePoolSnapshot(nodes = nodes)
    }

    @Test
    fun `snapshot enriches labels and resolves current node`() = runBlocking {
        val alias = "__nodus_pool_kitty_1234abcd_HK 01"
        val api = FakeApi().apply {
            nodes = listOf(
                ProxyNode("自动选择", "URLTest", isGroup = true, now = alias, all = listOf(alias)),
                ProxyNode("主策略", "Selector", isGroup = true, now = "自动选择", all = listOf("自动选择")),
                ProxyNode(alias, "Vless")
            )
        }
        val catalog = FakeCatalog(
            listOf(
                NodeInfo(
                    name = alias,
                    type = "vless",
                    key = "sub:HK 01",
                    subscriptionId = "sub",
                    sourceName = "HK 01",
                    subscriptionName = "kitty",
                    displayName = "HK 01 · kitty"
                )
            )
        )
        val repository = ProxyRepositoryImpl(api, catalog, ttlMs = 500L, clock = { 1000L })

        val snapshot = repository.snapshot().getOrThrow()
        assertEquals("HK 01 · kitty", snapshot.label(alias))
        assertEquals("HK 01", snapshot.sourceNames[alias])
        assertEquals("kitty", snapshot.sourceSubscriptions[alias])
        assertEquals("sub:HK 01", snapshot.poolKeys[alias])
        assertEquals("主策略", snapshot.currentNode().groupName)
        assertEquals(alias, snapshot.currentNode().nodeName)
        assertEquals(alias, snapshot.resolveNodeFromGroup("自动选择"))
    }

    @Test
    fun `snapshot cache expires and select invalidates`() = runBlocking {
        val api = FakeApi().apply { nodes = listOf(ProxyNode("HK 01", "Vless")) }
        var now = 1000L
        val repository = ProxyRepositoryImpl(api, FakeCatalog(emptyList()), ttlMs = 500L, clock = { now })

        repository.snapshot().getOrThrow()
        repository.snapshot().getOrThrow()
        assertEquals(1, api.proxiesCalls)

        now = 1501L
        repository.snapshot().getOrThrow()
        assertEquals(2, api.proxiesCalls)

        repository.select("G", "HK 01").getOrThrow()
        assertEquals(listOf("G" to "HK 01"), api.selected)
        repository.snapshot().getOrThrow()
        assertEquals(3, api.proxiesCalls)

        repository.snapshot(force = true).getOrThrow()
        assertEquals(4, api.proxiesCalls)
    }

    @Test
    fun `failed snapshot is not cached`() = runBlocking {
        val api = object : FakeApi() {}
        val failing = object : MihomoApi by api {
            override suspend fun proxies(): Result<List<ProxyNode>> =
                Result.failure(IllegalStateException("boom"))
        }
        val repository = ProxyRepositoryImpl(failing, FakeCatalog(emptyList()), ttlMs = 500L, clock = { 1000L })
        assertTrue(repository.snapshot().isFailure)
        assertTrue(repository.snapshot().isFailure)
    }
}
