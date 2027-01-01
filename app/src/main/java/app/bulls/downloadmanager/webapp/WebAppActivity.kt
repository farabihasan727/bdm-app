package app.bulls.downloadmanager.webapp

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.MainActivity
import app.bulls.downloadmanager.browser.TabManager
import app.bulls.downloadmanager.ui.StartColors
import app.bulls.downloadmanager.ui.WebAppScreen
import app.bulls.downloadmanager.util.FilePicker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * The window of one web app. Each has its own card in the recent apps and its own pages, which are gone from the memory as
 * soon as it closes. Cookies, the ad filter and the settings are those of the browser.
 */
class WebAppActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val picker = FilePicker(this)
    private lateinit var tabs: TabManager
    @Volatile
    private var keepSound = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = appOf(intent)
        if (app == null) {
            finishAndRemoveTask()
            return
        }
        enableEdgeToEdge()
        StartColors.apply(this)
        describe(app)
        tabs = Graph.newWindow(scope, ::openInBrowser)
        tabs.attach(this)
        tabs.openFilePicker = picker::open
        tabs.openFirst(savedInstanceState?.getString(ADDRESS) ?: app.url)
        scope.launch { Graph.settings.flow.collect { keepSound = it.backgroundPlay } }
        setContent { WebAppScreen(app, tabs, ::openInBrowser, ::finishAndRemoveTask) }
    }

    /** The name and the picture for the list of recent apps. */
    private fun describe(app: WebApp) {
        val color = if (app.color == 0) 0 else app.color or 0xFF000000.toInt()
        @Suppress("DEPRECATION") // The newer builder takes no pictures.
        setTaskDescription(ActivityManager.TaskDescription(app.name, Graph.webAppMaker.iconNow(app.id), color))
    }

    private fun openInBrowser(address: String, isPrivate: Boolean) {
        startActivity(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse(address)).putExtra(MainActivity.EXTRA_PRIVATE, isPrivate).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onStart() {
        super.onStart()
        if (::tabs.isInitialized) tabs.onVisible()
    }

    override fun onPause() {
        if (::tabs.isInitialized) tabs.beforeHidden(keepSound)
        super.onPause()
    }

    override fun onStop() {
        if (::tabs.isInitialized) tabs.onHidden()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::tabs.isInitialized) tabs.current?.url?.takeIf { it.startsWith("http") }?.let { outState.putString(ADDRESS, it) }
    }

    override fun onDestroy() {
        if (::tabs.isInitialized) {
            tabs.closeWindow()
            tabs.detach(this)
        }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ADDRESS = "address"
        private const val APP = "app"

        /** The whole app is in it, so an icon on the home screen also works after the app was removed from the list. */
        fun intent(context: Context, app: WebApp): Intent =
            if (!app.hasWindow) Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse(app.url))
            else Intent(context, WebAppActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse("webapp:${app.id}")).putExtra(APP, WebApps.write(listOf(app)))

        private fun appOf(intent: Intent): WebApp? = WebApps.read(intent.getStringExtra(APP)).firstOrNull { it.url.startsWith("http") }
    }
}
