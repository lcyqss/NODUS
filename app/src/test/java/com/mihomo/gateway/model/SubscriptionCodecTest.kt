package com.mihomo.gateway.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionCodecTest {

    @Test
    fun encodeDecodeKeepsProviderCacheError() {
        val source = SubscriptionProfile(
            id = "sub-1",
            name = "主订阅",
            url = "https://example.com/sub",
            lastUpdateAt = 123L,
            nodeCount = 10,
            autoUpdateMinutes = 360,
            lastError = "",
            providerError = "部分 Provider 更新失败: HTTP 503",
            enabledAsNodeSource = false,
            lastAttemptAt = 456L,
            updateFailures = 2
        )
        val decoded = SubscriptionCodec.decode(SubscriptionCodec.encode(listOf(source)))
        assertEquals(listOf(source), decoded)
    }

    @Test
    fun retryPolicyBacksOffFailuresWithinInterval() {
        val base = SubscriptionProfile(
            id = "sub-1",
            name = "主订阅",
            url = "https://example.com/sub",
            autoUpdateMinutes = 60
        )
        val normalNext = SubscriptionRetryPolicy.nextAttemptAt(base)
        assertEquals(60 * 60_000L, normalNext)
        assertTrue(SubscriptionRetryPolicy.isDue(base, normalNext))
        assertFalse(SubscriptionRetryPolicy.isDue(base, normalNext - 1))

        val failedOnce = base.copy(lastAttemptAt = 1_000_000L, updateFailures = 1)
        assertEquals(1_000_000L + 5 * 60_000L, SubscriptionRetryPolicy.nextAttemptAt(failedOnce))

        val failedFourTimes = base.copy(
            autoUpdateMinutes = 30,
            lastAttemptAt = 1_000_000L,
            updateFailures = 4
        )
        // 退避上限受用户配置的 30 分钟更新周期约束
        assertEquals(1_000_000L + 30 * 60_000L, SubscriptionRetryPolicy.nextAttemptAt(failedFourTimes))

        assertEquals(Long.MAX_VALUE, SubscriptionRetryPolicy.nextAttemptAt(base.copy(autoUpdateMinutes = 0)))
    }

    @Test
    fun legacyProfileWithoutProviderErrorDefaultsToEmpty() {
        val raw = """[{"id":"sub-1","name":"旧订阅","url":"https://example.com/sub","lastError":"下载失败"}]"""
        val decoded = SubscriptionCodec.decode(raw).single()
        assertEquals("下载失败", decoded.lastError)
        assertEquals("", decoded.providerError)
    }
}
