package app.bulls.downloadmanager.extension

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StoreLinkTest {
    private val id = "eimadpbcbfnmbkopoojfekhnkhdbieeh"

    @Test fun `knows the pages of the three stores`() {
        assertEquals(StoreLink(Store.CHROME, id), StoreLink.of("https://chromewebstore.google.com/detail/dark-reader/$id?hl=bn"))
        assertEquals(StoreLink(Store.CHROME, id), StoreLink.of("https://chrome.google.com/webstore/detail/dark-reader/$id/reviews"))
        assertEquals(StoreLink(Store.CHROME, id), StoreLink.of("https://chromewebstore.google.com/detail/$id"))
        assertEquals(StoreLink(Store.EDGE, id), StoreLink.of("https://microsoftedge.microsoft.com/addons/detail/dark-reader/$id"))
        assertEquals(StoreLink(Store.FIREFOX, "darkreader"), StoreLink.of("https://addons.mozilla.org/en-US/firefox/addon/darkreader/?utm_source=x"))
        assertEquals(StoreLink(Store.FIREFOX, "youtube-nonstop"), StoreLink.of("https://addons.mozilla.org/android/addon/youtube-nonstop"))
    }

    @Test fun `other pages are no add-ons, whatever they are called`() {
        assertNull(StoreLink.of("https://chromewebstore.google.com/category/extensions"))
        assertNull(StoreLink.of("https://evil.example/chromewebstore.google.com/detail/a/$id"))
        assertNull(StoreLink.of("https://chromewebstore.google.com.evil.example/detail/a/$id"))
        assertNull(StoreLink.of("https://addons.mozilla.org/en-US/firefox/addon/../../x/"))
        assertNull(StoreLink.of("http://addons.mozilla.org/en-US/firefox/addon/darkreader/"))
        assertNull(StoreLink.of("darkreader"))
    }

    @Test fun `the same add-on always has the same page`() =
        assertEquals("https://addons.mozilla.org/firefox/addon/darkreader/", StoreLink.of("https://addons.mozilla.org/bn/firefox/addon/darkreader/?a=b")!!.page)
}
