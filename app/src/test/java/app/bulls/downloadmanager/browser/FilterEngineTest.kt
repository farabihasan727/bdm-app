package app.bulls.downloadmanager.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterEngineTest {
    private fun blocks(rules: String, url: String, page: String = "news.example", type: ResourceType = ResourceType.SCRIPT): Boolean =
        FilterEngine(rules.lineSequence()).shouldBlock(url, url.substringAfter("://").substringBefore('/'), page, type)

    @Test fun `a blocked site also blocks its parts, but not names that only look alike`() {
        assertTrue(blocks("||ads.example^", "https://cdn.ads.example/a.js"))
        assertTrue(blocks("0.0.0.0 ads.example", "https://ads.example/a.js"))
        assertFalse(blocks("||ads.example^", "https://myads.example/a.js"))
    }

    @Test fun `an exception wins`() {
        assertFalse(blocks("||ads.example^\n@@||ads.example/needed.js", "https://ads.example/needed.js"))
        assertTrue(blocks("||ads.example^\n@@||ads.example/needed.js", "https://ads.example/other.js"))
    }

    @Test fun `options decide where a rule counts`() {
        assertTrue(blocks("/banner/*\$script,domain=news.example", "https://x.example/banner/1.js"))
        assertFalse(blocks("/banner/*\$script,domain=news.example", "https://x.example/banner/1.js", page = "shop.test"))
        assertFalse(blocks("/banner/*\$~script", "https://x.example/banner/1.js"))
        assertFalse(blocks("||ads.example^\$third-party", "https://ads.example/a.js", page = "ads.example"))
    }

    @Test fun `comments, hidden boxes and unknown options are no rules`() {
        val engine = FilterEngine(sequenceOf("! ads", "[Adblock Plus 2.0]", "news.example##.ad", "a#@#.ad", "a#?#.ad", "a#$#x", "/ad[0-9]+/", "||x.example^\$unknown", ""))
        assertEquals(0, engine.ruleCount)
    }
}
