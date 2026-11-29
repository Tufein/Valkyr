package com.tufein.valkyr.util

import java.util.Calendar
import java.util.TimeZone

/**
 * 10.1 play-time reminder: a gentle "you have played a while today" notice. The pure rules live
 * here: the steps the setting offers, how much of a session counts for today, and when the
 * reminder is due. Off by default; nothing is ever stopped or locked, the handheld only says so.
 */
object PlayReminder {
    const val KEY_MINUTES = "play_reminder_minutes"

    /** Minutes of play per day the setting steps through; 0 = off. */
    val STEPS: List<Int> = listOf(0, 30, 60, 90, 120, 180, 240)

    /** Alarms may be late, never early; a run this close to the limit still counts as reached. */
    const val SLACK_MS = 30_000L

    val SETTING_TYPES: Map<String, String> = mapOf(KEY_MINUTES to "i")

    /** A saved value that is not a step falls back to off. */
    fun clamp(minutes: Int?): Int = if (minutes != null && minutes in STEPS) minutes else 0

    /** The step [delta] places away from [current], stopping at both ends. */
    fun step(current: Int, delta: Int): Int {
        val i = STEPS.indexOf(clamp(current))
        return STEPS[(i + delta).coerceIn(0, STEPS.lastIndex)]
    }

    /** Start of the local day that contains [now], in epoch milliseconds. */
    fun dayStart(now: Long, zone: TimeZone = TimeZone.getDefault()): Long =
        Calendar.getInstance(zone).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    /**
     * Play time of [profileId] today: finished sessions (the part that falls after midnight) plus a
     * running one that started at [activeStart], counted up to [now].
     */
    fun playedToday(sessions: List<PlaySessions.Session>, profileId: String, now: Long, activeStart: Long?, zone: TimeZone = TimeZone.getDefault()): Long {
        val from = dayStart(now, zone)
        val done = PlaySessions.finished(sessions).filter { it.profileId == profileId && it.endMs > from }
            .sumOf { it.endMs - maxOf(it.startMs, from) }
        val running = if (activeStart != null && now > activeStart) now - maxOf(activeStart, from) else 0L
        return done + running
    }

    /** Milliseconds until [limitMinutes] is reached; 0 when it already is, null when the reminder is off. */
    fun untilLimit(limitMinutes: Int, playedMs: Long): Long? =
        if (limitMinutes <= 0) null else (limitMinutes * 60_000L - playedMs).coerceAtLeast(0L)

    /** Whether today's play has reached the limit. */
    fun reached(limitMinutes: Int, playedMs: Long): Boolean =
        limitMinutes > 0 && playedMs + SLACK_MS >= limitMinutes * 60_000L

    /** Wait this long after a session starts when the limit was already passed, so the notice never hits at the very first second. */
    const val GRACE_MS = 5 * 60_000L

    /** Whole minutes for display, at least 1. */
    fun minutesOf(ms: Long): Int = ((ms + 30_000L) / 60_000L).toInt().coerceAtLeast(1)

    /** "1 h 05 min" style pieces: hours and minutes of [minutes]. */
    fun hoursPart(minutes: Int): Int = minutes / 60
    fun minutesPart(minutes: Int): Int = minutes % 60
}
