package app.bulls.downloadmanager.extension

import androidx.compose.runtime.Immutable
import app.bulls.downloadmanager.data.SettingsStore
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/** A script on this phone. [helpers] are the other scripts it needs, already loaded. */
@Immutable
class Extension(val id: String, val script: UserScript, val helpers: String, val isReady: Boolean, val isOn: Boolean)

/** A program for the pages of [origins]. */
class PageProgram(val script: UserScript, val code: String, val origins: Set<String>)

/** Keeps the user scripts. Each is a file, and the settings know which of them are on. */
class UserScriptStore(private val folder: File, private val http: OkHttpClient, private val settings: SettingsStore, private val packed: (String) -> String, private val scope: CoroutineScope) {
    private class Saved(val id: String, val script: UserScript, val helpers: String, val isReady: Boolean)

    private val saved = MutableStateFlow<List<Saved>?>(null)
    private val current = MutableStateFlow<List<Extension>?>(null)

    /** Null until they are read. */
    val all: StateFlow<List<Extension>?> = current

    fun start() {
        scope.launch(Dispatchers.IO) { saved.value = read() }
        scope.launch {
            combine(saved.filterNotNull(), settings.flow.map { it.extensionsOn }.distinctUntilChanged()) { list, on ->
                list.map { Extension(it.id, it.script, it.helpers, it.isReady, it.id in on) }
            }.collect { current.value = it }
        }
    }

    suspend fun awaitReady() {
        current.first { it != null }
    }

    private fun read(): List<Saved> {
        val ready = READY.mapNotNull { name -> UserScript.read(packed("$name.js"))?.let { Saved(name, it, "", true) } }
        val own = folder.listFiles().orEmpty().filter { it.name.endsWith(CODE) }.sortedBy { it.name }.mapNotNull { file ->
            val id = file.name.removeSuffix(CODE)
            UserScript.read(file.readText())?.let { Saved(id, it, File(folder, id + HELPERS).takeIf(File::exists)?.readText().orEmpty(), false) }
        }
        return ready + own
    }

    /** Loads a script, so the user can see what it is before it is installed. */
    suspend fun look(address: String): UserScript = withContext(Dispatchers.IO) {
        val link = StoreLink.of(address)
        if (link != null) AddOn.toScript(AddOnPackage.open(loadFrom(link), link.signer), link.page, Locale.getDefault().toLanguageTag())
        else UserScript.read(load(address, MOST).decodeToString()) ?: throw IOException("This file is not a user script.")
    }

    /** [id] is that of the script it replaces. Without one, a script with the same name is replaced. */
    suspend fun install(script: UserScript, id: String? = null) {
        val target = id ?: saved.value.orEmpty().firstOrNull { !it.isReady && it.script.source == script.source && (script.isAddOn || it.script.name == script.name) }?.id ?: System.currentTimeMillis().toString(36)
        withContext(Dispatchers.IO) {
            val helpers = script.needs.joinToString("\n;\n") { load(it, MOST).decodeToString() }
            folder.mkdirs()
            File(folder, target + CODE).writeText(script.code)
            File(folder, target + HELPERS).writeText(helpers)
            saved.value = read()
        }
        settings.setExtensionsOn { it + target }
    }

    suspend fun setOn(id: String, isOn: Boolean) = settings.setExtensionsOn { if (isOn) it + id else it - id }

    /** Gives back what "Undo" needs to put it there again. */
    suspend fun remove(extension: Extension): suspend () -> Unit {
        withContext(Dispatchers.IO) {
            File(folder, extension.id + CODE).delete()
            File(folder, extension.id + HELPERS).delete()
            saved.value = read()
        }
        settings.setExtensionsOn { it - extension.id }
        return {
            withContext(Dispatchers.IO) {
                File(folder, extension.id + CODE).writeText(extension.script.code)
                File(folder, extension.id + HELPERS).writeText(extension.helpers)
                saved.value = read()
            }
            if (extension.isOn) settings.setExtensionsOn { it + extension.id }
        }
    }

    /** What a page gets: one program for each script, so a mistake in one does not stop the others. */
    fun programs(skippedHosts: Set<String>): List<PageProgram> = current.value.orEmpty().filter { it.isOn }.map { extension ->
        val script = extension.script
        val about = JSONObject()
            .put("id", extension.id).put("name", script.name).put("version", script.version).put("at", script.runAt.name).put("frames", script.inFrames)
            .put("on", JSONArray(script.runsOn)).put("not", JSONArray(script.notOn)).put("skip", JSONArray(skippedHosts)).toString()
        val helpers = if (script.isAddOn) packed("addon.js") else extension.helpers
        PageProgram(script, packed("gm.js").trim() + "(Object.assign($about,{run:function($HANDED){\n" + helpers + "\n" + script.code + "\n}}));", if (script.isAddOn) UserScript.originsOf(script.places) else setOf("*"))
    }

    private fun loadFrom(link: StoreLink): ByteArray = try {
        load(link.packageAddress, MOST_PACKAGE)
    } catch (e: IOException) {
        // Most add-ons are in more than one store.
        throw IOException("The ${link.store.label} store did not send this add-on. ${e.message.orEmpty()} Try again later, or look for it in another store.", e)
    }

    private fun load(address: String, most: Long): ByteArray {
        val url = address.toHttpUrlOrNull() ?: throw IOException("This is not a web address.")
        return http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("The server answered with error ${response.code}.")
            val source = response.body.source()
            if (source.request(most + 1)) throw IOException("This is too big for a phone.")
            source.readByteArray()
        }
    }

    companion object {
        private const val CODE = ".user.js"
        private const val HELPERS = ".helpers.js"
        private const val MOST = 3_000_000L
        private const val MOST_PACKAGE = 20_000_000L

        /** In the order in which gm.js hands them over. */
        private const val HANDED = "GM_info,GM,GM_addStyle,GM_getValue,GM_setValue,GM_deleteValue,GM_listValues,GM_openInTab,GM_setClipboard,GM_log,GM_xmlhttpRequest,GM_registerMenuCommand,GM_notification,unsafeWindow"

        /** They come with the app and are off until the user wants them. */
        private val READY = listOf("ready_cookies", "ready_unstick")

        fun isScript(address: String): Boolean = address.startsWith("http") && address.substringBefore('#').substringBefore('?').endsWith(CODE)
    }
}
