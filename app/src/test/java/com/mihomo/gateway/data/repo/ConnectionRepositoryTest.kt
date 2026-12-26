package com.mihomo.gateway.data.repo

import com.mihomo.gateway.core.ConnectionActivityTracker
import com.mihomo.gateway.data.api.MihomoApi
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionRepositoryTest {

    private class FakeApi : MihomoApi {
        var connectionsResult: Result<List<ConnectionInfo>> = Result.success(emptyList())
        val closed = mutableListOf<String>()
        var closedAll = false

        override suspend fun connections(): Result<List<ConnectionInfo>> = connectionsResult
        override suspend fun closeConnection(id: String): Result<Unit> {
            closed += id
            return Result.success(Unit)
        }
        override suspend fun closeAllConnections(): Result<Unit> {
            closedAll = true
            return Result.success(Unit)
        }
        override suspend fun version(): Result<VersionInfo> = TODO()
        override suspend fun configs(): Result<ConfigInfo> = TODO()
        override suspend fun proxies(): Result<List<ProxyNode>> = TODO()
        override suspend fun select(group: String, name: String): Result<Unit> = TODO()
        override suspend fun delay(name: String, timeoutMs: Int, url: String): Result<Int> = TODO()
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

    private fun connection(id: String, start: Long, inactiveBytes: Long = 0L): ConnectionInfo =
        ConnectionInfo(
            id = id,
            host = "example.com",
            sourceIP = "10.0.0.2",
            sourcePort = "5000",
            destinationIP = "93.184.216.34",
            network = "tcp",
            rule = "MATCH",
            rulePayload = "",
            chains = listOf("HK-01"),
            upload = inactiveBytes,
            download = 0L,
            start = start
        )

    @Test
    fun `current annotates activity and cleanup candidates use annotated snapshot`() = runBlocking {
        val api = FakeApi()
        val now = System.currentTimeMillis()
        api.connectionsResult = Result.success(
            listOf(
                connection("old", now - 700_000L),
                connection("active", now - 1_000L, inactiveBytes = 123L)
            )
        )
        val repository = ConnectionRepositoryImpl(api, ConnectionActivityTracker())

        val list = repository.current().getOrThrow()
        assertTrue(list.first { it.id == "old" }.inactive)
        assertFalse(list.first { it.id == "active" }.inactive)
        assertEquals(listOf("old"), repository.cleanCandidates(list).map { it.id })
        assertTrue(repository.autoCleanCandidates(list).isEmpty())
    }

    @Test
    fun `close and closeAll delegate to api`() = runBlocking {
        val api = FakeApi()
        val repository = ConnectionRepositoryImpl(api, ConnectionActivityTracker())
        repository.close("conn-1").getOrThrow()
        repository.closeAll().getOrThrow()
        assertEquals(listOf("conn-1"), api.closed)
        assertTrue(api.closedAll)
    }
}
