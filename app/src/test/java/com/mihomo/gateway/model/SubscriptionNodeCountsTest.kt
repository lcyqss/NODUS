package com.mihomo.gateway.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubscriptionNodeCountsTest {

    private fun provider(name: String, count: Int) =
        ProviderMeta(name = name, type = "http", url = "https://example.com/$name", nodeCount = count)

    @Test
    fun localOnlyReturnsLocalCount() {
        assertEquals(12, SubscriptionNodeCounts.total(12, emptyList()))
        assertNull(SubscriptionNodeCounts.total(0, emptyList()))
    }

    @Test
    fun providerOnlyReturnsSumWhenAllKnown() {
        val providers = listOf(provider("p1", 5), provider("p2", 7))
        assertEquals(12, SubscriptionNodeCounts.total(0, providers))
    }

    @Test
    fun localAndProvidersAreSummed() {
        val providers = listOf(provider("p1", 5))
        assertEquals(15, SubscriptionNodeCounts.total(10, providers))
    }

    @Test
    fun unknownProviderKeepsLocalCountOnly() {
        val providers = listOf(provider("inline", 5), provider("remote", -1))
        assertEquals(10, SubscriptionNodeCounts.total(10, providers))
        assertNull(SubscriptionNodeCounts.total(0, providers))
        assertEquals(22, SubscriptionNodeCounts.total(10, providers, extraProviderNodes = 7))
        assertEquals(12, SubscriptionNodeCounts.total(0, providers, extraProviderNodes = 7))
    }
}

class SubscriptionFailoverTest {

    private fun profile(id: String) =
        SubscriptionProfile(id = id, name = "name-$id", url = "https://example.com/$id")

    private fun settings(
        active: String,
        fallback: String,
        enabled: Boolean,
        ids: List<String> = listOf("a", "b")
    ): AppSettings {
        val array = JSONArray()
        ids.forEach { id ->
            array.put(
                JSONObject()
                    .put("id", id)
                    .put("name", "name-$id")
                    .put("url", "https://example.com/$id")
            )
        }
        return AppSettings(
            subscriptions = array.toString(),
            activeSubId = active,
            fallbackSubId = fallback,
            autoFailover = enabled
        )
    }

    @Test
    fun selectReturnsFallbackOnlyWhenExplicitlyEnabled() {
        assertNull(SubscriptionFailover.select(settings("a", "b", enabled = false), "a"))
        assertEquals(
            profile("b"),
            SubscriptionFailover.select(settings("a", "b", enabled = true), "a")
        )
    }

    @Test
    fun selectRejectsStaleOrWrongActiveContext() {
        assertNull(SubscriptionFailover.select(settings("a", "", enabled = true), "a"))
        assertNull(SubscriptionFailover.select(settings("a", "a", enabled = true), "a"))
        assertNull(SubscriptionFailover.select(settings("a", "missing", enabled = true), "a"))
        assertNull(SubscriptionFailover.select(settings("a", "b", enabled = true), "b"))
        assertNull(SubscriptionFailover.select(settings("a", "b", enabled = true, ids = listOf("a")), "a"))
    }
}
