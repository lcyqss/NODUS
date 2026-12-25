package com.mihomo.gateway.ui.components

import com.mihomo.gateway.data.store.BranchSnapshot
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyBranchStatusTest {

    @Test
    fun summaryShowsCooldownRemainingBeforeLastError() {
        val now = 1_000_000L
        val status = BranchSnapshot(
            branchId = "dev:p1",
            signature = "x",
            primary = emptyList(),
            fallback = emptyList(),
            cooldownUntil = now + 90_000L,
            lastError = "刷新后仍无可用节点"
        )
        val text = branchStatusSummary(status, now)
        assertTrue(text.contains("0/0"))
        assertTrue(text.contains("冷却中"))
        assertTrue(text.contains("2 分钟"))
        assertTrue(!text.contains("刷新后仍无可用节点"))
    }

    @Test
    fun summaryFallsBackToErrorThenLastRefreshTime() {
        val now = 2_000_000L
        val failed = BranchSnapshot("dev:p1", "x", lastError = "没有可用节点")
        assertTrue(branchStatusSummary(failed, now).contains("没有可用节点"))

        val refreshed = BranchSnapshot("dev:p1", "x", lastRefreshAt = now)
        assertTrue(branchStatusSummary(refreshed, now).contains("最近刷新"))
    }
}
