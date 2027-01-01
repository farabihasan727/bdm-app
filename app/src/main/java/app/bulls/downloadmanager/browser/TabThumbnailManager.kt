package app.bulls.downloadmanager.browser

import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.PixelCopy
import android.view.View
import app.bulls.downloadmanager.util.hostOf
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Small pictures of the open pages, for the tab switcher. One picture needs about 300 KB, and the memory they share is
 * limited, so many tabs cannot fill it. Pictures of incognito tabs are never taken, in memory or on the phone.
 */
class TabThumbnailManager(cacheDir: File, private val scope: CoroutineScope) {
    private val folder = File(cacheDir, "tab_thumbs")
    private val memory = object : LruCache<Long, Bitmap>(MEMORY_BYTES) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount
    }
    private val disk = Mutex()
    private val mainThread by lazy { Handler(Looper.getMainLooper()) }

    /**
     * Takes a picture of the top of what [tab] shows now. Main thread only, and only for a page that is on the screen. The
     * graphics chip copies it while the user goes on. Drawing the page a second time took a noticeable moment, so that is
     * done only when the app has just left the screen and nobody waits.
     */
    fun capture(tab: BrowserTab, isOnScreen: Boolean = true) {
        val view = tab.webView ?: return
        if (tab.incognito || tab.url.isEmpty() || !view.isAttachedToWindow || view.width == 0 || view.height == 0) return
        // Still white, or an error. An older picture is better.
        if (tab.progress < HALF_LOADED || tab.problem != null) return
        val scale = WIDTH / view.width.toFloat()
        val height = (view.height * scale).toInt().coerceIn(1, MAX_HEIGHT)
        if (isOnScreen && copyFromScreen(tab, view, height, scale)) return
        val picture = try {
            Bitmap.createBitmap(WIDTH, height, Bitmap.Config.RGB_565).also { bitmap ->
                val canvas = Canvas(bitmap)
                canvas.drawColor(Color.WHITE)
                canvas.scale(scale, scale)
                canvas.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat())
                view.draw(canvas)
            }
        } catch (_: RuntimeException) {
            return // The page cannot be drawn. Its card shows a placeholder.
        } catch (_: OutOfMemoryError) {
            return
        }
        remember(tab, picture)
    }

    /** False when this is not possible, for example because the window is just being made. */
    private fun copyFromScreen(tab: BrowserTab, view: View, height: Int, scale: Float): Boolean {
        val window = generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }.firstNotNullOfOrNull { it as? Activity }?.window ?: return false
        val place = IntArray(2).also(view::getLocationInWindow)
        val area = Rect(place[0], place[1], place[0] + view.width, place[1] + minOf(view.height, (height / scale).toInt()))
        val address = tab.url
        return try {
            val picture = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.RGB_565)
            PixelCopy.request(window, area, picture, { result ->
                // The page can have changed in the meantime. Then the picture would get a wrong name.
                if (result == PixelCopy.SUCCESS && tab.url == address) remember(tab, picture)
            }, mainThread)
            true
        } catch (_: IllegalArgumentException) {
            false // The window has nothing to copy yet.
        } catch (_: OutOfMemoryError) {
            false
        }
    }

    /** Puts a picture back, for a tab the user closed by mistake. */
    fun remember(tab: BrowserTab, picture: Bitmap) {
        memory.put(tab.id, picture)
        tab.pictureNumber++
        save(pageFile(tab.url), picture, Bitmap.CompressFormat.JPEG)
    }

    fun inMemory(tab: BrowserTab): Bitmap? = memory.get(tab.id)

    suspend fun load(tab: BrowserTab): Bitmap? {
        if (tab.incognito || tab.url.isEmpty()) return null
        inMemory(tab)?.let { return it }
        return read(pageFile(tab.url), Bitmap.Config.RGB_565)?.also { memory.put(tab.id, it) }
    }

    /** Keeps the site's own small icon. It arrives from the page while it loads. */
    fun setIcon(tab: BrowserTab, icon: Bitmap) {
        val small = if (icon.width > ICON_SIZE) Bitmap.createScaledBitmap(icon, ICON_SIZE, ICON_SIZE, true) else icon
        tab.icon = small
        if (!tab.incognito && tab.url.isNotEmpty()) save(iconFile(tab.url), small, Bitmap.CompressFormat.PNG)
    }

    suspend fun loadIcon(tab: BrowserTab): Bitmap? =
        tab.icon ?: if (tab.incognito || tab.url.isEmpty()) null else read(iconFile(tab.url), Bitmap.Config.ARGB_8888)

    /** For the start page. Null before the first visit. */
    suspend fun iconOf(url: String): Bitmap? = read(iconFile(url), Bitmap.Config.ARGB_8888)

    /** Forgets the picture of a closed tab. Its file goes with the next [deleteAllExcept]. */
    fun forget(tab: BrowserTab) {
        memory.remove(tab.id)
    }

    /** Deletes the pictures of pages that are not open any more. The small icons of [knownUrls] stay for the start page. */
    suspend fun deleteAllExcept(openUrls: List<String>, knownUrls: List<String>) = withContext(Dispatchers.IO) {
        val keep = openUrls.filter { it.isNotEmpty() }.flatMapTo(HashSet()) { listOf(pageFile(it).name, iconFile(it).name) }
        knownUrls.distinctBy(::hostOf).mapTo(keep) { iconFile(it).name }
        disk.withLock { folder.listFiles().orEmpty().filter { it.name !in keep }.forEach { it.delete() } }
    }

    private fun save(target: File, picture: Bitmap, format: Bitmap.CompressFormat) {
        scope.launch(Dispatchers.IO) {
            disk.withLock {
                val temporary = File(folder, target.name + ".tmp")
                try {
                    folder.mkdirs()
                    temporary.outputStream().use { picture.compress(format, QUALITY, it) }
                    temporary.renameTo(target)
                } catch (_: IOException) {
                    temporary.delete() // The phone is full. The picture still works until the app closes.
                }
            }
        }
    }

    private suspend fun read(file: File, colors: Bitmap.Config): Bitmap? = withContext(Dispatchers.IO) {
        disk.withLock {
            if (file.exists()) BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inPreferredConfig = colors }) else null
        }
    }

    // Addresses can hold private text, so the file names do not show them.
    private fun pageFile(url: String) = File(folder, "page_" + hash(url))
    private fun iconFile(url: String) = File(folder, "icon_" + hash(hostOf(url)))
    private fun hash(text: String) =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    private companion object {
        const val WIDTH = 360
        const val MAX_HEIGHT = 430
        const val ICON_SIZE = 64
        const val QUALITY = 75
        const val HALF_LOADED = 50
        const val MEMORY_BYTES = 8 * 1024 * 1024
    }
}
