package app.bulls.downloadmanager.extractor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundOptionsTest {
    private fun info(vararg formats: String) = MediaInfoParser.parse("""{"title":"Song","duration":100,"formats":[${formats.joinToString()}]}""", "https://example.com/v")[0]
    private val film = """{"format_id":"137","ext":"mp4","vcodec":"avc1","acodec":"none","height":1080,"width":1920,"tbr":4000,"url":"https://x/1"}"""
    private val small = """{"format_id":"139","ext":"m4a","vcodec":"none","acodec":"mp4a.40.5","abr":49,"tbr":49,"filesize":600000}"""
    private val m4a = """{"format_id":"140","ext":"m4a","vcodec":"none","acodec":"mp4a.40.2","abr":129.5,"tbr":129.5,"filesize":1600000}"""
    private val opus = """{"format_id":"251","ext":"webm","vcodec":"none","acodec":"opus","abr":141,"tbr":141,"filesize":1700000}"""

    @Test fun `the best original sound of each kind comes first, without a loss`() {
        val sounds = info(film, small, m4a, opus).sounds
        assertEquals(listOf("opus" to 141, "m4a" to 130), sounds.filter { it.isOriginal }.map { it.container to it.kbps })
        assertEquals(1_700_000L, sounds.first().bytes)
        assertTrue(sounds.first().formatSpec.startsWith("251/"))
    }

    @Test fun `MP3 is there in high quality as well`() =
        assertEquals(listOf(320, 192, 128), info(film, m4a).sounds.filter { it.container == "mp3" }.map { it.kbps })

    @Test fun `a site that only has whole videos still offers the sound`() {
        val sounds = info("""{"format_id":"18","ext":"mp4","vcodec":"avc1","acodec":"mp4a.40.2","height":360,"tbr":500,"url":"https://x/1"}""").sounds
        assertTrue(sounds.none { it.isOriginal })
        assertEquals("mp3", sounds.first().container)
    }

    @Test fun `a silent video has no sound to offer`() = assertEquals(emptyList<SoundOption>(), info(film).sounds)

    @Test fun `an original is not changed on its way, and an MP3 gets its quality`() {
        val info = info(film, m4a)
        val tasks = LinkTaskBuilder(info, null, null, false)
        val original = tasks.sound(info.sounds.first { it.isOriginal })
        assertTrue(original.audioOnly)
        assertEquals(0, original.audioKbps)
        assertEquals("Song.m4a", original.fileName)
        assertEquals(320, tasks.sound(info.sounds.first { it.container == "mp3" }).audioKbps)
    }
}
