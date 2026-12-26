package com.mihomo.gateway.data.repo

import com.mihomo.gateway.model.IpMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GatewayConfCodecTest {

    @Test
    fun `parses full gateway conf`() {
        val conf = GatewayConfCodec.parse(
            """
            IP_MODE=v6
            IFACE=wlan2
            BLOCK_IPV6=0
            IPV6_GATEWAY=1
            DIRECT_PRIVATE=1
            UDP_PROXY=1
            UDP_PROXY_ALL=1
            """.trimIndent()
        )!!
        assertEquals(IpMode.V6, conf.mode)
        assertEquals("wlan2", conf.iface)
        assertFalse(conf.blockIpv6)
        assertTrue(conf.ipv6Gateway)
        assertTrue(conf.directPrivateLan)
        assertTrue(conf.udpProxy)
        assertTrue(conf.udpProxyAll)
    }

    @Test
    fun `missing keys use safe defaults`() {
        val conf = GatewayConfCodec.parse("IP_MODE=unknown")!!
        assertEquals(IpMode.AUTO, conf.mode)
        assertEquals("", conf.iface)
        assertTrue(conf.blockIpv6)
        assertFalse(conf.ipv6Gateway)
        assertFalse(conf.directPrivateLan)
        assertFalse(conf.udpProxy)
        assertFalse(conf.udpProxyAll)
        assertNull(GatewayConfCodec.parse(""))
    }

    @Test
    fun `ip mode arg keeps supported values and falls back to auto`() {
        assertEquals("v6-only", GatewayConfCodec.ipModeArg("IP_MODE=v6-only"))
        assertEquals("dual", GatewayConfCodec.ipModeArg("IP_MODE=dual"))
        assertEquals("auto", GatewayConfCodec.ipModeArg(""))
        assertEquals("auto", GatewayConfCodec.ipModeArg("IP_MODE=weird"))
    }
}
