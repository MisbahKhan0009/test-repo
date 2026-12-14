package com.misbahkhan.grab

import com.misbahkhan.grab.media.Kind
import com.misbahkhan.grab.media.MediaUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaUrlsTest {
    @Test fun kinds() {
        assertEquals(Kind.IMAGE, MediaUrls.kindOf("https://a.com/x.JPG?w=1"))
        assertEquals(Kind.STREAM, MediaUrls.kindOf("https://a.com/v/master.m3u8?t=2"))
        assertNull(MediaUrls.kindOf("https://a.com/page"))
        assertNull(MediaUrls.kindOf("blob:https://a.com/x.mp4"))
    }

    @Test fun originals() {
        assertEquals(
            "https://i.pinimg.com/originals/ab/cd/ef.jpg",
            MediaUrls.fullSize("https://i.pinimg.com/236x/ab/cd/ef.jpg"),
        )
        assertEquals(
            "https://pbs.twimg.com/media/Abc?format=jpg&name=orig",
            MediaUrls.fullSize("https://pbs.twimg.com/media/Abc?format=jpg&name=small"),
        )
        assertEquals(
            "https://pbs.twimg.com/media/Abc?format=png&name=orig",
            MediaUrls.fullSize("https://pbs.twimg.com/media/Abc.png:large"),
        )
        assertEquals(
            "https://upload.wikimedia.org/wikipedia/commons/a/ab/Cat.jpg",
            MediaUrls.fullSize("https://upload.wikimedia.org/wikipedia/commons/thumb/a/ab/Cat.jpg/220px-Cat.jpg"),
        )
        assertEquals(
            "https://i.redd.it/xyz123.jpg",
            MediaUrls.fullSize("https://preview.redd.it/a-title-v0-xyz123.jpg?width=640&s=1"),
        )
        assertEquals(
            "https://lh3.googleusercontent.com/abc=s0",
            MediaUrls.fullSize("https://lh3.googleusercontent.com/abc=w400-h300-no"),
        )
        assertEquals("https://a.com/x.jpg?w=1", MediaUrls.fullSize("https://a.com/x.jpg?w=1"))
    }

    @Test fun srcset() {
        assertEquals("big.jpg", MediaUrls.largestInSrcset("small.jpg 320w, big.jpg 1280w, mid.jpg 640w"))
        assertEquals("b.png", MediaUrls.largestInSrcset("a.png 1x, b.png 2x"))
        assertEquals("/i/w_900,h_600/a.jpg", MediaUrls.largestInSrcset("/i/w_300,h_200/a.jpg 300w, /i/w_900,h_600/a.jpg 900w"))
        assertNull(MediaUrls.largestInSrcset(""))
    }

    @Test fun names() {
        assertEquals("photo", MediaUrls.baseName("https://a.com/p/photo.jpg?x=1"))
        assertEquals("example.co.uk", MediaUrls.baseDomain("www.example.co.uk"))
        assertEquals("youtube.com", MediaUrls.baseDomain("m.youtube.com"))
    }
}
