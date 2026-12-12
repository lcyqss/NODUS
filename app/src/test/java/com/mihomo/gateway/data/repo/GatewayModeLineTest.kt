package com.mihomo.gateway.data.repo

import org.junit.Assert.assertEquals
import org.junit.Test

class GatewayModeLineTest {

    @Test
    fun `replaces existing mode line`() {
        val text = "redir-port: 7892\nmode: rule\nallow-lan: true"
        assertEquals(
            "redir-port: 7892\nmode: global\nallow-lan: true",
            applyModeLine(text, "global")
        )
    }

    @Test
    fun `prepends mode when missing`() {
        val text = "redir-port: 7892\nallow-lan: true"
        assertEquals(
            "mode: direct\nredir-port: 7892\nallow-lan: true",
            applyModeLine(text, "direct")
        )
    }
}
