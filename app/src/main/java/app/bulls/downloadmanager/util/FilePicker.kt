package app.bulls.downloadmanager.util

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/** Opens Android's file picker for a page that wants a file. Made together with [activity], as Android demands. */
class FilePicker(activity: ComponentActivity) {
    private var waiting: ValueCallback<Array<Uri>>? = null

    private val launcher = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        waiting?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
        waiting = null
    }

    fun open(intent: Intent, answer: ValueCallback<Array<Uri>>): Boolean {
        // A page waits for an answer to each question, also to an older one.
        waiting?.onReceiveValue(null)
        waiting = answer
        return try {
            launcher.launch(intent)
            true
        } catch (_: ActivityNotFoundException) {
            waiting = null
            false
        }
    }
}
