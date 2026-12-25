package com.mihomo.gateway.data.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthHistoryCodecTest {

    @Test
    fun roundTripPreservesHealthRecords() {
        val source = listOf(
            HealthHistoryRecord(100L, ok = true, hasGateway = false, detail = "未检测到网关接口"),
            HealthHistoryRecord(200L, ok = false, hasGateway = true, detail = "代理 204 检查失败")
        )
        assertEquals(source, HealthHistoryCodec.decode(HealthHistoryCodec.encode(source)))
    }

    @Test
    fun decodeIgnoresInvalidRecords() {
        val raw = """[{"time":1,"ok":true,"hasGateway":true,"detail":"ok"},{"ok":true},"bad"]"""
        val decoded = HealthHistoryCodec.decode(raw)
        assertEquals(1, decoded.size)
        assertTrue(decoded.first().ok)
        assertTrue(HealthHistoryCodec.decode("not-json").isEmpty())
    }
}
