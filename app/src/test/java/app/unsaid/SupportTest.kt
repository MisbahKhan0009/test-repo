package app.unsaid

import app.unsaid.data.*
import app.unsaid.util.DateLabels
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class SupportTest {
    @Test fun likeEscaping() {
        assertEquals("%100\\%%", SearchSupport.likePattern("100%"))
        assertEquals("%a\\_b%", SearchSupport.likePattern("a_b"))
        assertEquals("%a\\\\b%", SearchSupport.likePattern("a\\b"))
        assertNull(SearchSupport.likePattern("   "))
        assertEquals("%hi%", SearchSupport.likePattern("  hi "))
    }

    @Test fun moodMatchesByLabel() {
        assertEquals(listOf("SAD"), SearchSupport.moodMatches("sad"))
        assertTrue("OVERWHELMED" in SearchSupport.moodMatches("whelm"))
        assertEquals(listOf("DONT_KNOW"), SearchSupport.moodMatches("don’t"))
        assertTrue(SearchSupport.moodMatches("").isEmpty())
        assertTrue(SearchSupport.moodMatches("zzzz").isEmpty())
    }

    @Test fun moodIsOptionalAndNeverInferred() {
        assertNull(Mood.fromName(null)); assertNull(Mood.fromName("")); assertNull(Mood.fromName("BOGUS"))
        assertEquals(Mood.CALM, Mood.fromName("CALM"))
        // the 12 suggested labels: 11 moods + "No mood" (= null selection)
        assertEquals(11, Mood.values().size)
    }

    @Test fun filterActivity() {
        assertFalse(EntryFilter().isActive)
        assertTrue(EntryFilter(query = "x").isActive)
        assertTrue(EntryFilter(type = EntryType.AUDIO).isActive)
        assertTrue(EntryFilter(mood = Mood.SAD).isActive)
    }

    @Test fun audioDuration() {
        assertEquals(1000, Audio.durationMs(Audio.BYTES_PER_SECOND.toLong()))
        assertEquals(0, Audio.durationMs(0))
    }

    private val zone = ZoneId.of("UTC")
    private val now = ZonedDateTime.of(2026, 5, 20, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
    private fun at(y: Int, m: Int, d: Int) = ZonedDateTime.of(y, m, d, 9, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test fun dateGrouping() {
        assertEquals("Today", DateLabels.group(at(2026, 5, 20), now, zone, Locale.ENGLISH))
        assertEquals("Yesterday", DateLabels.group(at(2026, 5, 19), now, zone, Locale.ENGLISH))
        assertEquals("Monday, 4 May", DateLabels.group(at(2026, 5, 4), now, zone, Locale.ENGLISH))
        assertEquals("3 March 2025", DateLabels.group(at(2025, 3, 3), now, zone, Locale.ENGLISH))
    }

    @Test fun durations() {
        assertEquals("1:05", DateLabels.duration(65_000))
        assertEquals("0:00", DateLabels.duration(0))
        assertEquals("1 minute 1 second", DateLabels.spokenDuration(61_000))
        assertEquals("2 minutes 5 seconds", DateLabels.spokenDuration(125_000))
    }
}

class ReminderTest {
    @org.junit.Test fun nextTriggerIsTodayIfLaterElseTomorrow() {
        val now = java.time.LocalDateTime.of(2026, 5, 20, 12, 0)
        org.junit.Assert.assertEquals(java.time.LocalDateTime.of(2026, 5, 20, 20, 0), app.unsaid.platform.Reminders.nextTrigger(20, 0, now))
        org.junit.Assert.assertEquals(java.time.LocalDateTime.of(2026, 5, 21, 9, 30), app.unsaid.platform.Reminders.nextTrigger(9, 30, now))
        org.junit.Assert.assertEquals(java.time.LocalDateTime.of(2026, 5, 21, 12, 0), app.unsaid.platform.Reminders.nextTrigger(12, 0, now)) // equal → next day
    }
    @org.junit.Test fun reminderTextIsGeneric() {
        org.junit.Assert.assertEquals("A moment for yourself?", app.unsaid.platform.Reminders.TEXT)
    }
}
