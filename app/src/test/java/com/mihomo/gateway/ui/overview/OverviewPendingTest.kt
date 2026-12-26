package com.mihomo.gateway.ui.overview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverviewPendingTest {

    @Test
    fun `no pending items when everything is healthy`() {
        val items = buildOverviewPendingItems(
            healthWarning = false,
            notificationsGranted = true,
            batteryIgnored = true,
            appUpdateVersion = null,
            issues = emptyList()
        )
        assertTrue(items.isEmpty())
    }

    @Test
    fun `combines gateway setup issues and app update in stable order`() {
        val items = buildOverviewPendingItems(
            healthWarning = true,
            notificationsGranted = false,
            batteryIgnored = true,
            appUpdateVersion = "2.65.0",
            issues = listOf(
                OverviewIssue("r1", "规则有重复", "同一条规则出现两次", OverviewIssueTarget.RULES)
            )
        )
        assertEquals(listOf("gateway", "setup", "issue:r1", "app_update"), items.map { it.id })
        assertTrue(items[0].emphasis)
        assertEquals("设置", items[0].actionLabel)
        assertEquals("通知权限未开启", items[1].detail)
        assertFalse(items[1].emphasis)
        assertEquals(OverviewIssueTarget.RULES, items[2].target)
        assertTrue(items[2].emphasis)
        assertEquals("发现新版本 v2.65.0", items[3].title)
        assertEquals("查看", items[3].actionLabel)
    }

    @Test
    fun `multiple setup issues are joined`() {
        val items = buildOverviewPendingItems(
            healthWarning = false,
            notificationsGranted = false,
            batteryIgnored = false,
            appUpdateVersion = "",
            issues = emptyList()
        )
        assertEquals(1, items.size)
        assertEquals("setup", items.single().id)
        assertEquals("通知权限未开启、电池优化未加入白名单", items.single().detail)
        assertEquals(OverviewIssueTarget.SETTINGS, items.single().target)
    }
}
