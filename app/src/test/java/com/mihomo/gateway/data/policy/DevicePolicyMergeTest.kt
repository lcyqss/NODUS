package com.mihomo.gateway.data.policy

import com.mihomo.gateway.model.DevicePolicy
import com.mihomo.gateway.model.DeviceRoutingMode
import org.junit.Assert.assertEquals
import org.junit.Test

class DevicePolicyMergeTest {

    private fun policy(id: String, mac: String, label: String = id, mode: DeviceRoutingMode = DeviceRoutingMode.RULE) =
        DevicePolicy(id = id, mac = mac, label = label, mode = mode)

    @Test
    fun editingPolicyKeepsItsListPosition() {
        val a = policy("a", "AA:00:00:00:00:01")
        val b = policy("b", "AA:00:00:00:00:02")
        val c = policy("c", "AA:00:00:00:00:03")
        val editedA = a.copy(label = "A2")
        val result = mergeDevicePolicy(listOf(a, b, c), editedA)
        assertEquals(listOf("a", "b", "c"), result.map { it.id })
        assertEquals("A2", result.first().label)
    }

    @Test
    fun addingPolicyAppendsAndDedupesSameMac() {
        val a = policy("a", "AA:00:00:00:00:01")
        val b = policy("b", "AA:00:00:00:00:02")
        val c = policy("c", "AA:00:00:00:00:03")
        assertEquals(listOf("a", "b", "c"), mergeDevicePolicy(listOf(a, b), c).map { it.id })

        val replacement = policy("new", "aa:00:00:00:00:01", label = "替换")
        val merged = mergeDevicePolicy(listOf(a, b), replacement)
        assertEquals(listOf("new", "b"), merged.map { it.id })
        assertEquals("替换", merged.first().label)
    }

    @Test
    fun changingMacToExistingKeepsTargetSlotAndRemovesDuplicate() {
        val a = policy("a", "AA:00:00:00:00:01")
        val b = policy("b", "AA:00:00:00:00:02")
        val c = policy("c", "AA:00:00:00:00:03")
        val editedB = b.copy(mac = "AA:00:00:00:00:01")
        val result = mergeDevicePolicy(listOf(a, b, c), editedB)
        assertEquals(listOf("c", "b"), result.map { it.id })
        assertEquals("AA:00:00:00:00:01", result.last().mac)
    }
}
