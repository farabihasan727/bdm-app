package app.bulls.downloadmanager.download

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.data.DownloadTask
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Keeps downloads alive while the screen is off or another app is open. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var latestStartId = 0
    private var watching = false
    private var lastNotified = 0L
    private var latest: Pair<List<DownloadTask>, String?> = emptyList<DownloadTask>() to null
    private var redraw: Job? = null
    private var wasOff = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        DownloadNotifications.createChannels(this)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        try {
            ServiceCompat.startForeground(this, DownloadNotifications.PROGRESS_ID, DownloadNotifications.progress(this, emptyList()), type)
        } catch (_: IllegalStateException) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_PAUSE_ALL) Graph.downloads.pauseAll()
        if (!watching) {
            watching = true
            watchQueue()
        }
        // If Android has to close the app, it starts this service again and the queue continues.
        return START_STICKY
    }

    private fun watchQueue() {
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bulls:downloads")
            .apply { setReferenceCounted(false) }
        @Suppress("DEPRECATION")
        wifiLock = applicationContext.getSystemService(WifiManager::class.java)
            ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "bulls:downloads")
            ?.apply { setReferenceCounted(false) }
        val downloads = Graph.downloads
        scope.launch {
            combine(downloads.active, Graph.settings.flow, Graph.device.network, downloads.jobEnded) { active, settings, network, _ ->
                Triple(active, settings, network)
            }.collect { (active, settings, network) ->
                DownloadNotifications.choice = settings.notifications
                val waitingFor = when {
                    !network.online -> "Waiting for internet"
                    settings.wifiOnly && network.metered -> "Waiting for Wi-Fi"
                    else -> null
                }
                if (waitingFor == null) downloads.pump(active, settings.parallelDownloads)
                if (waitingFor == "Waiting for Wi-Fi" && !downloads.isIdle) downloads.hold(waitingFor)
                // The locks are held only while data is moving. Waiting costs almost no battery.
                holdLocks(!downloads.isIdle)
                if (active.isEmpty() && downloads.isIdle) {
                    redraw?.cancel()
                    stopSelf(latestStartId)
                } else {
                    showProgress(active, waitingFor)
                }
            }
        }
    }

    /**
     * Redraws the notification at most once a second. Android drops updates that come faster, which could lose the last
     * one, so the newest state always waits for its turn.
     */
    private fun showProgress(active: List<DownloadTask>, waitingFor: String?) {
        latest = active to waitingFor
        if (redraw?.isActive == true) return
        redraw = scope.launch {
            delay((lastNotified + 1_000 - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            lastNotified = SystemClock.elapsedRealtime()
            val (tasks, reason) = latest
            // Switched off: one still notification is enough for Android. It is not drawn again and again.
            val isOff = !DownloadNotifications.choice.isOn
            if (isOff && wasOff) return@launch
            wasOff = isOff
            DownloadNotifications.notify(this@DownloadService, DownloadNotifications.PROGRESS_ID, DownloadNotifications.progress(this@DownloadService, tasks, reason))
        }
    }

    @SuppressLint("WakelockTimeout") // Released as soon as nothing is downloading, and in onDestroy.
    private fun holdLocks(hold: Boolean) {
        val cpu = wakeLock ?: return
        if (hold == cpu.isHeld) return
        if (hold) cpu.acquire() else cpu.release()
        wifiLock?.let { if (hold) it.acquire() else if (it.isHeld) it.release() }
    }

    /** Android 15 stops long downloads after six hours in the background. Progress is saved first. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Graph.downloads.pauseAll()
        DownloadNotifications.showTimeout(this)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        holdLocks(false)
        super.onDestroy()
    }

    companion object {
        const val ACTION_PAUSE_ALL = "app.bulls.PAUSE_ALL"
    }
}
