package app.bulls.downloadmanager.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class PageLogTest {
    private fun request(n: Int) = PageRequest("https://a.example/$n", "GET", RequestKind.DATA, false)

    @Test fun `keeps only the newest, so a busy page cannot fill the memory`() {
        val log = PageLog()
        repeat(PageLog.MOST + 20) { log.add(request(it)); log.add(ConsoleLine(LineKind.INFO, "$it")) }
        assertEquals(PageLog.MOST, log.requests.value.size)
        assertEquals("https://a.example/${PageLog.MOST + 19}", log.requests.value.last().address)
        assertEquals("20", log.console.value.first().text)
    }

    @Test fun `another page starts from the beginning`() {
        val log = PageLog()
        log.add(request(1))
        log.add(ConsoleLine(LineKind.ERROR, "old"))
        val page = PageRequest("https://b.example/", "GET", RequestKind.PAGE, false)
        log.startPage(page)
        assertEquals(listOf(page), log.requests.value)
        assertEquals(emptyList<ConsoleLine>(), log.console.value)
    }

    @Test fun `clearing the console leaves the network alone`() {
        val log = PageLog()
        log.add(request(1))
        log.add(ConsoleLine(LineKind.INFO, "a"))
        log.clearConsole()
        assertEquals(0, log.console.value.size)
        assertEquals(1, log.requests.value.size)
    }

    @Test fun `knows what is loaded from what the page accepts, else from the name`() {
        assertEquals(RequestKind.PICTURE, RequestKind.of("https://a.example/x", "image/avif,image/webp,*/*;q=0.8"))
        assertEquals(RequestKind.STYLE, RequestKind.of("https://a.example/x?v=.js", "text/css,*/*;q=0.1"))
        assertEquals(RequestKind.PAGE, RequestKind.of("https://a.example/frame", "text/html,application/xhtml+xml"))
        assertEquals(RequestKind.SCRIPT, RequestKind.of("https://a.example/app.JS?v=3", "*/*"))
        assertEquals(RequestKind.FONT, RequestKind.of("https://a.example/f.woff2", null))
        assertEquals(RequestKind.MEDIA, RequestKind.of("https://a.example/clip.mp4#t=1", "*/*"))
        assertEquals(RequestKind.DATA, RequestKind.of("https://a.example/api/list", "application/json"))
    }
}
