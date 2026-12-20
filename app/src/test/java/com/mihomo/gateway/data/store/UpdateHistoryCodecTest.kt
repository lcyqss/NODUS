package com.mihomo.gateway.data.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateHistoryCodecTest {

    @Test
    fun roundTripPreservesRecords() {
        val source = listOf(
            UpdateHistoryRecord(100L, "Geo", true, "手动更新", "v1.2.3"),
            UpdateHistoryRecord(200L, "内核", false, "检查更新", "网络超时")
        )
        val decoded = UpdateHistoryCodec.decode(UpdateHistoryCodec.encode(source))
        assertEquals(source, decoded)
    }

    @Test
    fun decodeIgnoresMalformedEntries() {
        val raw = """[{"time":1,"category":"Geo","success":true,"title":"ok"},{"foo":1},"bad"]"""
        val decoded = UpdateHistoryCodec.decode(raw)
        assertEquals(1, decoded.size)
        assertEquals("Geo", decoded.first().category)
        assertTrue(UpdateHistoryCodec.decode("not-json").isEmpty())
    }
}
