package com.mihomo.gateway.ui.subscription

import org.junit.Assert.assertEquals
import org.junit.Test

class SubscriptionFormatTest {

    @Test
    fun maskUrlHidesQueryToken() {
        assertEquals(
            "https://example.com/sub?…",
            maskUrl("https://example.com/sub?token=secret&flag=1")
        )
    }

    @Test
    fun maskUrlKeepsPlainUrl() {
        assertEquals("https://example.com/sub", maskUrl("  https://example.com/sub  "))
    }

    @Test
    fun maskUrlHandlesEmptyInput() {
        assertEquals("", maskUrl("   "))
    }
}
