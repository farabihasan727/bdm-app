package app.bulls.downloadmanager.download

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.bulls.downloadmanager.MainActivity
import app.bulls.downloadmanager.R
import app.bulls.downloadmanager.data.DownloadTask
import app.bulls.downloadmanager.data.NotificationChoice
import app.bulls.downloadmanager.data.TaskStatus

/**
 * Everything that downloads show outside the app.
 *
 * Android never lets an app change the sound or vibration of a channel after it was made. So every channel here is
 * silent, and this object plays the sound and vibrates by itself. The switches in the menu then work at once.
 */
object DownloadNotifications {
    const val PROGRESS_ID = 1
    private const val TIMEOUT_ID = 2
    private const val UPDATE_ID = 900
    private const val CHANNEL_PROGRESS = "progress"
    private const val CHANNEL_PROGRESS_QUIET = "progress_quiet"
    private const val CHANNEL_DONE_WINDOW = "done_window"
    private const val CHANNEL_DONE_QUIET = "done_quiet"
    private const val CHANNEL_UPDATE = "app_updates"

    /** Made its own sound, which no switch could turn off. */
    private const val CHANNEL_OLD = "done"

    /** Follows the settings. Kept here because a service has to show its notification before any setting can be read. */
    @Volatile
    var choice = NotificationChoice()

    /** Held while it plays. Otherwise Android can clean it up in the middle of the sound. */
    private var ringtone: Ringtone? = null
    private var lastAlert = Long.MIN_VALUE / 2

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.deleteNotificationChannel(CHANNEL_OLD)
        fun make(id: String, name: String, importance: Int) = manager.createNotificationChannel(
            NotificationChannel(id, name, importance).apply {
                setSound(null, null)
                enableVibration(false)
            },
        )
        make(CHANNEL_PROGRESS, "Download progress", NotificationManager.IMPORTANCE_LOW)
        make(CHANNEL_PROGRESS_QUIET, "Download progress, hidden as far as possible", NotificationManager.IMPORTANCE_MIN)
        make(CHANNEL_DONE_WINDOW, "Finished downloads, with a window", NotificationManager.IMPORTANCE_HIGH)
        make(CHANNEL_DONE_QUIET, "Finished downloads, quiet", NotificationManager.IMPORTANCE_LOW)
        make(CHANNEL_UPDATE, "App Updates", NotificationManager.IMPORTANCE_HIGH)
    }

    /** False when the user blocked the app's notifications in Android, or never allowed them. */
    fun mayPost(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    /**
     * Android asks for this one while files are downloaded, whatever the switches say. With notifications switched off it
     * says only that, never changes, and is put where Android shows it least.
     */
    fun progress(context: Context, active: List<DownloadTask>, waitingFor: String? = null): Notification {
        val now = choice
        val builder = builder(context, if (now.isOn && now.window) CHANNEL_PROGRESS else CHANNEL_PROGRESS_QUIET)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(
                if (now.isOn && now.window) NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE else NotificationCompat.FOREGROUND_SERVICE_DEFERRED,
            )
        if (!now.isOn) return builder.setContentTitle("Downloading").build()

        val running = active.filter { it.status != TaskStatus.QUEUED }
        val done = running.sumOf { it.downloadedBytes }
        val total = if (running.all { it.totalBytes > 0 }) running.sumOf { it.totalBytes } else -1L
        val speed = running.sumOf { it.speed }
        val percent = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else -1
        val title = when {
            waitingFor != null && active.isNotEmpty() -> waitingFor
            running.isEmpty() -> "Starting downloads"
            running.size == 1 -> if (running[0].isPrivate || running[0].toVault) "Private download" else running[0].title
            else -> "${running.size} downloads running"
        }
        val text = when {
            running.isEmpty() -> ""
            running.all { it.status == TaskStatus.PROCESSING } -> "Finishing the file"
            else -> progressText(done, total, speed)
        }
        val pause = PendingIntent.getService(
            context,
            1,
            Intent(context, DownloadService::class.java).setAction(DownloadService.ACTION_PAUSE_ALL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return builder
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(if (percent >= 0) "$percent%" else null)
            .setProgress(100, percent.coerceAtLeast(0), percent < 0)
            .addAction(0, "Pause all", pause)
            .build()
    }

    fun showFinished(context: Context, id: Long, fileName: String) = tell(context, 1000 + id.toInt(), "Download complete", fileName)

    fun showFailed(context: Context, id: Long, title: String, message: String) = tell(context, 1000 + id.toInt(), "Download failed: $title", message)

    fun showTimeout(context: Context) = tell(context, TIMEOUT_ID, "Downloads paused by Android", "Open the app and tap resume to continue.")

    /** A new version of the app itself. False when the user wants no notifications. */
    fun showUpdate(context: Context, version: String): Boolean {
        val now = choice
        if (!now.isOn || !mayPost(context)) return false
        // Made here as well: without a download, nothing has made them yet.
        createChannels(context)
        val open = PendingIntent.getActivity(
            context,
            7,
            Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_SHOW_UPDATE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = builder(context, CHANNEL_UPDATE)
            .setContentTitle("Bull Browser Beta $version is here")
            .setContentText("Tap to see what is new.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .setSilent(!now.window)
            .build()
        notify(context, UPDATE_ID, notification)
        alert(context, now)
        return true
    }

    private fun tell(context: Context, id: Int, title: String, text: String) {
        val now = choice
        if (!now.isOn || !mayPost(context)) return
        val notification = builder(context, if (now.window) CHANNEL_DONE_WINDOW else CHANNEL_DONE_QUIET)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .build()
        notify(context, id, notification)
        alert(context, now)
    }

    /** Sound and vibration as chosen, but never against the phone's own silent mode or "Do not disturb". */
    @Synchronized
    private fun alert(context: Context, now: NotificationChoice) {
        if (!now.sound && !now.vibrate) return
        val filter = context.getSystemService(NotificationManager::class.java).currentInterruptionFilter
        if (filter > NotificationManager.INTERRUPTION_FILTER_ALL) return
        // Several files that finish together make one sound.
        val time = SystemClock.elapsedRealtime()
        if (time - lastAlert < 1_500) return
        lastAlert = time
        val mode = context.getSystemService(AudioManager::class.java).ringerMode
        val usage = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        try {
            if (now.sound && mode == AudioManager.RINGER_MODE_NORMAL) {
                ringtone?.stop()
                // Null when the user has chosen "None" as the phone's notification sound.
                ringtone = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    ?.let { RingtoneManager.getRingtone(context, it) }
                    ?.apply {
                        audioAttributes = usage
                        play()
                    }
            }
            if (now.vibrate && mode != AudioManager.RINGER_MODE_SILENT) vibrate(context, usage)
        } catch (_: RuntimeException) {
            // A sound file that is gone, or a phone without a vibration motor. The notification itself is there.
        }
    }

    @Suppress("DEPRECATION") // The newer way to name the purpose needs Android 13. This one works everywhere.
    private fun vibrate(context: Context, usage: AudioAttributes) {
        val motor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            context.getSystemService(Vibrator::class.java)
        }
        // Wait 0, on 120, off 90, on 120 milliseconds. Not repeated.
        if (motor.hasVibrator()) motor.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 120, 90, 120), -1), usage)
    }

    @SuppressLint("MissingPermission")
    fun notify(context: Context, id: Int, notification: Notification) {
        if (mayPost(context)) NotificationManagerCompat.from(context).notify(id, notification)
    }

    private fun builder(context: Context, channel: String): NotificationCompat.Builder {
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_SHOW_DOWNLOADS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_download)
            .setColor(ContextCompat.getColor(context, R.color.orange))
            .setContentIntent(open)
    }
}
