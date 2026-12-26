package com.mihomo.gateway.ui.subscription

import com.mihomo.gateway.model.ProviderMeta
import com.mihomo.gateway.model.SubscriptionContribution
import com.mihomo.gateway.model.SubscriptionProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionFormatTest {

    @Test
    fun maskUrlHidesQueryToken() {
        assertEquals(
            "https://example.com/sub?…",
            maskUrl("https://example.com/sub?token=secret&flag=1")
        )
    }

    @Test
    fun maskUrlKeepsPlainUrl() {
        assertEquals("https://example.com/sub", maskUrl("  https://example.com/sub  "))
    }

    @Test
    fun maskUrlHandlesEmptyInput() {
        assertEquals("", maskUrl("   "))
    }

    @Test
    fun formatCacheBytesScalesUnits() {
        assertEquals("512B", formatCacheBytes(512))
        assertTrue(formatCacheBytes(1536).endsWith("KB"))
        assertTrue(formatCacheBytes(5 * 1024 * 1024L).endsWith("MB"))
    }

    @Test
    fun providerIntervalLabelRoundsMinutesUp() {
        assertEquals("1 小时", providerIntervalLabel(3600))
        assertEquals("2 分钟", providerIntervalLabel(90))
        assertEquals("45 秒", providerIntervalLabel(45))
    }

    @Test
    fun providerSubtitleIncludesStatsAndMasksToken() {
        val subtitle = providerSubtitle(
            ProviderMeta(
                name = "p1",
                type = "http",
                url = "https://example.com/provider.yaml?token=secret",
                nodeCount = 12,
                intervalSec = 1800,
                cacheBytes = 2048,
                error = "x".repeat(60)
            )
        )
        assertTrue(subtitle.contains("http"))
        assertTrue(subtitle.contains("12 节点"))
        assertTrue(subtitle.contains("每 30 分钟"))
        assertTrue(subtitle.contains("缓存"))
        assertTrue(subtitle.contains("https://example.com/provider.yaml?…"))
        assertFalse(subtitle.contains("secret"))
        assertTrue(subtitle.contains("错误：" + "x".repeat(40)))
    }

    @Test
    fun providerSubtitleStillShowsUnknownNodeCount() {
        val subtitle = providerSubtitle(ProviderMeta(name = "p1", type = "inline", nodeCount = -1))
        assertEquals("inline", subtitle)
    }

    @Test
    fun customIntervalHelpersClampAndSnap() {
        assertEquals(10, customIntervalStart(0))
        assertEquals(10, customIntervalStart(9))
        assertEquals(20, customIntervalStart(29))
        assertEquals(60, customIntervalStart(60))
        assertEquals(10, adjustCustomInterval(10, -10))
        assertEquals(1440, adjustCustomInterval(1435, 10))
        assertEquals(10, snapCustomInterval(0f))
        assertEquals(120, snapCustomInterval(116f))
        assertEquals(1440, snapCustomInterval(2000f))
    }

    @Test
    fun cardSummaryAndContributionLine() {
        val profile = SubscriptionProfile(
            id = "s1",
            name = "demo",
            url = "https://example.com/sub",
            nodeCount = 30,
            autoUpdateMinutes = 60,
            lastUpdateAt = 0L
        )
        assertEquals("30 节点 · 每 1 小时 · 未更新", subscriptionCardSummary(profile, 30))
        assertEquals(
            "节点数未知 · 自动更新关闭 · 未更新",
            subscriptionCardSummary(profile.copy(autoUpdateMinutes = 0), null)
        )
        assertEquals(
            "节点池：本地 5 / Provider 7 · 被 2 个设备/域名策略引用",
            contributionTagLine(SubscriptionContribution(localNodes = 5, providerNodes = 7, referencedBranches = 2))
        )
    }
}
