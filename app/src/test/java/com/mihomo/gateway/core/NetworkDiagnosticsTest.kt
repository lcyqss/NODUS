package com.mihomo.gateway.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkDiagnosticsTest {

    @Test
    fun parsesSafeConfigFactsWithoutSecret() {
        val yaml = """
            # comment
            mixed-port: 7890
            redir-port: 7892
            tproxy-port: 7895
            external-controller: '127.0.0.1:9090'
            secret: super-secret-value
            bind-address: '*'
            mode: rule
            dns:
              enable: true
              listen: 0.0.0.0:1053
        """.trimIndent()
        val facts = NetworkDiagnosticsParser.configFacts(yaml)
        assertEquals("7890", facts["mixed-port"])
        assertEquals("7895", facts["tproxy-port"])
        assertEquals("127.0.0.1:9090", facts["external-controller"])
        assertEquals("*", facts["bind-address"])
        assertFalse(facts.containsKey("secret"))
        assertFalse(facts.containsKey("listen"))
    }

    @Test
    fun parsesGatewayConfAndPorts() {
        val conf = NetworkDiagnosticsParser.gatewayConf(
            """
            IP_MODE=auto
            UDP_PROXY=1
            UDP_PROXY_ALL=1
            IFACE='wlan2'
            """.trimIndent()
        )
        assertEquals("auto", conf["IP_MODE"])
        assertEquals("1", conf["UDP_PROXY"])
        assertEquals("wlan2", conf["IFACE"])

        val ss = """
            State  Recv-Q Send-Q Local Address:Port Peer Address:Port
            LISTEN 0      128    127.0.0.1:9090     0.0.0.0:*
            LISTEN 0      128    *:7895             *:*
            LISTEN 0      128    [::]:1053          [::]:*
        """.trimIndent()
        assertEquals(listOf(1053, 7895, 9090), NetworkDiagnosticsParser.listeningPorts(ss))
        assertEquals(
            mapOf(
                "MIHOMO_NAT" to 4,
                "MIHOMO_TPROXY4" to 9,
                "MIHOMO_FWD" to 12,
                "MIHOMO_NAT6" to 0,
                "MIHOMO_TPROXY6" to 0,
                "MIHOMO6_FWD" to 7
            ),
            NetworkDiagnosticsParser.ruleCounts("4\n9\n12\n0\n0\n7")
        )
    }

    @Test
    fun reportsMissingTproxyForUdpOrIpv6Gateway() {
        val base = NetworkDiagnostics(
            gatewayConf = mapOf("UDP_PROXY" to "1"),
            configPorts = mapOf(
                "redir-port" to "7892",
                "mixed-port" to "7890",
                "external-controller" to "127.0.0.1:9090"
            )
        )
        assertTrue(base.issues.any { it.contains("tproxy-port") })

        val ipv6 = base.copy(gatewayConf = mapOf("UDP_PROXY" to "0", "IPV6_GATEWAY" to "1"))
        assertTrue(ipv6.issues.any { it.contains("tproxy-port") })

        val ok = ipv6.copy(configPorts = ipv6.configPorts + ("tproxy-port" to "7895"))
        assertTrue(ok.issues.isEmpty())
    }

    @Test
    fun reportsConfigDriftAndOfflineConfiguredInterface() {
        val diagnostics = NetworkDiagnostics(
            gatewayInterface = "wlan2",
            links = listOf("lo", "rmnet_data0", "wlan1"),
            gatewayConf = mapOf("UDP_PROXY" to "0"),
            configPorts = mapOf(
                "redir-port" to "7893",
                "mixed-port" to "7890",
                "external-controller" to "0.0.0.0:9090"
            )
        )
        val issues = diagnostics.issues
        assertTrue(issues.any { it.contains("redir-port") && it.contains("7892") })
        assertTrue(issues.any { it.contains("external-controller") })
        assertTrue(issues.any { it.contains("wlan2") })
        assertFalse(diagnostics.render().contains("secret", ignoreCase = true))
    }
}
