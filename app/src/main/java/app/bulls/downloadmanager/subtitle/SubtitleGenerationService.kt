package app.bulls.downloadmanager.subtitle

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.MainActivity
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.download.DownloadNotifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps the subtitle maker running while the screen is off or another app is open. */
class SubtitleGenerationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wakeLock: PowerManager.WakeLock? = null
    private var isWorking = false
    private var isFinished = false
    private var latestStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("WakelockTimeout") // Released in onDestroy, which follows as soon as the list is empty.
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        val maker = Graph.subtitleMaker
        // "Special use" has no time limit. Android stops the usual type for downloads after six hours a day.
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        try {
            ServiceCompat.startForeground(this, PROGRESS_ID, progress(maker.jobs.value), type)
        } catch (_: IllegalStateException) {
            maker.cancelAll()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_CANCEL) maker.jobs.value.firstOrNull()?.let { maker.cancel(it.job.source) }
        if (!isWorking) {
            isWorking = true
            wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bulls:subtitles").apply { acquire() }
            scope.launch {
                maker.jobs.collect {
                    if (it.isNotEmpty()) DownloadNotifications.notify(this@SubtitleGenerationService, PROGRESS_ID, progress(it))
                    // Android drops updates that come too fast.
                    delay(1_000)
                }
            }
            scope.launch {
                do {
                    maker.run(::showResult)
                    // Only stops when no new job arrived in the meantime.
                } while (!stopSelfResult(latestStartId))
                isFinished = true
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        // A job that was added at the very last moment belongs to the next start of this service.
        if (!isFinished) Graph.subtitleMaker.cancelAll()
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun progress(jobs: List<SubtitleProgress>): Notification {
        val current = jobs.firstOrNull()
        val cancel = PendingIntent.getService(
            this, 5, Intent(this, SubtitleGenerationService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val percent = current?.percent ?: -1
        val step = current?.step?.label ?: "Preparing"
        return builder(this)
            .setContentTitle(if (current == null || current.job.isSecret) "Making subtitles" else "Subtitles: ${current.job.title}")
            .setContentText(if (jobs.size > 1) "$step • ${jobs.size - 1} waiting" else step)
            .setSubText(if (percent >= 0) "$percent%" else null)
            .setProgress(100, percent.coerceAtLeast(0), percent < 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "Cancel", cancel)
            .build()
    }

    private fun showResult(job: SubtitleJob, problem: String?) {
        Graph.tabs.message = problem ?: "Subtitles are ready"
        val id = 5000 + (job.source.hashCode() and 0xFFF)
        val title = if (problem == null) "Subtitles are ready" else "Subtitles could not be made"
        val text = problem ?: if (job.isSecret) "Private video" else job.title
        DownloadNotifications.notify(this, id, builder(this).setContentTitle(title).setContentText(text).setAutoCancel(true).build())
    }

    private fun builder(context: Context): NotificationCompat.Builder {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Subtitle maker", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            context, 6, Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_SHOW_DOWNLOADS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_subtitles)
            .setColor(ContextCompat.getColor(context, R.color.orange))
            .setContentIntent(open)
    }

    private companion object {
        const val ACTION_CANCEL = "app.bulls.CANCEL_SUBTITLES"
        const val CHANNEL = "subtitle_maker"
        const val PROGRESS_ID = 4
    }
}
