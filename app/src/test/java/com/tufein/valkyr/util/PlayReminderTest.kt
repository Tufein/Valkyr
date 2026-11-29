package com.tufein.valkyr.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class PlayReminderTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val hour = 3_600_000L
    private val day0 = 20_000L * 24 * hour // a UTC midnight
    private fun s(start: Long, end: Long, profile: String = "p") = PlaySessions.Session("nes|a", profile, start, end)

    @Test fun `steps run from off up and stop at both ends`() {
        assertEquals(60, PlayReminder.step(30, 1))
        assertEquals(0, PlayReminder.step(0, -1))
        assertEquals(PlayReminder.STEPS.last(), PlayReminder.step(PlayReminder.STEPS.last(), 1))
        assertEquals(0, PlayReminder.clamp(77))
        assertEquals(0, PlayReminder.clamp(null))
    }

    @Test fun `only today counts and a session over midnight counts its part after midnight`() {
        val now = day0 + 20 * hour
        val sessions = listOf(
            s(day0 - 2 * hour, day0 + hour),      // 1 h today
            s(day0 + 2 * hour, day0 + 3 * hour),  // 1 h today
            s(day0 - 10 * hour, day0 - 9 * hour), // yesterday
            s(day0 + 5 * hour, day0 + 6 * hour, "other")
        )
        assertEquals(2 * hour, PlayReminder.playedToday(sessions, "p", now, null, utc))
    }

    @Test fun `a running session counts up to now and a lost one is ignored`() {
        val now = day0 + 10 * hour
        val sessions = listOf(s(day0 + hour, day0 + 2 * hour), s(day0 + 3 * hour, 0L))
        assertEquals(hour + 30 * 60_000L, PlayReminder.playedToday(sessions, "p", now, now - 30 * 60_000L, utc))
        assertEquals(hour, PlayReminder.playedToday(sessions, "p", now, null, utc))
    }

    @Test fun `time left is zero when passed and null when off`() {
        assertNull(PlayReminder.untilLimit(0, 5L))
        assertEquals(30 * 60_000L, PlayReminder.untilLimit(60, 30 * 60_000L))
        assertEquals(0L, PlayReminder.untilLimit(60, 2 * hour))
    }

    @Test fun `reached allows a few seconds of alarm slack and never fires when off`() {
        assertTrue(PlayReminder.reached(60, hour - 10_000L))
        assertFalse(PlayReminder.reached(60, hour - 5 * 60_000L))
        assertFalse(PlayReminder.reached(0, 10 * hour))
    }

    @Test fun `minutes are rounded and never below one`() {
        assertEquals(1, PlayReminder.minutesOf(1_000L))
        assertEquals(65, PlayReminder.minutesOf(65 * 60_000L + 10_000L))
        assertEquals(1, PlayReminder.hoursPart(65)); assertEquals(5, PlayReminder.minutesPart(65))
    }

    @Test fun `the setting key is typed for backups`() {
        assertEquals("i", SettingSchema.types[PlayReminder.KEY_MINUTES])
    }
}
