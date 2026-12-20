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

    @Test
    fun `replaces or prepends tproxy port`() {
        val text = "redir-port: 7892\nmode: rule"
        assertEquals(
            "tproxy-port: 7895\nredir-port: 7892\nmode: rule",
            applyTproxyPortLine(text, 7895)
        )
        assertEquals(
            "tproxy-port: 7895\nmode: rule",
            applyTproxyPortLine("tproxy-port: 0\nmode: rule", 7895)
        )
    }
}
