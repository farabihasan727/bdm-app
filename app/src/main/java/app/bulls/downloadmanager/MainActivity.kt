package app.bulls.downloadmanager

import android.Manifest
import android.app.PictureInPictureParams
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import app.bulls.downloadmanager.ui.BullsRoot
import app.bulls.downloadmanager.ui.Section
import app.bulls.downloadmanager.ui.VideoState
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var section by mutableStateOf(Section.BROWSER)
    private var inPip by mutableStateOf(false)
    private var video = VideoState()
    private var started = false
    @Volatile
    private var keepSound = true
    private var settingsJob: Job? = null
    private var pickedFiles: ValueCallback<Array<Uri>>? = null

    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        pickedFiles?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
        pickedFiles = null
    }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val tabs = Graph.tabs
        tabs.attach(this)
        tabs.openFilePicker = { intent, callback ->
            pickedFiles?.onReceiveValue(null)
            pickedFiles = callback
            try {
                filePicker.launch(intent)
                true
            } catch (_: ActivityNotFoundException) {
                pickedFiles = null
                false
            }
        }
        tabs.blockServiceWorkerAds()
        if (savedInstanceState == null) handle(intent)
        Graph.scope.launch { tabs.restore() }
        followSettings()
        setContent { BullsRoot(section, { section = it }, ::askDownloadPermission, inPip, ::onVideoState) }
    }

    override fun onStart() {
        super.onStart()
        started = true
        Graph.tabs.onVisible()
        Graph.player.setPictureEnabled(true)
        Graph.scope.launch { Graph.downloads.startServiceIfNeeded() }
    }

    override fun onPause() {
        Graph.tabs.beforeHidden(keepSound)
        super.onPause()
    }

    override fun onStop() {
        started = false
        Graph.tabs.onHidden()
        // Whoever picks up the phone next must not find the vault open.
        Graph.vaultLock.lock()
        Graph.passwordLock.lock()
        if (Graph.player.item?.isSecret == true) Graph.player.close()
        if (keepSound) Graph.player.setPictureEnabled(false) else Graph.player.pause()
        super.onStop()
    }

    /** Follows the "background sound" setting while this screen exists. */
    private fun followSettings() {
        settingsJob = Graph.scope.launch { Graph.settings.flow.collect { keepSound = it.backgroundPlay } }
    }

    /** Someone who presses "louder" wants to hear the video, so a muted one gets its sound back. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val player = Graph.player
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP && player.item != null && player.motion.isMuted) player.motion.mute(false)
        return super.onKeyDown(keyCode, event)
    }

    // region Floating window

    private fun onVideoState(state: VideoState) {
        video = state
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                setPictureInPictureParams(pipParams())
            } catch (_: IllegalStateException) {
                // This phone has no floating window.
            }
        }
    }

    private fun pipParams(): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder().setAspectRatio(if (video.isWide) Rational(16, 9) else Rational(9, 16))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setAutoEnterEnabled(video.canFloat)
        return builder.build()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12 and later do this by themselves through setAutoEnterEnabled.
        if (video.canFloat && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            try {
                enterPictureInPictureMode(pipParams())
            } catch (_: IllegalStateException) {
                // This phone has no floating window.
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        if (!isInPictureInPictureMode && !started) {
            // The floating window was closed, not enlarged. That means "stop".
            Graph.player.pause()
            Graph.tabs.pauseMedia()
        }
    }

    // endregion

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onDestroy() {
        settingsJob?.cancel()
        Graph.tabs.detach(this)
        super.onDestroy()
    }

    private fun handle(intent: Intent) {
        when (intent.action) {
            ACTION_SHOW_DOWNLOADS -> section = Section.DOWNLOADS
            Intent.ACTION_SEND -> {
                section = Section.LINK
                val url = Graph.linkCatcher.sharedLink(intent)
                if (url != null) Graph.links.fetch(url, null, null) else Graph.links.showError("The shared text has no link in it.")
            }
            Intent.ACTION_VIEW -> intent.dataString?.takeIf { it.startsWith("http") }?.let {
                section = Section.BROWSER
                Graph.tabs.newTab(it)
            }
        }
    }

    /** Asks for what a download needs: notifications on Android 13+, storage on Android 8 and 9. */
    private fun askDownloadPermission() {
        val needed = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> Manifest.permission.POST_NOTIFICATIONS
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> Manifest.permission.WRITE_EXTERNAL_STORAGE
            else -> return
        }
        if (ContextCompat.checkSelfPermission(this, needed) != PackageManager.PERMISSION_GRANTED) permission.launch(needed)
    }

    companion object {
        const val ACTION_SHOW_DOWNLOADS = "app.bulls.SHOW_DOWNLOADS"
        const val ACTION_SHOW_PLAYER = "app.bulls.SHOW_PLAYER"
    }
}
