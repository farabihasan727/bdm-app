package app.bulls.downloadmanager.browser

import android.webkit.WebView.HitTestResult
import org.junit.Assert.assertEquals
import org.junit.Test

class LongPressTest {
    @Test fun `links and pictures open the menu`() {
        assertEquals(LongPress("https://a.example", null), LongPress.of(HitTestResult.SRC_ANCHOR_TYPE, "https://a.example"))
        assertEquals(LongPress(null, "https://a.example/1.png"), LongPress.of(HitTestResult.IMAGE_TYPE, "https://a.example/1.png"))
        assertEquals(LongPress(null, "https://a.example/1.png"), LongPress.of(HitTestResult.SRC_IMAGE_ANCHOR_TYPE, "https://a.example/1.png"))
    }

    @Test fun `plain text stays with Android, which selects it`() {
        assertEquals(null, LongPress.of(HitTestResult.UNKNOWN_TYPE, null))
        assertEquals(null, LongPress.of(HitTestResult.EDIT_TEXT_TYPE, null))
        assertEquals(null, LongPress.of(HitTestResult.SRC_ANCHOR_TYPE, null))
    }
}
