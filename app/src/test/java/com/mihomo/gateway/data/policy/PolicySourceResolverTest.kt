package com.mihomo.gateway.data.policy

import com.mihomo.gateway.model.DevicePolicy
import com.mihomo.gateway.model.DeviceRoutingMode
import com.mihomo.gateway.model.DomainMatchKind
import com.mihomo.gateway.model.DomainPattern
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.matchesHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicySourceResolverTest {

    private fun device(
        mac: String,
        mode: DeviceRoutingMode,
        label: String = "",
        enabled: Boolean = true
    ) = DevicePolicy(id = "d-$mac", mac = mac, label = label, mode = mode, enabled = enabled)

    private fun domain(
        value: String,
        kind: DomainMatchKind = DomainMatchKind.SUFFIX,
        name: String = "",
        enabled: Boolean = true
    ) = DomainPolicy(
        id = "dom-$value",
        name = name,
        enabled = enabled,
        patterns = listOf(DomainPattern(kind, value))
    )

    @Test
    fun deviceDirectTakesPriorityOverDomainPolicy() {
        val source = PolicySourceResolver.resolve(
            host = "ads.example.com",
            mac = "AA:BB:CC:DD:EE:FF",
            devicePolicies = listOf(device("aa:bb:cc:dd:ee:ff", DeviceRoutingMode.DIRECT, "NAS")),
            domainPolicies = listOf(domain("example.com", name = "广告"))
        )
        assertEquals(PolicySourceKind.DEVICE_DIRECT, source.kind)
        assertEquals("设备直连 · NAS", source.label)
    }

    @Test
    fun deviceRulePolicyTakesPriorityOverDomainPolicy() {
        val source = PolicySourceResolver.resolve(
            host = "api.example.com",
            mac = "AA:BB:CC:DD:EE:FF",
            devicePolicies = listOf(device("AA:BB:CC:DD:EE:FF", DeviceRoutingMode.RULE, "手机")),
            domainPolicies = listOf(domain("example.com", name = "广告"))
        )
        assertEquals(PolicySourceKind.DEVICE_POLICY, source.kind)
        assertEquals("设备策略 · 手机", source.label)
    }

    @Test
    fun ordinaryDeviceMatchesEnabledDomainPolicy() {
        val policies = listOf(
            domain("example.com", name = "", enabled = false),
            domain("ads.test", kind = DomainMatchKind.SUFFIX, name = "广告拦截")
        )
        val matched = PolicySourceResolver.resolve(
            host = "cdn.ads.test",
            mac = "",
            devicePolicies = emptyList(),
            domainPolicies = policies
        )
        assertEquals(PolicySourceKind.DOMAIN_POLICY, matched.kind)
        assertEquals("域名策略 · 广告拦截", matched.label)

        val ordinary = PolicySourceResolver.resolve(
            host = "www.example.com",
            mac = "",
            devicePolicies = emptyList(),
            domainPolicies = policies
        )
        assertEquals(PolicySourceKind.ORDINARY, ordinary.kind)
        assertEquals("普通设备", ordinary.label)
    }

    @Test
    fun disabledDevicePolicyIsIgnored() {
        val source = PolicySourceResolver.resolve(
            host = "www.google.com",
            mac = "AA:BB:CC:DD:EE:FF",
            devicePolicies = listOf(device("aa:bb:cc:dd:ee:ff", DeviceRoutingMode.DIRECT, "NAS", enabled = false)),
            domainPolicies = emptyList()
        )
        assertEquals(PolicySourceKind.ORDINARY, source.kind)
        assertEquals("普通设备", source.label)
    }

    @Test
    fun matchesHostSupportsExactSuffixKeywordAndNormalization() {
        val suffix = domain(".example.com", DomainMatchKind.SUFFIX)
        assertTrue(suffix.matchesHost("api.example.com"))
        assertTrue(suffix.matchesHost("EXAMPLE.COM."))
        assertFalse(suffix.matchesHost("badexample.com"))
        assertFalse(suffix.matchesHost(""))

        val exact = domain("a.example.com", DomainMatchKind.DOMAIN)
        assertTrue(exact.matchesHost("A.Example.com "))
        assertFalse(exact.matchesHost("b.a.example.com"))

        val keyword = domain("track", DomainMatchKind.KEYWORD)
        assertTrue(keyword.matchesHost("metrics.tracker.net"))
        assertFalse(keyword.matchesHost("example.com"))

        assertFalse(domain("example.com", enabled = false).matchesHost("example.com"))
    }
}
