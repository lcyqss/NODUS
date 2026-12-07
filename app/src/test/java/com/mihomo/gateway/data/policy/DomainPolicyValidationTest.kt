package com.mihomo.gateway.data.policy

import com.mihomo.gateway.model.DomainMatchKind
import com.mihomo.gateway.model.DomainPattern
import com.mihomo.gateway.model.DomainPolicy
import com.mihomo.gateway.model.DomainTargetMode
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DomainPolicyValidationTest {

    private fun policy(
        pattern: String = "example.com",
        target: String = "DIRECT",
        mode: DomainTargetMode = DomainTargetMode.EXISTING
    ) = DomainPolicy(
        id = "x",
        patterns = listOf(DomainPattern(DomainMatchKind.SUFFIX, pattern)),
        existingTarget = target,
        mode = mode
    )

    @Test
    fun `valid policy passes`() {
        assertNull(validateDomainPolicy(policy()))
    }

    @Test
    fun `empty pattern list fails`() {
        assertNotNull(validateDomainPolicy(policy().copy(patterns = emptyList())))
    }

    @Test
    fun `space comma wildcard and path fail`() {
        assertNotNull(validateDomainPolicy(policy(pattern = "bad domain")))
        assertNotNull(validateDomainPolicy(policy(pattern = "bad,domain")))
        assertNotNull(validateDomainPolicy(policy(pattern = "*.example.com")))
        assertNotNull(validateDomainPolicy(policy(pattern = "https://example.com/x")))
    }

    @Test
    fun `blank target fails in existing mode`() {
        assertNotNull(validateDomainPolicy(policy(target = " ")))
    }

    @Test
    fun `hidden mihomo target fails`() {
        assertNotNull(validateDomainPolicy(policy(target = "PASS")))
        assertNotNull(validateDomainPolicy(policy(target = "__dom_x")))
    }

    @Test
    fun `selector mode does not require existing target`() {
        val selector = policy(target = "", mode = DomainTargetMode.SELECTOR)
        assertNull(validateDomainPolicy(selector))
    }
}
