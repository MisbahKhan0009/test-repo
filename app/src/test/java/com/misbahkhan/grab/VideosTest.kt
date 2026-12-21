package com.misbahkhan.grab

import com.misbahkhan.grab.media.PageScanner
import com.misbahkhan.grab.media.Videos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideosTest {
    @Test fun picksUpToTheWantedHeight() {
        val heights = listOf(1080, 480, 720, 360)
        assertEquals(720, Videos.pick<Int>(heights, 720) { it })
        assertEquals(480, Videos.pick<Int>(listOf(1080, 480), 720) { it })
        assertEquals(1080, Videos.pick<Int>(listOf(1440, 1080), 720) { it })
        assertEquals(1080, Videos.pick<Int>(heights, 0) { it })
    }

    @Test fun autoIsBestUpTo1080() {
        assertEquals(1080, Videos.pick<Int>(listOf(2160, 1080, 720, 360), Videos.AUTO) { it })
        assertEquals(480, Videos.pick<Int>(listOf(480, 360), Videos.AUTO) { it })
        assertEquals(1440, Videos.pick<Int>(listOf(2160, 1440), Videos.AUTO) { it })
    }

    @Test fun readsHeights() {
        assertEquals(720, Videos.heightIn("https://a.com/v/clip_720p.mp4?x=1080"))
        assertEquals(720, Videos.heightIn("https://a.com/v/1280x720/clip.mp4"))
        assertEquals(480, Videos.heightIn("480p"))
        assertEquals(0, Videos.heightIn("https://a.com/v/clip.mp4"))
    }

    @Test fun groupsQualitiesOfOneFile() {
        assertEquals(Videos.family("https://a.com/c_360p.mp4"), Videos.family("https://a.com/c_1080p.mp4"))
        assertNotEquals(Videos.family("https://a.com/get.mp4?id=1"), Videos.family("https://a.com/get.mp4?id=2"))
    }

    @Test fun oneEntryForOnePlayerWithSeveralSources() {
        val json = """[{"type":"video","url":"https://a.com/x.mp4","group":1,"label":"1080p"},
            {"type":"video","url":"https://a.com/y.mp4","group":1,"label":"720p"},
            {"type":"video","url":"https://a.com/z.mp4","group":1,"label":"360p"}]"""
        val found = PageScanner.parse(json, emptyList()).single()
        assertEquals("https://a.com/y.mp4", found.url)
        assertEquals("https://a.com/z.mp4", found.urlFor(480))
        assertEquals("https://a.com/x.mp4", found.urlFor(0))
    }

    @Test fun listsWhatAMasterPlaylistCovers() {
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n360/index.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=2\n720/index.m3u8\n"
        assertEquals(
            listOf("https://a.com/h/360/index.m3u8", "https://a.com/h/720/index.m3u8"),
            Videos.playlistParts("https://a.com/h/master.m3u8", master),
        )
    }

    @Test fun readsSpeedFromBothDownloaders() {
        assertEquals(2621440L, Videos.speedIn("[download]  45.0% of 10.00MiB at 2.50MiB/s ETA 00:02"))
        assertEquals(819200L, Videos.speedIn("[#1a 1.2MiB/3.0MiB(40%) CN:4 DL:800KiB ETA:2s]"))
        assertNull(Videos.speedIn("[info] Downloading webpage"))
    }
}
