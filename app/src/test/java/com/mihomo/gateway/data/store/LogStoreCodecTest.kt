package com.mihomo.gateway.data.store

import com.mihomo.gateway.model.LogEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LogStoreCodecTest {

    @Test
    fun roundTripPreservesLogEntry() {
        val entry = LogEntry(level = "warning", payload = "dial example.com:443", time = 123L)
        val decoded = LogStore.decodeLine(LogStore.encodeLine(entry))
        assertEquals(entry, decoded)
    }

    @Test
    fun decodeRejectsMalformedOrBlankLines() {
        assertNull(LogStore.decodeLine("not-json"))
        assertNull(LogStore.decodeLine("""{"level":"info","payload":"  ","time":1}"""))
    }
}
