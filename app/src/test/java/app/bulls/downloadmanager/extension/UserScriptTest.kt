package app.bulls.downloadmanager.extension

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UserScriptTest {
    private fun script(vararg lines: String, body: String = "alert(1)") =
        (listOf("// ==UserScript==") + lines.map { "// @$it" } + listOf("// ==/UserScript==", body)).joinToString("\n")

    @Test fun `reads what a script says about itself`() {
        val read = UserScript.read(
            script(
                "name         Big  player", "name:bn  বড়", "description  Makes it bigger", "version 1.2", "match  https://video.example/*",
                "exclude *://video.example/private*", "run-at document-start", "noframes", "require https://cdn.example/a.js", "grant GM_addStyle", "grant GM_xmlhttpRequest", "grant none",
            ),
        )!!
        assertEquals("Big  player", read.name)
        assertEquals("Makes it bigger", read.description)
        assertEquals("1.2", read.version)
        assertEquals(listOf("https://video.example/*"), read.places)
        assertEquals(RunAt.START, read.runAt)
        assertEquals(false, read.inFrames)
        assertEquals(listOf("https://cdn.example/a.js"), read.needs)
        assertEquals(listOf("GM_xmlhttpRequest"), read.missing)
        assertEquals(true, read.isFor("https://video.example/watch?v=1#top"))
        assertEquals(false, read.isFor("https://video.example/private/1"))
    }

    @Test fun `also reads files from Windows and with a mark at the start`() {
        val read = UserScript.read("\uFEFF" + script("name A", "match *://a.example/*").replace("\n", "\r\n"))!!
        assertEquals("A", read.name)
        assertEquals(true, read.isFor("http://a.example/"))
        assertEquals(RunAt.END, read.runAt)
    }

    @Test fun `a file that is no script, or runs nowhere, is not accepted`() {
        assertNull(UserScript.read("alert(1)"))
        assertNull(UserScript.read(script("match *://a.example/*")))
        assertNull(UserScript.read(script("name A")))
        assertNull(UserScript.read(script("name A", "match nonsense")))
    }

    private fun matches(pattern: String, address: String) = Regex(UserScript.matchToRegex(pattern)!!).containsMatchIn(address)

    @Test fun `a star before the site means all its parts, and not sites that end alike`() {
        assertEquals(true, matches("*://*.example.com/*", "https://m.example.com/x"))
        assertEquals(true, matches("*://*.example.com/*", "http://example.com/"))
        assertEquals(true, matches("*://*.example.com/*", "https://example.com:8080/a"))
        assertEquals(false, matches("*://*.example.com/*", "https://notexample.com/"))
        assertEquals(false, matches("*://*.example.com/*", "https://evil.test/?https://a.example.com/"))
        assertEquals(false, matches("https://example.com/a*", "https://exampleXcom/abc"))
        assertEquals(true, matches("<all_urls>", "https://anything.example/"))
        assertNull(UserScript.matchToRegex("example.com"))
    }

    @Test fun `older rules are looser`() {
        fun fits(pattern: String, address: String) = Regex(UserScript.includeToRegex(pattern)).containsMatchIn(address)
        assertEquals(true, fits("http*://news.example/*", "https://news.example/1"))
        assertEquals(true, fits("*", "https://news.example/1"))
        assertEquals(true, fits("/^https:\\/\\/news\\.(example|test)\\//", "https://news.test/1"))
        assertEquals(true, fits("https://www.google.tld/search*", "https://www.google.co.uk/search?q=a"))
        assertEquals(false, fits("https://news.example/a", "https://news.example/abc"))
    }

    @Test fun `a broken regular expression does not stop the others`() {
        val read = UserScript.read(script("name A", "include /[/", "include https://a.example/*"))!!
        assertEquals(true, read.isFor("https://a.example/1"))
    }
}
