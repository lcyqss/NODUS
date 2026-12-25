package com.mihomo.gateway.core

import org.junit.Assert.assertEquals
import org.junit.Test

class GatewayHealthStateTest {

    private fun healthyReport(hasGateway: Boolean) = HealthReport(
        dns = true,
        ports = true,
        proxy = true,
        ipv6 = true,
        tproxy = true,
        dnsDomains = true,
        rules = true,
        detail = "ok",
        hasGateway = hasGateway
    )

    @Test
    fun persistedHealthDistinguishesNotReadyFromError() {
        assertEquals(HealthLevel.UNKNOWN, healthLevel(0L, false, true))
        assertEquals(HealthLevel.NOT_READY, healthLevel(123L, true, false))
        assertEquals(HealthLevel.OK, healthLevel(123L, true, true))
        assertEquals(HealthLevel.ERROR, healthLevel(123L, false, false))
        assertEquals(HealthLevel.ERROR, healthLevel(123L, false, true))
    }

    @Test
    fun reportWithoutGatewayIsNotReadyOnlyWhenComponentsPass() {
        assertEquals(HealthLevel.NOT_READY, healthyReport(hasGateway = false).healthLevel())
        assertEquals(HealthLevel.OK, healthyReport(hasGateway = true).healthLevel())
        assertEquals(
            HealthLevel.ERROR,
            healthyReport(hasGateway = false).copy(dns = false).healthLevel()
        )
    }
}
