package app.bulls.downloadmanager.webapp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.webkit.WebView
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.toColorInt
import app.bulls.downloadmanager.browser.PopupGuard
import app.bulls.downloadmanager.util.hostOf
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/** What a site says about itself. [icon] fills a whole home screen tile. */
class SiteLook(val name: String, val url: String, val color: Int, val icon: Bitmap)

/** Makes an app out of a website: finds its name and picture, keeps them, and puts the icon on the home screen. */
class WebAppMaker(private val context: Context, private val http: OkHttpClient, private val script: () -> String) {
    private val folder = File(context.filesDir, "webapps")

    suspend fun look(view: WebView, address: String): SiteLook {
        val answer = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { done -> view.evaluateJavascript(script()) { done.resume(it) } }
        }
        val agent = withContext(Dispatchers.Main) { view.settings.userAgentString }
        return withContext(Dispatchers.IO) {
            val page = json((JSONTokener(answer ?: "null").nextValue() as? String).orEmpty())
            val manifestUrl = page.optString("manifest")
            val manifest = json(load(manifestUrl, agent, 500_000)?.decodeToString().orEmpty())
            val icons = iconsOf(manifest, manifestUrl) + iconsOf(page, address) + listOfNotNull(address.toHttpUrlOrNull()?.resolve("/favicon.ico")).map { SiteIcon("$it", 0) }
            val name = (manifest.optString("short_name").ifBlank { manifest.optString("name") }.ifBlank { page.optString("name") }.ifBlank { hostOf(address).removePrefix("www.") }).trim().take(40)
            // Only an address of the same site, or the icon would open something else than what the user sees.
            val start = manifestUrl.toHttpUrlOrNull()?.resolve(manifest.optString("start_url"))?.toString()?.takeIf { manifest.optString("start_url").isNotBlank() && PopupGuard.sameSite(hostOf(it), hostOf(address)) }
            val color = colorOf(page.optString("color").ifBlank { manifest.optString("theme_color") })
            val picture = SiteIcons.bestFirst(icons).take(6).firstNotNullOfOrNull { icon -> load(icon.url, agent, 2_000_000)?.let(::decode)?.let { it to icon.isMaskable } }
            SiteLook(name, start ?: address, color, tile(picture?.first, picture?.second == true, name, color))
        }
    }

    private fun iconsOf(from: JSONObject, base: String): List<SiteIcon> {
        val list = from.optJSONArray("icons") ?: return emptyList()
        return (0 until minOf(list.length(), 30)).mapNotNull { at ->
            val icon = list.optJSONObject(at) ?: return@mapNotNull null
            val url = base.toHttpUrlOrNull()?.resolve(icon.optString("src")) ?: return@mapNotNull null
            val purpose = icon.optString("purpose")
            if (purpose == "monochrome") null else SiteIcon("$url", SiteIcons.sizeOf(icon.optString("sizes")), "maskable" in purpose)
        }
    }

    private fun json(text: String): JSONObject = try {
        JSONObject(text)
    } catch (_: JSONException) {
        JSONObject()
    }

    private fun colorOf(text: String): Int = try {
        text.trim().toColorInt() or OPAQUE
    } catch (_: IllegalArgumentException) {
        0
    } catch (_: StringIndexOutOfBoundsException) {
        0
    }

    private fun load(url: String, agent: String, most: Long): ByteArray? {
        val address = url.toHttpUrlOrNull() ?: return null
        return try {
            http.newCall(Request.Builder().url(address).header("User-Agent", agent).build()).execute().use { response ->
                val source = response.body.source()
                // Nothing a site sends may fill the memory.
                if (!response.isSuccessful || source.request(most + 1)) null else source.readByteArray()
            }
        } catch (_: IOException) {
            null
        }
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        val longest = maxOf(size.outWidth, size.outHeight)
        if (longest < SMALLEST) return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit((longest / TILE).coerceAtLeast(1)) })
    }

    /** Android cuts its own shape out of the middle two thirds. What lies around them only shows while the icon moves. */
    private fun tile(icon: Bitmap?, isMaskable: Boolean, name: String, color: Int): Bitmap {
        val tile = createBitmap(TILE, TILE)
        val canvas = Canvas(tile)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (icon == null) {
            val back = if (color != 0) color else LETTER_COLORS[Math.floorMod(name.hashCode(), LETTER_COLORS.size)]
            canvas.drawColor(back)
            paint.color = if (isBright(back)) Color.BLACK else Color.WHITE
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = TILE * 0.34f
            canvas.drawText(name.take(1).uppercase(), TILE / 2f, TILE / 2f - (paint.ascent() + paint.descent()) / 2, paint)
            return tile
        }
        val corner = icon.getPixel(1, 1)
        val isFull = Color.alpha(corner) == 255
        canvas.drawColor(if (isFull) corner else Color.WHITE)
        val part = if (isMaskable) 1f else if (isFull) 0.68f else 0.48f
        val scale = TILE * part / maxOf(icon.width, icon.height)
        val width = icon.width * scale
        val height = icon.height * scale
        canvas.drawBitmap(icon, null, RectF((TILE - width) / 2, (TILE - height) / 2, (TILE + width) / 2, (TILE + height) / 2), paint)
        return tile
    }

    private fun isBright(color: Int) = Color.red(color) * 0.3 + Color.green(color) * 0.59 + Color.blue(color) * 0.11 > 160

    private fun iconFile(id: String) = File(folder, "${id.filter(Char::isLetterOrDigit)}.png")

    suspend fun iconOf(id: String): Bitmap? = withContext(Dispatchers.IO) { iconNow(id) }

    /** From the phone's storage at once. Only for a small thing such as the picture in the recent apps. */
    fun iconNow(id: String): Bitmap? = iconFile(id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    suspend fun keepIcon(id: String, icon: Bitmap): Unit = withContext(Dispatchers.IO) {
        folder.mkdirs()
        iconFile(id).outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** False when the home screen of this phone does not take icons from apps. Android asks the user itself. */
    fun putOnHomeScreen(app: WebApp, icon: Bitmap): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
        val shortcut = ShortcutInfoCompat.Builder(context, "web-${app.id}")
            .setShortLabel(app.name)
            .setIcon(IconCompat.createWithAdaptiveBitmap(icon))
            .setIntent(WebAppActivity.intent(context, app))
            .build()
        return ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
    }

    private companion object {
        const val TILE = 432
        const val SMALLEST = 48
        const val OPAQUE = 0xFF000000.toInt()
        val LETTER_COLORS = intArrayOf(0xFF1E5AA8.toInt(), 0xFF8A3B12.toInt(), 0xFF2E6B3A.toInt(), 0xFF6A3A8C.toInt(), 0xFF9A2A4A.toInt(), 0xFF2A5F6B.toInt())
    }
}
