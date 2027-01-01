package app.bulls.downloadmanager.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Test

class AddressTypingTest {
    private val url = "https://en.wikipedia.org/wiki/Bull"
    private val name = "en.wikipedia.org"
    private val typing = AddressTyping().apply { begin(url, name) }

    @Test fun `the whole link is selected at the start`() {
        assertEquals(TextFieldValue(url, TextRange(0, url.length)), typing.value)
    }

    @Test fun `the tap that opens the field does not bring the short name back`() {
        typing.change(TextFieldValue(name, TextRange(5)))
        typing.change(TextFieldValue(name, TextRange(6)))
        assertEquals(TextFieldValue(url, TextRange(0, url.length)), typing.value)
    }

    @Test fun `typing replaces the link`() {
        typing.change(TextFieldValue("b", TextRange(1)))
        assertEquals("b", typing.value.text)
    }

    @Test fun `later the name can be typed like anything else`() {
        typing.change(TextFieldValue("en.wikipedia.or"))
        typing.change(TextFieldValue(name))
        assertEquals(name, typing.value.text)
    }

    @Test fun `after clearing, the field stays empty until something is typed`() {
        typing.clear()
        assertEquals("", typing.value.text)
        typing.change(TextFieldValue(name))
        assertEquals(name, typing.value.text)
    }

    @Test fun `the link of the page is no search, and moving the cursor in it neither`() {
        assertEquals("", typing.filter)
        typing.change(TextFieldValue(url, TextRange(4)))
        assertEquals("", typing.filter)
        typing.change(TextFieldValue("bull", TextRange(4)))
        assertEquals("bull", typing.filter)
    }

    @Test fun `a search can be taken over for more words`() {
        typing.refine("bull")
        assertEquals(TextFieldValue("bull ", TextRange(5)), typing.value)
        assertEquals("bull ", typing.filter)
    }
}
