package com.mihomo.gateway.data.store

import com.mihomo.gateway.data.policy.BranchRefreshPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BranchSnapshotCodecTest {

    @Test
    fun roundTripKeepsAppliedNodesDefinitionsAndRefreshState() {
        val definition = mapOf(
            "name" to "__nodus_pool_sub_HK-01",
            "type" to "ss",
            "server" to "1.1.1.1",
            "port" to 443,
            "udp" to true,
            "alpn" to listOf("h2", "http/1.1")
        )
        val snapshot = BranchSnapshot(
            branchId = BranchIds.device("p1"),
            signature = "GLOBAL|expr|-|200|true",
            poolRevision = "rev1",
            primary = listOf(
                BranchNode(
                    key = "sub-1:HK-01",
                    alias = "__nodus_pool_sub_HK-01",
                    type = "ss",
                    sourceName = "HK-01",
                    subscriptionId = "sub-1",
                    subscriptionName = "备用",
                    displayName = "HK-01 · 备用",
                    definition = definition
                )
            ),
            fallback = listOf(BranchNode("sub-2:JP-01", "JP-01", "vmess", sourceName = "JP-01")),
            updatedAt = 100L,
            lastRefreshAt = 200L,
            cooldownUntil = 300L,
            consecutiveFailures = 1,
            refreshAttempts = 2,
            lastError = "刷新后仍无可用节点"
        )
        val decoded = BranchSnapshotCodec.decode(BranchSnapshotCodec.encode(listOf(snapshot)))
        assertEquals(listOf(snapshot), decoded)
        val def = decoded.single().primary.single().definition!!
        assertEquals(443, def["port"])
        assertEquals(true, def["udp"])
        assertEquals(listOf("h2", "http/1.1"), def["alpn"])
    }

    @Test
    fun definitionsCatalogRoundTripPreservesNestedFields() {
        val definitions = mapOf(
            "__nodus_pool_sub_HK-01" to mapOf(
                "server" to "1.1.1.1",
                "port" to 443L,
                "udp" to true,
                "alpn" to listOf("h2")
            )
        )
        val raw = BranchSnapshotCodec.encodeDefinitions(definitions)
        val decoded = BranchSnapshotCodec.decodeDefinitions(raw)
        assertEquals(definitions.keys, decoded.keys)
        assertEquals("1.1.1.1", decoded.values.first()["server"])
        assertEquals(listOf("h2"), decoded.values.first()["alpn"])
    }

    @Test
    fun invalidJsonAndBlankBranchIdAreIgnored() {
        assertTrue(BranchSnapshotCodec.decode("not-json").isEmpty())
        val raw = """[{"signature":"x"},{"branchId":"dev:p1","signature":"x","primary":[]}]"""
        assertEquals(listOf("dev:p1"), BranchSnapshotCodec.decode(raw).map { it.branchId })
    }

    @Test
    fun backoffEscalatesAndCaps() {
        assertEquals(60_000L, BranchRefreshPolicy.backoffMs(1))
        assertEquals(5 * 60_000L, BranchRefreshPolicy.backoffMs(2))
        assertEquals(15 * 60_000L, BranchRefreshPolicy.backoffMs(3))
        assertEquals(60 * 60_000L, BranchRefreshPolicy.backoffMs(4))
        assertEquals(60 * 60_000L, BranchRefreshPolicy.backoffMs(20))
        assertEquals(60_000L, BranchRefreshPolicy.backoffMs(0))
    }

    @Test
    fun templateAliasMigrationOnlyMovesNodesWithUnchangedDefinition() {
        val legacy = "__nodus_pool_sub_aaa_a1b2c3d4_HK-01"
        val storedDef = mapOf(
            "name" to legacy,
            "type" to "ss",
            "server" to "1.1.1.1",
            "port" to 443
        )
        val currentSame = mapOf(
            "name" to "HK-01",
            "type" to "ss",
            "server" to "1.1.1.1",
            "port" to 443
        )
        val currentChanged = mapOf(
            "name" to "HK-01",
            "type" to "ss",
            "server" to "2.2.2.2",
            "port" to 443
        )
        val sameNode = BranchNode(
            key = "sub:HK-01",
            alias = legacy,
            type = "ss",
            sourceName = "HK-01",
            definition = storedDef
        )
        val snapshots = listOf(
            BranchSnapshot(
                branchId = "dev:p1",
                signature = "s1",
                primary = listOf(sameNode)
            ),
            BranchSnapshot(
                branchId = "dev:p2",
                signature = "s2",
                fallback = listOf(sameNode.copy(key = "sub:HK-02", sourceName = "HK-02"))
            )
        )

        val same = migrateBranchSnapshotAliases(
            snapshots = snapshots,
            aliases = mapOf(legacy to "HK-01"),
            currentDefinitions = mapOf("HK-01" to currentSame),
            storedDefinitions = mapOf(legacy to storedDef)
        )
        assertEquals(2, same.migrated)
        assertEquals("HK-01", same.snapshots[0].primary.single().alias)
        assertEquals("HK-01", same.snapshots[1].fallback.single().alias)

        val changed = migrateBranchSnapshotAliases(
            snapshots = snapshots,
            aliases = mapOf(legacy to "HK-01"),
            currentDefinitions = mapOf("HK-01" to currentChanged),
            storedDefinitions = mapOf(legacy to storedDef)
        )
        assertEquals(0, changed.migrated)
        assertEquals(legacy, changed.snapshots[0].primary.single().alias)
    }
}
