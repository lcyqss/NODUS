package com.mihomo.gateway.data.repo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoreUpdateDigestTest {

    private val asset = "mihomo-android-arm64-v8-v1.19.35.gz"
    private val digest = "e4392f29e9f9858772570c5bac5e5e21d64e8cd7794759c2fdffad17a3201824"

    @Test
    fun `digest is parsed from asset row`() {
        val html = """
            <li>
              <a href="/MetaCubeX/mihomo/releases/download/v1.19.35/$asset">
                <span class="text-bold">$asset</span>
              </a>
              <span class="Truncate-text">sha256:$digest</span>
              <clipboard-copy aria-label="Copy to clipboard digest for $asset"></clipboard-copy>
            </li>
        """.trimIndent()

        assertEquals(digest, parseDigestFromAssetsHtml(html, asset))
    }

    @Test
    fun `missing asset returns null`() {
        assertNull(parseDigestFromAssetsHtml("<html></html>", asset))
    }

    @Test
    fun `missing digest returns null`() {
        val html = "<span>$asset</span>"
        assertNull(parseDigestFromAssetsHtml(html, asset))
    }
}
