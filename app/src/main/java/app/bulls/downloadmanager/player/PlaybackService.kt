package app.bulls.downloadmanager.player

import app.bulls.downloadmanager.browser.TabManager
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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.MainActivity
import app.bulls.downloadmanager.R

/** Shows the media notification and keeps the app's own player running with the screen off. */
class PlaybackService : MediaSessionService() {
    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this).apply { setSmallIcon(R.drawable.ic_music) })
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = Graph.player.session

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Graph.player.session?.let { if (!isSessionAdded(it)) addSession(it) }
        return super.onStartCommand(intent, flags, startId)
    }

    /** Music goes on when the app is wiped out of the recent apps, as in every music app. Videos and private sound stop. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = Graph.player
        if (player.isListening && player.isPlaying && player.item?.isSecret == false) return
        Graph.player.close()
        stopSelf()
    }
}

/** Keeps the sound of a web page playing with the screen off. Runs only while a page is really playing. */
class WebAudioService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
        } catch (_: IllegalStateException) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_PAUSE) {
            (source ?: Graph.tabs).pauseMedia()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Playing in the background", NotificationManager.IMPORTANCE_LOW))
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val pause = PendingIntent.getService(this, 3, Intent(this, WebAudioService::class.java).setAction(ACTION_PAUSE), flags)
        val open = PendingIntent.getActivity(this, 4, Intent(this, MainActivity::class.java), flags)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_music)
            .setColor(ContextCompat.getColor(this, R.color.orange))
            .setContentTitle("Playing in the background")
            .setContentText((source ?: Graph.tabs).playingTitle())
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(0, "Pause", pause)
            .build()
    }

    companion object {
        private const val ACTION_PAUSE = "app.bulls.PAUSE_WEB_AUDIO"
        private const val CHANNEL = "web_audio"
        private const val NOTIFICATION_ID = 3

        /** The window whose page is heard: the browser or a web app. */
        private var source: TabManager? = null

        fun start(context: Context, from: TabManager) {
            source = from
            try {
                ContextCompat.startForegroundService(context, Intent(context, WebAudioService::class.java))
            } catch (_: IllegalStateException) {
                // Android did not allow it at this moment. The page simply pauses.
            }
        }

        fun stop(context: Context, from: TabManager) {
            if (source !== from) return
            source = null
            context.stopService(Intent(context, WebAudioService::class.java))
        }
    }
}
