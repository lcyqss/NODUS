package com.mihomo.gateway.ui.connections

import com.mihomo.gateway.model.ConnectionInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionAggregationTest {

    private fun conn(
        id: String,
        sourceIP: String = "10.0.0.2",
        sourcePort: String = "50000",
        chains: List<String> = listOf("HK-01", "自动选择", "主策略"),
        rule: String = "DomainSuffix",
        rulePayload: String = "example.com",
        upload: Long = 100,
        download: Long = 400,
        inactive: Boolean = false
    ) = ConnectionInfo(
        id = id,
        host = "example.com",
        sourceIP = sourceIP,
        sourcePort = sourcePort,
        destinationIP = "93.184.216.34",
        network = "tcp",
        rule = rule,
        rulePayload = rulePayload,
        chains = chains,
        upload = upload,
        download = download,
        start = 0L,
        inactive = inactive
    )

    @Test
    fun `aggregate merges same tuple and sums counts idle and traffic`() {
        val rows = aggregate(
            listOf(
                conn("1", upload = 100, download = 400, inactive = true),
                conn("2", upload = 50, download = 150, inactive = false)
            )
        )
        assertEquals(1, rows.size)
        val row = rows.single()
        assertEquals("10.0.0.2", row.clientIp)
        assertEquals("50000", row.clientPort)
        assertEquals("自动选择", row.group)
        assertEquals("HK-01", row.proxy)
        assertEquals("DomainSuffix: example.com", row.rule)
        assertEquals(2, row.count)
        assertEquals(1, row.idleCount)
        assertEquals(700L, row.traffic)
    }

    @Test
    fun `aggregate separates different chains and sorts by traffic`() {
        val rows = aggregate(
            listOf(
                conn("1", chains = listOf("HK-01", "自动选择"), upload = 10, download = 10),
                conn("2", chains = listOf("JP-01", "自动选择"), upload = 500, download = 500)
            )
        )
        assertEquals(2, rows.size)
        assertEquals("JP-01", rows.first().proxy)
        assertEquals(1000L, rows.first().traffic)
        assertEquals("HK-01", rows.last().proxy)
    }

    @Test
    fun `aggregate defaults empty chains and blank rule`() {
        val row = aggregate(
            listOf(conn("1", chains = emptyList(), rule = "", rulePayload = ""))
        ).single()
        assertEquals("DIRECT", row.group)
        assertEquals("DIRECT", row.proxy)
        assertEquals("Match", row.rule)
    }

    @Test
    fun `display formatters and labels`() {
        assertEquals("直连", groupLabel("DIRECT"))
        assertEquals("拦截", groupLabel("REJECT"))
        assertEquals("自动选择", groupLabel("自动选择"))
        assertEquals("512B", formatBytes(512))
        assertEquals("2.0KB", formatBytes(2048))
        assertEquals("2.0MB", formatBytes(2L * 1024 * 1024))
        assertEquals("45s", formatDuration(45_000))
        assertEquals("2m 5s", formatDuration(125_000))
        assertEquals("1h 1m", formatDuration(3_660_000))
        assertEquals("30s", formatIdle(30))
        assertEquals("5m", formatIdle(300))
        assertEquals("2h3m", formatIdle(2 * 3600 + 3 * 60))
        assertTrue(isValidMac("aa:bb:cc:dd:ee:ff"))
        assertFalse(isValidMac("aa-bb-cc-dd-ee-ff"))
    }
}
