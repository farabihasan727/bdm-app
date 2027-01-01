package app.bulls.downloadmanager.util

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import app.bulls.downloadmanager.BuildConfig
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Gives the installed app itself to someone else, as the file BDM.apk. */
object AppSharing {
    private const val FOLDER = "shared_app"
    private const val NAME = "Bull-Browser.apk"
    private const val APK_TYPE = "application/vnd.android.package-archive"
    private const val SPARE = 50L * 1024 * 1024

    /** What Android's share menu gets. When the file cannot be made, it is a short text. */
    suspend fun intent(context: Context): Intent = withContext(Dispatchers.IO) {
        val send = Intent(Intent.ACTION_SEND)
        try {
            val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", copyOfApp(context))
            send.setType(APK_TYPE).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) {
            ErrorLog.add("Share the app", e)
            send.setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Bull Browser Beta is an ad-free browser and video downloader for Android: https://github.com/${BuildConfig.REPOSITORY}/releases/latest")
        }
        Intent.createChooser(send, "Share the app")
    }

    /** Android does not let other apps read the installed file, so they get a copy with a clear name. */
    private fun copyOfApp(context: Context): File {
        val info = context.applicationInfo
        // An app from a store can be split into several files. One of them alone could not be installed.
        if (!info.splitSourceDirs.isNullOrEmpty()) throw IOException("The app is installed in several parts.")
        return copy(File(info.sourceDir), File(context.cacheDir, FOLDER))
    }

    fun copy(app: File, folder: File): File {
        val target = File(folder, NAME)
        if (target.length() == app.length() && target.lastModified() >= app.lastModified() && target.exists()) return target
        if (!folder.exists() && !folder.mkdirs()) throw IOException("The phone's storage could not be written.")
        target.delete()
        if (folder.usableSpace < app.length() + SPARE) throw IOException("There is not enough free space.")
        val part = File(folder, "$NAME.part")
        try {
            app.copyTo(part, overwrite = true)
            if (part.length() != app.length() || !part.renameTo(target)) throw IOException("The app could not be copied.")
        } finally {
            part.delete()
        }
        return target
    }

    /** The copy is as large as the app. It is not needed after the next start. */
    fun deleteCopy(context: Context) {
        File(context.cacheDir, FOLDER).deleteRecursively()
    }
}
