package com.misbahkhan.grab

import com.misbahkhan.grab.media.Filters
import com.misbahkhan.grab.media.Filters.Type
import com.misbahkhan.grab.media.Hosts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FiltersTest {
    private val filters = Filters().apply {
        listOf(
            "||ads.example.com^", "/banner/ads/*", "&ad_slot=", "||cdn.test^\$third-party,script",
            "@@||ads.example.com/allowed.js", "||pop.test^\$popup", "-ad-frame.\$domain=site.test",
            "##.ad-box", "site.test##.side-ad", "site.test#@#.ad-box", "a.com#?#div:-abp-has(.x)",
        ).forEach(::add)
    }

    private fun blocks(url: String, host: String, page: String = "site.test", type: Type = Type.OTHER) =
        filters.blocks(url, host, page, type)

    @Test fun blocksByHostPathAndOption() {
        assertTrue(blocks("https://ads.example.com/x.js", "ads.example.com"))
        assertTrue(blocks("https://a.com/banner/ads/1.png", "a.com"))
        assertTrue(blocks("https://a.com/p?x=1&ad_slot=2", "a.com"))
        assertTrue(blocks("https://cdn.test/t.js", "cdn.test", type = Type.SCRIPT))
        assertFalse(blocks("https://cdn.test/t.png", "cdn.test", type = Type.IMAGE))
        assertFalse(blocks("https://cdn.test/t.js", "cdn.test", page = "cdn.test", type = Type.SCRIPT))
        assertTrue(blocks("https://a.com/x-ad-frame.html", "a.com"))
        assertFalse(blocks("https://a.com/x-ad-frame.html", "a.com", page = "other.test"))
        assertFalse(blocks("https://notads.example.org/x.js", "notads.example.org"))
    }

    @Test fun exceptionsAndPopups() {
        assertFalse(blocks("https://ads.example.com/allowed.js", "ads.example.com"))
        assertTrue(filters.isPopup("https://pop.test/go", "pop.test", "site.test"))
        assertFalse(blocks("https://pop.test/go", "pop.test"))
    }

    @Test fun selectorsFollowTheSite() {
        assertEquals(listOf(".ad-box"), filters.selectors("other.test"))
        assertEquals(listOf(".side-ad"), filters.selectors("www.site.test"))
    }

    @Test fun hostListMatchesSubdomainsOnly() {
        val hosts = Hosts(listOf("tracker.net", "ads.example.com").map(Hosts::hash).sorted().toLongArray())
        assertTrue(hosts.contains("a.b.tracker.net"))
        assertTrue(hosts.contains("ads.example.com"))
        assertFalse(hosts.contains("example.com"))
        assertFalse(hosts.contains("nottracker.net"))
    }
}
