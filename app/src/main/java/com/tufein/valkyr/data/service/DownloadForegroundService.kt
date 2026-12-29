package com.tufein.valkyr.data.service

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.tufein.valkyr.DogmatixApplication
import com.tufein.valkyr.R
import com.tufein.valkyr.data.model.DownloadStatus
import com.tufein.valkyr.util.NotifAction
import com.tufein.valkyr.util.NotificationActions
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Keeps the process in the foreground (notification + wake lock) while downloads are active.
 *
 * It manages its own lifetime: every start promotes it to the foreground at once, and it stops
 * itself a few seconds after the last download ended, with the id of the latest start — so a
 * download added in that moment keeps it alive instead of racing a separate "stop" request
 * (that race made Android kill the app: a service started with `startForegroundService` that is
 * stopped before it called `startForeground`). Stopping never cancels downloads.
 */
@AndroidEntryPoint
class DownloadForegroundService : Service() {

    @Inject lateinit var downloadService: DownloadService
    @Inject lateinit var powerHold: PowerHoldService

    private var wakeLock: PowerManager.WakeLock? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var lastStartId = 0

    companion object {
        const val ACTION_START_SERVICE = "start_service"
        private const val NOTIFICATION_ID = 1
        private const val TAG = "DownloadFgService"
        /** How long the service waits after the last download before it stops (queues hand over in between). */
        private const val IDLE_GRACE_MS = 3_000L
        /** The wake lock is taken in short slices and renewed while a download is active (no untimed hold). */
        private const val WAKELOCK_SLICE_MS = 15 * 60_000L
        private const val WAKELOCK_RENEW_MS = 5 * 60_000L

        /** True from the first start until the service decided to stop; read by [DownloadService]. */
        @Volatile var running = false
            private set
    }

    override fun onCreate() {
        super.onCreate()
        // Keep the CPU awake so downloads continue when the screen is off.
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dogmatix:DownloadWakeLock").apply {
            setReferenceCounted(false)
            acquire(WAKELOCK_SLICE_MS)
        }
        powerHold.start()
        // Renew the wake lock in bounded slices while downloads are active; release it when not.
        scope.launch {
            while (isActive) {
                delay(WAKELOCK_RENEW_MS)
                val lock = wakeLock ?: continue
                if (running && downloadService.hasActiveDownloads()) {
                    if (lock.isHeld) lock.release()
                    lock.acquire(WAKELOCK_SLICE_MS)
                } else if (lock.isHeld) lock.release()
            }
        }
        scope.launch {
            downloadService.anyActive.distinctUntilChanged().collectLatest { active ->
                if (!active) {
                    delay(IDLE_GRACE_MS)
                    if (!downloadService.hasActiveDownloads()) {
                        running = false
                        ServiceCompat.stopForeground(this@DownloadForegroundService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf(lastStartId)
                    }
                }
            }
        }
        // 7.5: the notification follows the queue: its buttons (Pause all / Resume all / Stop all) and,
        // while downloads wait (schedule, low battery, heat), what they wait for. Redrawn only on a change.
        scope.launch {
            combine(downloadService.downloads, downloadService.gate.held, downloadService.gate.waiting, downloadService.waitingFiles) { list, held, reasons, files ->
                Triple(held, NotificationActions.ongoing(list, held), if (files.isEmpty()) null else waitingNotificationText(this@DownloadForegroundService, reasons))
            }
                .distinctUntilChanged()
                // The list can be thousands of rows: worked out off the main thread, only the notify runs there.
                .flowOn(Dispatchers.Default)
                .collect { (held, actions, waiting) ->
                    // Never after the service decided to stop: that would bring back a removed notification.
                    if (!running) return@collect
                    if (!NotificationManagerCompat.from(this@DownloadForegroundService).areNotificationsEnabled()) return@collect
                    try { NotificationManagerCompat.from(this@DownloadForegroundService).notify(NOTIFICATION_ID, buildNotification(held, actions, waiting)) } catch (_: SecurityException) { /* Notification permission revoked. */ }
                }
        }
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        // The application-scoped registry owns the native session and its alert listener.
        // Starting/stopping libtorrent here blocks Main and races the next queued download.
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        // Every startForegroundService() must be answered with startForeground(), whatever follows.
        if (!promoteToForeground()) {
            running = false
            stopSelf(startId)
            return START_NOT_STICKY
        }
        running = true
        return START_NOT_STICKY
    }

    /**
     * Android 15's daily limit for data-sync services: park what was running (resumable, like the power
     * rules park downloads) and give the foreground back instead of being frozen mid-write later.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground time limit reached; parking active downloads until resumed")
        downloadService.downloads.value
            .filter { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED }
            .forEach { downloadService.pauseDownload(it.fileName, byUser = false) }
        running = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * The ongoing notification: on hold it says so, [waiting] replaces the usual line while the queue
     * waits for something (schedule, low battery, heat), and it carries the buttons of [NotificationActions.ongoing].
     */
    private fun buildNotification(held: Boolean, actions: List<NotifAction>, waiting: String?) =
        NotificationCompat.Builder(this, DogmatixApplication.DOWNLOAD_CHANNEL_ID)
            .setContentTitle(getString(if (held) R.string.notif75_held_title else R.string.notification_downloading))
            .setContentText(if (held) getString(R.string.notif75_held_text) else waiting ?: getString(R.string.notification_downloading_text))
            .setSmallIcon(if (held) R.drawable.ic_pause else R.drawable.ic_arrow_down)
            .setContentIntent(NotificationButtons.openDownloads(this))
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .also { NotificationButtons.addQueueActions(it, this, actions) }
            .build()

    private fun waitingText(): String? =
        if (downloadService.waitingFiles.value.isEmpty()) null else waitingNotificationText(this, downloadService.gate.waiting.value)

    private fun promoteToForeground(): Boolean {
        val held = downloadService.gate.held.value
        val notification = buildNotification(held, NotificationActions.ongoing(downloadService.downloads.value, held), waitingText())
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            true
        } catch (e: Exception) {
            // Android 12+ refuses a foreground start from the background (or after the time limit).
            Log.w(TAG, "Could not enter the foreground: ${e.message}")
            false
        }
    }

    override fun onBind(intent: Intent?) = null
}
