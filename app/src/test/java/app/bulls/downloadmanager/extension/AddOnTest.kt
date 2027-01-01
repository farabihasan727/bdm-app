package app.bulls.downloadmanager.extension

import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AddOnTest {
    private val page = "https://addons.mozilla.org/firefox/addon/one/"

    private fun made(manifest: String, vararg files: Pair<String, String>) =
        AddOn.toScript(mapOf("manifest.json" to manifest.toByteArray(), "c.css" to ByteArray(0)) + files.associate { it.first to it.second.toByteArray() }, page, "en")

    private val simple = """{"manifest_version":3,"name":"One","version":"1.2","description":"Does it","content_scripts":[
        {"matches":["https://*.video.example/*"],"exclude_matches":["https://music.video.example/*"],"js":["/a.js","b.js"],"css":["c.css"],"run_at":"document_start"}]}"""

    @Test fun `becomes a script for the same pages`() {
        val script = made(simple, "a.js" to "var x = 1", "b.js" to "go(x)", "c.css" to "p{color:red}")
        assertEquals("One", script.name)
        assertEquals("1.2", script.version)
        assertEquals("Does it", script.description)
        assertEquals(page, script.source)
        assertEquals(RunAt.START, script.runAt)
        assertFalse(script.inFrames)
        assertTrue(script.isFor("https://www.video.example/watch?v=1"))
        assertFalse(script.isFor("https://other.example/"))
        assertTrue(script.code.contains("var x = 1") && script.code.contains("p{color:red}"))
        assertTrue(script.notes.isEmpty())
    }

    @Test fun `reads the names in the language of the phone, then in that of the author`() {
        val manifest = simple.replace("\"One\"", "\"__MSG_appName__\"").replace("Does it", "__MSG_gone__").replace("{\"manifest_version\"", "{\"default_locale\":\"en\",\"manifest_version\"")
        val script = made(
            manifest, "a.js" to "", "b.js" to "", "_locales/en/messages.json" to """{"appname":{"message":"Eins"}}""",
        )
        assertEquals("Eins", script.name)
        assertEquals("", script.description)
    }

    @Test fun `an author cannot add pages through the name`() {
        val script = made(simple.replace("\"One\"", "\"One\\n// @match *://*/*\\u2028// @match *://*/*\""), "a.js" to "", "b.js" to "")
        assertFalse(script.isFor("https://other.example/"))
    }

    @Test fun `comments in the description are allowed`() =
        assertEquals("One", made("\uFEFF  // made by hand\n$simple", "a.js" to "", "b.js" to "").name)

    @Test fun `says what will not work`() {
        val script = made(
            simple.dropLast(1) + ""","permissions":["webRequest"],"action":{"default_popup":"p.html"},"background":{"service_worker":"w.js","type":"module"}}""",
            "a.js" to "", "b.js" to "", "w.js" to "import {a} from './x.js'; a()",
        )
        assertEquals(3, script.notes.size)
        assertFalse(script.code.contains("from './x.js'"))
    }

    @Test fun `says when it only knows YouTube's page for computers`() {
        val files = arrayOf("a.js" to "", "b.js" to "")
        assertTrue(made(simple.replace("*.video.example", "www.youtube.com"), *files).notes.single().contains("Desktop site"))
        assertTrue(made(simple.replace("*.video.example", "*.youtube.com"), *files).notes.isEmpty())
    }

    @Test fun `the part behind the pages runs along where that is possible`() {
        val script = made(simple.dropLast(1) + ""","background":{"service_worker":"w.js"}}""", "a.js" to "", "b.js" to "", "w.js" to "importScripts('l.js');\nwork()", "l.js" to "function work(){}")
        assertTrue(script.code.contains("function work(){}"))
        assertTrue(script.code.contains("work()"))
        assertFalse(script.code.contains("importScripts('l.js')"))
    }

    @Test fun `what has nothing for pages is refused with a reason`() {
        val blocker = assertThrows(IOException::class.java) { made("""{"name":"B","version":"1","permissions":["declarativeNetRequest"]}""") }
        assertTrue(blocker.message!!.contains("ad blocker"))
        assertThrows(IOException::class.java) { made("""{"name":"T","version":"1","theme":{}}""") }
        assertThrows(IOException::class.java) { made("""{"name":"N","version":"1"}""") }
        assertThrows(IOException::class.java) { made("no json") }
        assertThrows(IOException::class.java) { AddOn.toScript(emptyMap(), page, "en") }
        // The file it names is not in the package.
        assertThrows(IOException::class.java) { made(simple) }
    }

    @Test fun `files a page may ask for come along`() {
        val script = made(simple.dropLast(1) + ""","web_accessible_resources":[{"resources":["inject/*.js","d.json"],"matches":["<all_urls>"]}]}""", "a.js" to "", "b.js" to "", "inject/x.js" to "inner()", "d.json" to "{}", "secret.js" to "hidden()")
        assertTrue(script.code.contains("inner()"))
        assertFalse(script.code.contains("hidden()"))
    }

    @Test fun `the browser's names are found wherever an author looks for them`() {
        val script = made(simple, "a.js" to "globalThis.chrome?.runtime?.id; window.browser; self.chrome.storage; my.window.chromed", "b.js" to "")
        assertTrue(script.code.contains("bulls\$chrome?.runtime?.id; bulls\$browser; bulls\$chrome.storage; my.window.chromed"))
    }

    @Test fun `only pages it is for have to carry it`() {
        assertEquals(setOf("https://*.video.example", "https://video.example", "http://a.example"), UserScript.originsOf(listOf("https://*.video.example/*", "http://a.example/x*")))
        assertEquals(setOf("*"), UserScript.originsOf(listOf("https://a.example/*", "<all_urls>")))
        assertEquals(setOf("*"), UserScript.originsOf(listOf("/regex/")))
        assertEquals(setOf("*"), UserScript.originsOf(emptyList()))
        assertEquals(setOf("http://a.example", "https://a.example"), UserScript.originsOf(listOf("*://a.example/*")))
    }

    @Test fun `is still the same after it was saved`() {
        val script = made(simple, "a.js" to "1", "b.js" to "2")
        assertEquals(script, UserScript.read(script.code))
        assertEquals("1.2", JSONObject(simple).getString("version"))
    }
}
