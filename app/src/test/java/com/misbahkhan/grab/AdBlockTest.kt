package com.misbahkhan.grab

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockTest {
    private val list = setOf("ads.example.com", "tracker.net")

    @Test fun blocksListedHostsAndTheirSubdomains() {
        assertTrue(AdBlock.matches("ads.example.com", list))
        assertTrue(AdBlock.matches("a.b.tracker.net", list))
        assertFalse(AdBlock.matches("example.com", list))
        assertFalse(AdBlock.matches("nottracker.net", list))
        assertFalse(AdBlock.matches(null, list))
    }
}
