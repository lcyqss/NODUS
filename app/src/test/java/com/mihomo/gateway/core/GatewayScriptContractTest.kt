package com.mihomo.gateway.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GatewayScriptContractTest {

    private fun script(name: String): String {
        val candidates = listOf(
            File("src/main/assets/scripts/$name"),
            File("app/src/main/assets/scripts/$name")
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("script not found: $name")
        return file.readText()
    }

    @Test
    fun ensureConfigMaintainsTproxyPortWhenUdpProxyEnabled() {
        val script = script("ensure_config.sh")
        assertTrue(script.contains("UDP_PROXY"))
        assertTrue(script.contains("IPV6_GATEWAY"))
        assertTrue(script.contains("tproxy-port"))
        assertTrue(script.contains("set_key tproxy-port \"7895\""))
    }

    @Test
    fun applyScriptSelfHealsTproxyAndUsesSafeFwmark() {
        val script = script("apply.sh")
        assertTrue(script.contains("tproxy-port:[[:space:]]*7895"))
        assertTrue(script.contains("IPV6_GATEWAY"))
        assertTrue(script.contains("ensure_config.sh"))
        assertTrue(script.contains("MARK=0x800000"))
        assertFalse(script.contains("--tproxy-mark 0x1/0x1"))
        assertTrue(script.contains("ip rule del fwmark 0x1/0x1"))
        assertTrue(script.contains("ip rule add fwmark \"\$MARK/\$MARK\""))
    }

    @Test
    fun stopAndCleanupRemoveBothLegacyAndCurrentFwmark() {
        listOf("stop.sh", "cleanup.sh").forEach { name ->
            val script = script(name)
            assertTrue("$name should clean legacy mark", script.contains("0x1/0x1"))
            assertTrue("$name should clean current mark", script.contains("0x800000"))
        }
    }
}
