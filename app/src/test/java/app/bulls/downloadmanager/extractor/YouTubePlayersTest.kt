package app.bulls.downloadmanager.extractor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubePlayersTest {
    @Test fun `YouTube is asked the fast way first, other sites only once`() {
        assertEquals(YouTubePlayers.FAST, YouTubePlayers.orderFor("https://m.youtube.com/watch?v=1").first())
        assertEquals(null, YouTubePlayers.orderFor("https://youtu.be/1")[1])
        assertEquals(listOf<String?>(null), YouTubePlayers.orderFor("https://notyoutube.com/1"))
    }

    @Test fun `whatever stops the fast way, the usual one is tried`() {
        assertTrue(YouTubePlayers.mayTryNext(YouTubePlayers.FAST, "Sign in to confirm your age"))
        assertTrue(YouTubePlayers.mayTryNext(null, "HTTP Error 403: Forbidden"))
        assertFalse(YouTubePlayers.mayTryNext(null, "This video is private"))
    }

    @Test fun `without a network no other way helps`() =
        assertFalse(YouTubePlayers.mayTryNext(YouTubePlayers.FAST, "Unable to download webpage: [Errno 7] No address associated with hostname"))
}
