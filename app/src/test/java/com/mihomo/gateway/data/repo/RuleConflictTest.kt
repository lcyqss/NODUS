package com.mihomo.gateway.data.repo

import com.mihomo.gateway.model.CustomRule
import com.mihomo.gateway.model.RuleInfo
import com.mihomo.gateway.model.RuleKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleConflictTest {

    private fun custom(id: String, kind: RuleKind, value: String, target: String = "DIRECT") =
        CustomRule(id = id, kind = kind, value = value, target = target)

    @Test
    fun appliedCustomCopyIsNotCountedAsConflict() {
        val finalRules = listOf(
            RuleInfo("DomainSuffix", "video.example.com", "DIRECT"), // 自定义
            RuleInfo("DomainSuffix", "video.example.com", "DIRECT"), // 订阅
            RuleInfo("DomainSuffix", "example.com", "DIRECT") // 自定义
        )
        val applied = listOf(
            "DOMAIN-SUFFIX,example.com,DIRECT",
            "DOMAIN-SUFFIX,video.example.com,DIRECT"
        )
        val rules = listOf(
            custom("r1", RuleKind.DOMAIN_SUFFIX, "example.com"),
            custom("r2", RuleKind.DOMAIN_SUFFIX, "video.example.com")
        )
        val details = computeRuleConflicts(finalRules, applied, rules)
        assertEquals(setOf("DOMAINSUFFIX|video.example.com"), details.keys)
        assertTrue(details.values.single().contains("DOMAIN-SUFFIX,video.example.com"))
    }

    @Test
    fun unappliedCustomRuleStillDetectsSubscriptionDuplicate() {
        val finalRules = listOf(RuleInfo("DomainSuffix", "video.example.com", "DIRECT"))
        val rules = listOf(custom("r2", RuleKind.DOMAIN_SUFFIX, "video.example.com"))
        val details = computeRuleConflicts(finalRules, emptyList(), rules)
        assertEquals(setOf("DOMAINSUFFIX|video.example.com"), details.keys)
    }

    @Test
    fun ruleAbsentFromFinalRulesIsNotConflict() {
        val finalRules = listOf(RuleInfo("DomainSuffix", "example.com", "PROXY"))
        val applied = listOf("DOMAIN-SUFFIX,example.com,PROXY")
        val rules = listOf(custom("r1", RuleKind.DOMAIN_SUFFIX, "example.com", "PROXY"))
        assertTrue(computeRuleConflicts(finalRules, applied, rules).isEmpty())
    }
}
