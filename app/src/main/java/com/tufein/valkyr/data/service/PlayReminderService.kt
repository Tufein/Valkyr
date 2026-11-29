package com.tufein.valkyr.data.service

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.tufein.valkyr.DogmatixApplication
import com.tufein.valkyr.MainActivity
import com.tufein.valkyr.R
import com.tufein.valkyr.data.local.PlayReminderSettings
import com.tufein.valkyr.util.PlayReminder
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "PlayReminder"

/**
 * 10.1: the play-time reminder. While a game runs and the reminder is on, an alarm is set for the
 * moment today's play reaches the limit; it posts one gentle notification (once per day). When
 * the game ends the notice is also made if the limit was passed and none went out yet. Nothing
 * is ever stopped. Needs no new permission: the alarm is inexact and the notification channel
 * is the app's own.
 */
@Singleton
class PlayReminderService @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settings: PlayReminderSettings,
    private val sessions: PlaySessionService
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wasRunning = false

    /** The local day (start in epoch ms) a notice already went out for; in memory, so a restart may remind once more. */
    @Volatile private var notifiedDay = 0L

    init {
        scope.launch {
            combine(sessions.activeStart, settings.minutes) { start, minutes -> start to minutes }.collect { (start, minutes) ->
                runCatching { apply(start, minutes) }.onFailure { Log.w(TAG, "Reminder not applied: ${it.javaClass.simpleName}") }
            }
        }
    }

    private suspend fun apply(start: Long?, minutes: Int) {
        val ended = wasRunning && start == null
        wasRunning = start != null
        cancelAlarm()
        if (minutes <= 0) return
        val now = System.currentTimeMillis()
        if (start == null) {
            if (ended) notifyIfDue(minutes, now, null)
            return
        }
        if (notifiedDay == PlayReminder.dayStart(now)) return
        val played = PlayReminder.playedToday(sessions.sessions(), sessions.currentProfileId(), now, start)
        val wait = PlayReminder.untilLimit(minutes, played) ?: return
        schedule(now + if (wait == 0L) PlayReminder.GRACE_MS else wait)
    }

    /** The alarm went off: say it when the limit really is reached and a game still runs. */
    suspend fun fire() {
        val minutes = settings.minutes.first()
        val start = sessions.activeStart.value ?: return
        if (minutes <= 0) return
        notifyIfDue(minutes, System.currentTimeMillis(), start)
    }

    private suspend fun notifyIfDue(minutes: Int, now: Long, activeStart: Long?) {
        val day = PlayReminder.dayStart(now)
        if (notifiedDay == day) return
        val played = PlayReminder.playedToday(sessions.sessions(), sessions.currentProfileId(), now, activeStart)
        if (PlayReminder.reached(minutes, played)) {
            if (post(PlayReminder.minutesOf(played))) notifiedDay = day
        } else if (activeStart != null) {
            // The alarm came early: wait for the rest.
            PlayReminder.untilLimit(minutes, played)?.let { schedule(now + it) }
        }
    }

    private fun post(playedMinutes: Int): Boolean {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        val open = PendingIntent.getActivity(
            context, 9,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val time = if (playedMinutes < 60) context.getString(R.string.v101_minutes_only, playedMinutes)
        else context.getString(R.string.v101_play_time, PlayReminder.hoursPart(playedMinutes), PlayReminder.minutesPart(playedMinutes))
        val notification = NotificationCompat.Builder(context, DogmatixApplication.PLAY_REMINDER_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(context.getString(R.string.v101_reminder_title))
            .setContentText(context.getString(R.string.v101_reminder_text, time))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.v101_reminder_text, time)))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        return true
    }

    private fun pending(): PendingIntent = PendingIntent.getBroadcast(
        context, 10, Intent(context, PlayReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun schedule(at: Long) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending())
    }

    private fun cancelAlarm() {
        context.getSystemService(AlarmManager::class.java)?.cancel(pending())
    }

    private companion object {
        const val NOTIFICATION_ID = 7410
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface PlayReminderEntryPoint {
    fun playReminder(): PlayReminderService
}

/** The alarm of [PlayReminderService]: asks it to say the reminder. */
class PlayReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val service = EntryPointAccessors.fromApplication(context.applicationContext, PlayReminderEntryPoint::class.java).playReminder()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try { service.fire() } catch (e: Exception) { Log.w(TAG, "Reminder failed: ${e.javaClass.simpleName}") } finally { pendingResult.finish() }
        }
    }
}
