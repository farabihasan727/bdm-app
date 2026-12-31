package app.bulls.downloadmanager.extractor

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.textclassifier.TextClassifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.bulls.downloadmanager.util.findUrl
import java.security.MessageDigest

/** Notices links that come from outside: shared by another app, or copied before this app was opened. */
class ShareAndClipboardHandler(private val context: Context) {
    private val clipboard = context.getSystemService(ClipboardManager::class.java)
    private val store = context.getSharedPreferences("clipboard", Context.MODE_PRIVATE)
    private var lastCopied = 0L

    /** A copied link that was not offered before. */
    var offered by mutableStateOf<String?>(null)

    /** The link inside shared text. Titles and captions around it are ignored. */
    fun sharedLink(intent: Intent): String? {
        val url = findUrl(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
        // Many people copy a link and share it too. One question is enough.
        if (url != null) markOffered(url)
        return url
    }

    /**
     * Android 10 and later let an app read the clipboard only while its window is in front, so this is called when the
     * window gets the focus. The description is looked at first, because reading the text itself makes Android 12 and
     * later show a "pasted from clipboard" message.
     */
    fun onWindowFocused(enabled: Boolean) {
        if (!enabled) return
        val about = clipboard.primaryClipDescription ?: return
        if (about.timestamp != 0L && about.timestamp == lastCopied) return
        lastCopied = about.timestamp
        if (!mayHoldLink(about)) return
        val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.take(4_000)?.toString() ?: return
        val url = findUrl(text) ?: return
        if (store.getString("last", null) == hash(url)) return
        markOffered(url)
        offered = url
    }

    private fun mayHoldLink(about: ClipDescription): Boolean {
        if (about.label == OWN_LABEL || !about.hasMimeType("text/*")) return false
        if (about.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return false // A password, for example.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return about.classificationStatus != ClipDescription.CLASSIFICATION_COMPLETE || about.getConfidenceScore(TextClassifier.TYPE_URL) > 0f
    }

    /** Only a fingerprint is stored, so the last copied address cannot be read from the phone. */
    private fun markOffered(url: String) = store.edit().putString("last", hash(url)).apply()

    private fun hash(text: String) =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(12).joinToString("") { "%02x".format(it) }

    companion object {
        /** Marks text that this app copied itself. */
        const val OWN_LABEL = "BULL DOWNLOAD MANAGER"
    }
}
