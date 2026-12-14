package com.misbahkhan.grab

import com.misbahkhan.grab.media.Kind
import com.misbahkhan.grab.media.PageScanner
import org.junit.Assert.assertEquals
import org.junit.Test

class PageScannerTest {
    @Test fun picksTheLargestImageAndResolvesItAgainstThePage() {
        val json = """[{"type":"image","url":null,"srcset":"img/s.jpg 320w, img/big.jpg 1600w",
            "base":"https://site.test/p/","src":"https://site.test/p/img/s.jpg","thumb":"data:image/gif;base64,xx"}]"""
        val found = PageScanner.parse(json, emptyList()).single()
        assertEquals("https://site.test/p/img/big.jpg", found.url)
        assertEquals("https://site.test/p/img/big.jpg", found.thumb)
    }

    @Test fun keepsVideosOnceAndSkipsNetworkImages() {
        val json = """[{"type":"video","url":"https://a.test/c.mp4"},{"type":"video","url":"https://a.test/c.mp4"}]"""
        val found = PageScanner.parse(json, listOf("https://a.test/live.m3u8", "https://a.test/logo.png"))
        assertEquals(listOf(Kind.VIDEO, Kind.STREAM), found.map { it.kind })
    }
}
