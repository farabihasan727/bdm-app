package app.bulls.downloadmanager.extension

import java.io.IOException
import java.util.Base64
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Turns an add-on for Chrome, Edge or Firefox into a script for this browser. Android's page engine knows no add-ons, but
 * the part of them that works inside the pages is an ordinary program. addon.js stands in for the browser it expects.
 */
object AddOn {
    private const val MOST = 6_000_000
    private const val PHONE_YOUTUBE = "https://m.youtube.com/watch?v=1"
    private const val MOST_FILE = 300_000
    private val MESSAGE = Regex("__MSG_([\\w@]+)__")
    private val BROWSER_NAME = Regex("(?<![\\w$.])(?:globalThis|window|self)\\.(chrome|browser)(?![\\w$])")
    private val MODULE = Regex("(?:^|[;}\\n])\\s*(?:import\\s*[\\w{*\"'$]|export\\s*[\\w{*])|\\bimport\\.meta\\b")
    private val LOADS = Regex("(^|;)[ \\t]*importScripts\\(\\s*((?:[\"'][^\"'\\n]+[\"']\\s*,?\\s*)+)\\)[ \\t]*(?=;|$)", RegexOption.MULTILINE)
    private val QUOTED = Regex("[\"']([^\"']+)[\"']")
    private val OWN_FILE = Regex("(?:chrome|moz)-extension://__MSG_@@extension_id__/([^\"')\\s]+)")
    private val KINDS = mapOf("svg" to "image/svg+xml", "png" to "image/png", "gif" to "image/gif", "webp" to "image/webp", "jpg" to "image/jpeg", "css" to "text/css", "json" to "application/json", "html" to "text/html", "txt" to "text/plain", "woff2" to "font/woff2")

    /** [files] are those of the package, [page] is where it comes from, and [language] that of the phone. */
    @Throws(IOException::class)
    fun toScript(files: Map<String, ByteArray>, page: String, language: String): UserScript = try {
        Converter(files, page, language).convert()
    } catch (e: JSONException) {
        throw IOException("This add-on is damaged.", e)
    }

    private class Converter(private val files: Map<String, ByteArray>, private val page: String, private val language: String) {
        private val manifest = json(text("manifest.json"))
        private val messages = readMessages()
        private val permissions = strings(manifest, "permissions") + strings(manifest, "host_permissions")

        fun convert(): UserScript {
            val groups = manifest.optJSONArray("content_scripts").objects().filter { group -> strings(group, "matches").any { UserScript.matchToRegex(it) != null } }
                .filter { strings(it, "js").isNotEmpty() || strings(it, "css").isNotEmpty() }
            if (groups.isEmpty()) throw IOException(reason())
            val name = line(said(manifest.optString("name"))).ifEmpty { throw IOException("This add-on is damaged.") }
            val worker = background()
            val programs = groups.map(::program)
            val code = buildString {
                append("// ==UserScript==\n")
                fun say(key: String, value: String) { if (value.isNotEmpty()) append("// @").append(key).append(' ').append(value).append('\n') }
                say("name", name)
                say("description", line(said(manifest.optString("description"))))
                say("version", line(manifest.optString("version")))
                groups.flatMap { strings(it, "matches") }.distinct().filter { UserScript.matchToRegex(it) != null }.forEach { say("match", line(it)) }
                say("run-at", "document-start")
                if (groups.none { it.optBoolean("all_frames") }) append("// @noframes\n")
                say(UserScript.SOURCE, page)
                notes(worker != null, programs).forEach { say(UserScript.NOTE, it) }
                append("// ==/UserScript==\nbullsAddOn({manifest:").append(manifest)
                append(",\nmessages:").append(messages)
                append(",\nlanguage:").append(JSONObject.quote(language))
                append(",\nisFirefox:").append("addons.mozilla.org" in page)
                append(",\n").append(openFiles())
                append(",\ngroups:[").append(programs.joinToString(",\n")).append("]")
                if (worker != null) append(",\nbehind:").append(worker)
                append("});")
            }
            if (code.length > MOST) throw IOException("This add-on is too big for a phone.")
            return UserScript.read(code) ?: throw IOException("This add-on is damaged.")
        }

        private val blocks get() = permissions.any { it.startsWith("declarativeNetRequest") || it == "webRequestBlocking" || it == "webRequest" }

        /** Why an add-on without anything for the pages cannot be added. */
        private fun reason() = when {
            manifest.has("theme") -> "This is a theme for a computer browser. The colours of this browser are in the settings under Appearance."
            blocks -> "This add-on stops what pages load, which Android lets no add-on do. The ad blocker of this browser does the same job."
            else -> "This add-on works in the windows of a computer browser and not in the pages, so there is nothing of it that could run here."
        }

        private fun notes(hasWorker: Boolean, programs: List<String>) = buildList {
            val buttons = listOf("action", "browser_action", "page_action").mapNotNull(manifest::optJSONObject)
            if (buttons.any { it.has("default_popup") } || manifest.has("options_ui") || manifest.has("options_page")) add("Its own menu and settings page cannot be shown, so it runs with its standard settings.")
            if (manifest.has("background")) add(
                if (hasWorker) "A part of it works behind the pages. That is only partly possible here, so some things may not work."
                else "A part of it works behind the pages and cannot run here, so some or all of it may not work.",
            )
            val places = manifest.optJSONArray("content_scripts").objects().flatMap { strings(it, "matches") }
            if (places.any { "youtube.com/" in it } && places.mapNotNull(UserScript::matchToRegex).none { Regex(it).containsMatchIn(PHONE_YOUTUBE) }) add("It is made for YouTube's page for computers. Choose \"Desktop site\" in the menu there, or it does nothing.")
            if (blocks) add("It cannot stop what pages load. The ad blocker of this browser does that.")
            if (programs.any { "import(" in it }) add("It loads parts of itself later, which may fail here.")
        }

        private fun program(group: JSONObject): String {
            val matches = strings(group, "matches").mapNotNull(UserScript::matchToRegex)
            val not = strings(group, "exclude_matches").mapNotNull(UserScript::matchToRegex) + strings(group, "exclude_globs").map(UserScript::includeToRegex)
            val about = JSONObject().put("on", JSONArray(matches)).put("not", JSONArray(not)).put("also", JSONArray(strings(group, "include_globs").map(UserScript::includeToRegex)))
                .put("at", group.optString("run_at", "document_idle")).put("frames", group.optBoolean("all_frames"))
                .put("css", strings(group, "css").joinToString("\n") { styles(text(it)) })
            val code = strings(group, "js").joinToString("\n;\n") { named(text(it)) }
            return "Object.assign($about,{run:${function(code)}})"
        }

        /** The inner function lets a program have variables with the names that are handed over. */
        private fun function(code: String, kind: String = "function", more: String = "") = "function(chrome,browser,bulls\$chrome,bulls\$browser$more){return ($kind(){;\n$code\n}).call(window);}"

        private fun named(code: String) = code.replace(BROWSER_NAME) { "bulls$" + it.groupValues[1] }

        private fun background(): String? {
            val about = manifest.optJSONObject("background") ?: return null
            val names = about.optString("service_worker").takeIf { it.isNotEmpty() }?.let(::listOf) ?: strings(about, "scripts")
            if (names.isEmpty() || names.any { file(it) == null }) return null
            var isWhole = true
            val code = names.joinToString("\n;\n") { text(it) }.replace(LOADS) { found ->
                found.groupValues[1] + "\n" + QUOTED.findAll(found.groupValues[2]).joinToString("\n;\n") { one ->
                    file(one.groupValues[1])?.decodeToString() ?: "".also { isWhole = false }
                } + "\n"
            }
            if (!isWhole || "importScripts(" in code || MODULE.containsMatchIn(code)) return null
            return function(named(code), if (about.optString("type") == "module") "async function" else "function", ",self,globalThis")
        }

        /** What a page may load from the add-on. Programs run as they are, everything else becomes an address with its content. */
        private fun openFiles(): String {
            val rules = (manifest.optJSONArray("web_accessible_resources") ?: JSONArray()).let { list ->
                (0 until list.length()).flatMap { at -> list.optJSONObject(at)?.let { strings(it, "resources") } ?: listOf(list.optString(at)) }
            }.map { Regex(it.removePrefix("/").split("*").joinToString(".*", transform = Regex::escape)) }
            val open = files.filterKeys { name -> rules.any { it.matches(name) } }
            val programs = open.filterKeys { it.endsWith(".js") && !it.endsWith(".min.js.map") }.filterValues { !MODULE.containsMatchIn(it.decodeToString()) }
            val others = JSONObject()
            open.forEach { (name, bytes) -> addressOf(name, bytes)?.let { others.put(name, it) } }
            return "programs:{" + programs.entries.joinToString(",\n") { (name, bytes) -> JSONObject.quote(name) + ":function(){\n" + bytes.decodeToString().removePrefix("\uFEFF") + "\n}" } + "},\nfiles:" + others
        }

        private fun addressOf(name: String, bytes: ByteArray): String? {
            val kind = KINDS[name.substringAfterLast('.').lowercase()] ?: return null
            return if (bytes.size > MOST_FILE) null else "data:$kind;base64," + Base64.getEncoder().encodeToString(bytes)
        }

        private fun styles(css: String) = css.replace(OWN_FILE) { found -> file(found.groupValues[1])?.let { addressOf(found.groupValues[1], it) } ?: found.value }

        private fun file(name: String) = files[name.removePrefix("./").trimStart('/')]

        private fun text(name: String) = file(name)?.decodeToString()?.removePrefix("\uFEFF") ?: throw IOException("This add-on is damaged: a part of it is missing.")

        /** Authors may write notes into these files, which are not allowed in JSON. */
        private fun json(text: String) = JSONObject(text.replace(Regex("(?m)^\\s*//.*$"), ""))

        private fun readMessages(): JSONObject {
            val all = JSONObject()
            val own = manifest.optString("default_locale").ifEmpty { "en" }
            // Later ones replace earlier ones, so the best comes last.
            listOf(own, language.substringBefore('-'), language.replace('-', '_')).distinct().forEach { place ->
                val part = file("_locales/$place/messages.json")?.decodeToString()?.removePrefix("\uFEFF")?.let(::json) ?: return@forEach
                part.keys().forEach { key -> all.put(key.lowercase(), part.get(key)) }
            }
            return all
        }

        private fun said(text: String) = text.replace(MESSAGE) { messages.optJSONObject(it.groupValues[1].lowercase())?.optString("message").orEmpty() }

        /** In one line, or the author could write orders for this browser into the name. */
        private fun line(text: String) = text.replace(Regex("[\\s\\p{Cntrl}\u2028\u2029\u0085]+"), " ").replace("==", "=").trim().take(300)

        private fun strings(from: JSONObject, key: String): List<String> = from.optJSONArray(key)?.let { list -> (0 until list.length()).mapNotNull { list.opt(it) as? String } }.orEmpty()
        private fun JSONArray?.objects(): List<JSONObject> = this?.let { list -> (0 until list.length()).mapNotNull(list::optJSONObject) }.orEmpty()
    }
}
