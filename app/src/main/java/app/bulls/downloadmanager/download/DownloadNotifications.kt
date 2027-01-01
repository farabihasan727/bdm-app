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
import android.provider.Settings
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
 * Android never lets an app change the sound or vibration of a channel after it was made. So there is one channel for each
 * way the switches in the menu can stand, made when it is first needed. An app that plays the sound by itself is not heard
 * on many phones, because Android and the makers of phones stop sounds from apps in the background.
 */
object DownloadNotifications {
    const val PROGRESS_ID = 1
    private const val TIMEOUT_ID = 2
    private const val UPDATE_ID = 900
    private const val CHANNEL_PROGRESS = "progress"
    private const val CHANNEL_PROGRESS_QUIET = "progress_quiet"

    /** Made its own sound, which no switch could turn off. */
    private const val CHANNEL_OLD = "done"

    /** Follows the settings. Kept here because a service has to show its notification before any setting can be read. */
    @Volatile
    var choice = NotificationChoice()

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
        val open = PendingIntent.getActivity(
            context,
            7,
            Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_SHOW_UPDATE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = builder(context, channel(context, Kind.UPDATE, now))
            .setContentTitle("BDM $version is here")
            .setContentText("Tap to see what is new.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        notify(context, UPDATE_ID, notification)
        return true
    }

    private fun tell(context: Context, id: Int, title: String, text: String) {
        val now = choice
        if (!now.isOn || !mayPost(context)) return
        val notification = builder(context, channel(context, Kind.DONE, now))
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .build()
        notify(context, id, notification)
    }

    /**
     * The channel for what the switches say now. Android makes the sound and the vibration itself, so they also come when
     * the app is in the background, and the phone's silent mode and "Do not disturb" are respected.
     */
    private fun channel(context: Context, kind: Kind, now: NotificationChoice): String {
        val id = channelId(kind, now)
        val importance = when {
            now.window -> NotificationManager.IMPORTANCE_HIGH
            // The lowest one that Android lets make a sound. It does not open a window.
            now.sound || now.vibrate -> NotificationManager.IMPORTANCE_DEFAULT
            else -> NotificationManager.IMPORTANCE_LOW
        }
        val traits = listOfNotNull("window".takeIf { now.window }, "sound".takeIf { now.sound }, "vibration".takeIf { now.vibrate })
        val channel = NotificationChannel(id, kind.label + if (traits.isEmpty()) ", quiet" else ", with ${traits.joinToString(" and ")}", importance)
        if (now.sound) {
            val usage = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            channel.setSound(Settings.System.DEFAULT_NOTIFICATION_URI, usage)
        } else {
            channel.setSound(null, null)
        }
        // Wait 0, on 120, off 90, on 120 milliseconds. A pattern also switches the vibration on, so "off" comes after it.
        if (now.vibrate) channel.vibrationPattern = longArrayOf(0, 120, 90, 120)
        channel.enableVibration(now.vibrate)
        // Does nothing when it is there already. What the user changed in Android's own settings stays.
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        return id
    }

    /** The two without sound and vibration keep the names they had before there were others. */
    fun channelId(kind: Kind, now: NotificationChoice): String =
        kind.id + (if (now.window) kind.window else "_quiet") + (if (now.sound) "_sound" else "") + (if (now.vibrate) "_vibrate" else "")

    /** Why a finished download makes no sound although the switch is on. Null when nothing on the phone stands in its way. */
    fun whySilent(context: Context, now: NotificationChoice): Silence? {
        if (!now.isOn || !now.sound || !mayPost(context)) return null
        val manager = context.getSystemService(NotificationManager::class.java)
        val made = manager.getNotificationChannel(channel(context, Kind.DONE, now))
        val audio = context.getSystemService(AudioManager::class.java)
        return when {
            made != null && (made.importance < NotificationManager.IMPORTANCE_DEFAULT || made.sound == null) -> Silence.BLOCKED
            audio.ringerMode != AudioManager.RINGER_MODE_NORMAL || audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION) == 0 -> Silence.PHONE
            manager.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL -> Silence.DO_NOT_DISTURB
            else -> null
        }
    }

    enum class Kind(val id: String, val window: String, val label: String) {
        DONE("done", "_window", "Finished downloads"),
        UPDATE("app_updates", "", "App Updates"),
    }

    enum class Silence { BLOCKED, PHONE, DO_NOT_DISTURB }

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
