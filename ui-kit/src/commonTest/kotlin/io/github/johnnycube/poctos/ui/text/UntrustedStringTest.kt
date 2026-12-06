package io.github.johnnycube.poctos.ui.text

import io.github.johnnycube.poctos.ui.text.UntrustedString.Segment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UntrustedStringTest {
    @Test
    fun plainNamesPassUnchanged() {
        val clean = UntrustedString.of("api-7d9f8-x2k4q")
        assertEquals(listOf(Segment.Plain("api-7d9f8-x2k4q")), clean.segments)
        assertFalse(clean.hasEscapes)
        assertEquals(0, clean.omitted)
        assertEquals("api-7d9f8-x2k4q", clean.visibleText)
    }

    @Test
    fun bidiOverridesAreShownInsteadOfApplied() {
        // "Trojan source": a right-to-left override would make `exe.txt` render as `txt.exe`.
        val text = UntrustedString.of("invoice‮txt.exe")
        assertEquals(listOf(Segment.Plain("invoice"), Segment.Escaped(0x202E), Segment.Plain("txt.exe")), text.segments)
        assertEquals("invoice‹U+202E›txt.exe", text.visibleText)
        assertTrue(text.hasEscapes)
    }

    @Test
    fun everyIsolateEmbeddingAndMarkIsEscaped() {
        val controls = listOf(0x061C, 0x200E, 0x200F, 0x202A, 0x202B, 0x202C, 0x202D, 0x202E, 0x2066, 0x2067, 0x2068, 0x2069)
        controls.forEach { code ->
            val text = UntrustedString.of("a" + code.toChar() + "b")
            assertEquals(Segment.Escaped(code), text.segments[1], "U+${code.toString(16)}")
        }
    }

    @Test
    fun zeroWidthAndInvisibleCharactersAreEscaped() {
        val invisible = listOf(0x00AD, 0x034F, 0x180E, 0x200B, 0x200C, 0x200D, 0x2060, 0x2061, 0x2062, 0x2063, 0x2064, 0xFEFF, 0x3164)
        invisible.forEach { code ->
            assertEquals(Segment.Escaped(code), UntrustedString.of("a" + code.toChar() + "b").segments[1], "U+${code.toString(16)}")
        }
    }

    @Test
    fun controlCharactersAndLineBreaksAreEscapedInSingleLineText() {
        val text = UntrustedString.of("a\u0000b\nc\u007Fd\u009Be ")
        assertEquals(
            listOf(0x0000, 0x000A, 0x007F, 0x009B, 0x2028),
            text.segments.filterIsInstance<Segment.Escaped>().map { it.codePoint },
        )
    }

    @Test
    fun multiLineTextKeepsNewlinesButNotOtherControls() {
        val text = UntrustedString.of("first\nsecond\r\tthird", allowLineBreaks = true)
        assertEquals(
            listOf(Segment.Plain("first\nsecond"), Segment.Escaped(0x0D), Segment.Escaped(0x09), Segment.Plain("third")),
            text.segments,
        )
    }

    @Test
    fun unicodeTagCharactersCannotSmuggleHiddenText() {
        // U+E0041 is TAG LATIN CAPITAL LETTER A, invisible in most fonts.
        val tag = "ok\uDB40\uDC41"
        assertEquals(listOf(Segment.Plain("ok"), Segment.Escaped(0xE0041)), UntrustedString.of(tag).segments)
        assertEquals("ok‹U+E0041›", UntrustedString.of(tag).visibleText)
    }

    @Test
    fun aLoneSurrogateIsEscapedAsWhatItIs() {
        assertEquals(listOf(Segment.Plain("a"), Segment.Escaped(0xD800), Segment.Plain("b")), UntrustedString.of("a\uD800b").segments)
    }

    @Test
    fun emojiAndOtherScriptsAreNotTouched() {
        val text = UntrustedString.of("café-ü-日本-עברית-🚀")
        assertFalse(text.hasEscapes)
    }

    @Test
    fun longValuesAreCappedAndSayHowMuchIsMissing() {
        val text = UntrustedString.of("x".repeat(300), maxLength = 100)
        assertEquals(listOf(Segment.Plain("x".repeat(100))), text.segments)
        assertEquals(200, text.omitted)
    }

    @Test
    fun theCapCountsCodePointsAndEscapesAlike() {
        val text = UntrustedString.of("ab‮cd", maxLength = 3)
        assertEquals(listOf(Segment.Plain("ab"), Segment.Escaped(0x202E)), text.segments)
        assertEquals(2, text.omitted)
    }
}
