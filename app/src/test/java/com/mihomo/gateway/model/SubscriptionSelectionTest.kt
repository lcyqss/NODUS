package com.mihomo.gateway.model

import org.junit.Assert.assertEquals
import org.junit.Test

class SubscriptionSelectionTest {

    private fun settings() = AppSettings(
        subscriptionUrl = "https://example.invalid/sub",
        subName = "old",
        activeSubId = "old",
        templateSubId = "old",
        fallbackSubId = "backup"
    )

    @Test
    fun `activate syncs active and template and clears self fallback`() {
        val next = SubscriptionSelection.activate(settings(), "new", "新订阅")

        assertEquals("new", next.activeSubId)
        assertEquals("new", next.templateSubId)
        assertEquals("新订阅", next.subName)
        assertEquals("backup", next.fallbackSubId)
        assertEquals("https://example.invalid/sub", next.subscriptionUrl)
    }

    @Test
    fun `activate explicitly keeps previous active as fallback on failover`() {
        val next = SubscriptionSelection.activate(settings(), "new", "新订阅", "old")

        assertEquals("new", next.templateSubId)
        assertEquals("old", next.fallbackSubId)
    }

    @Test
    fun `activate clears fallback pointing to new active`() {
        val current = settings().copy(fallbackSubId = "new")
        val next = SubscriptionSelection.activate(current, "new", "新订阅")

        assertEquals("", next.fallbackSubId)
    }

    @Test
    fun `activate allows fallback pointing to new active when explicitly passed`() {
        val next = SubscriptionSelection.activate(settings(), "new", "新订阅", "new")
        assertEquals("new", next.fallbackSubId)
    }

    @Test
    fun `clear resets selection and optionally legacy url`() {
        val keepUrl = SubscriptionSelection.clear(settings())
        assertEquals("", keepUrl.activeSubId)
        assertEquals("", keepUrl.templateSubId)
        assertEquals("", keepUrl.subName)
        assertEquals("", keepUrl.fallbackSubId)
        assertEquals("https://example.invalid/sub", keepUrl.subscriptionUrl)

        val cleared = SubscriptionSelection.clear(settings(), clearLegacyUrl = true, fallbackId = "backup")
        assertEquals("", cleared.subscriptionUrl)
        assertEquals("backup", cleared.fallbackSubId)
    }

    @Test
    fun `fallback and legacy meta only touch their fields`() {
        val withFallback = SubscriptionSelection.fallback(settings(), "other")
        assertEquals("other", withFallback.fallbackSubId)
        assertEquals("old", withFallback.templateSubId)

        val withMeta = SubscriptionSelection.legacyMeta(settings(), "renamed", "https://example.invalid/new")
        assertEquals("renamed", withMeta.subName)
        assertEquals("https://example.invalid/new", withMeta.subscriptionUrl)
        assertEquals("old", withMeta.templateSubId)
    }

    private fun subsJson(vararg profiles: SubscriptionProfile): String =
        SubscriptionCodec.encode(profiles.toList())

    @Test
    fun `resolveRestore picks valid backup selection and rejects missing ids`() {
        val restored = subsJson(
            SubscriptionProfile(id = "a", name = "甲", url = "https://example.invalid/a"),
            SubscriptionProfile(id = "b", name = "乙", url = "https://example.invalid/b")
        )
        val current = settings()

        val normal = SubscriptionSelection.resolveRestore(
            restoredSubs = restored,
            requestedTemplateId = "b",
            requestedActiveId = "a",
            requestedFallbackId = "a",
            requestedName = "旧名",
            current = current
        )
        assertEquals("b", normal.activeId)
        assertEquals("乙", normal.activeName)
        assertEquals("a", normal.fallbackId)

        val missingActive = SubscriptionSelection.resolveRestore(
            restoredSubs = restored,
            requestedTemplateId = "gone",
            requestedActiveId = null,
            requestedFallbackId = "gone",
            requestedName = null,
            current = current
        )
        assertEquals("a", missingActive.activeId)
        assertEquals("甲", missingActive.activeName)
        assertEquals("", missingActive.fallbackId)
    }

    @Test
    fun `resolveRestore clears fallback equal to active and handles empty list`() {
        val restored = subsJson(
            SubscriptionProfile(id = "a", name = "甲", url = "https://example.invalid/a")
        )
        val sameFallback = SubscriptionSelection.resolveRestore(
            restoredSubs = restored,
            requestedTemplateId = "a",
            requestedActiveId = null,
            requestedFallbackId = "a",
            requestedName = null,
            current = settings()
        )
        assertEquals("a", sameFallback.activeId)
        assertEquals("", sameFallback.fallbackId)

        val empty = SubscriptionSelection.resolveRestore(
            restoredSubs = subsJson(),
            requestedTemplateId = "a",
            requestedActiveId = null,
            requestedFallbackId = "a",
            requestedName = "备份名",
            current = settings()
        )
        assertEquals("", empty.activeId)
        assertEquals("备份名", empty.activeName)
        assertEquals("", empty.fallbackId)
    }
}
