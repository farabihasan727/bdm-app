package app.bulls.downloadmanager.webapp

import org.junit.Assert.assertEquals
import org.junit.Test

class WebAppTest {
    private val mail = WebApp("a1", "Mail; work\nand\thome", "https://mail.example/?a=1&b=2", 0xFF336699.toInt(), false, true, 40)
    private val news = WebApp("b2", "খবর", "https://news.example/")

    @Test fun `what is saved comes back, also with odd names`() {
        assertEquals(listOf(mail, news), WebApps.read(WebApps.write(listOf(mail, news))))
        assertEquals(emptyList<WebApp>(), WebApps.read(WebApps.write(emptyList())))
    }

    @Test fun `damaged lines are left out`() {
        assertEquals(emptyList<WebApp>(), WebApps.read(null))
        assertEquals(listOf(news), WebApps.read("nonsense\n" + WebApps.write(listOf(news))))
    }

    @Test fun `adding a site again replaces it`() {
        val renamed = news.copy(id = "c3", name = "News")
        assertEquals(listOf(renamed, mail), WebApps.with(listOf(news, mail), renamed))
        assertEquals(listOf(news, mail), WebApps.with(listOf(news), mail))
    }
}
