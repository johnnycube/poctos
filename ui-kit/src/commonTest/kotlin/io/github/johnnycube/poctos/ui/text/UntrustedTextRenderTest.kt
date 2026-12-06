package io.github.johnnycube.poctos.ui.text

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import kotlin.test.Test
import kotlin.test.assertEquals

/** The bidi isolation of [UntrustedText]. Screenshots cannot cover it: the bundled fonts have no right-to-left script. */
class UntrustedTextRenderTest {
    @Test
    fun rightToLeftTextIsIsolatedAndKeptAsItIs() {
        val rendered = render(UntrustedString.of("שלום-api"), SpanStyle(), omitted = null)
        assertEquals("⁨שלום-api⁩", rendered.text)
    }

    @Test
    fun escapesStayInsideTheIsolateAndTheOmittedCountOutside() {
        val rendered = render(UntrustedString.of("a‮bc", maxLength = 2), SpanStyle(), omitted = "1 more")
        assertEquals("⁨a‹U+202E›⁩ …1 more", rendered.text)
    }

    @Test
    fun highlightsMarkTheMatchedCharactersOfTheRawString() {
        val accent = SpanStyle(fontWeight = FontWeight.SemiBold)
        val rendered = render(UntrustedString.of("kube-system"), SpanStyle(), omitted = null, listOf(0..0, 5..7), accent)
        // The isolate opens the text, so every range sits one char later.
        assertEquals(listOf(AnnotatedString.Range(accent, 1, 2), AnnotatedString.Range(accent, 6, 9)), rendered.spanStyles)
    }

    @Test
    fun highlightsAfterAnEscapeStillMarkTheirOwnCharacters() {
        val accent = SpanStyle(fontWeight = FontWeight.SemiBold)
        val escape = SpanStyle(fontWeight = FontWeight.Normal)
        val rendered = render(UntrustedString.of("a\u200Bbc"), escape, omitted = null, listOf(2..3), accent)
        assertEquals("\u2068a‹U+200B›bc\u2069", rendered.text)
        assertEquals(AnnotatedString.Range(accent, 10, 12), rendered.spanStyles.single { it.item == accent })
    }

    @Test
    fun highlightsMarkMatchesInPlainRunsOnly() {
        val marked = SpanStyle(fontWeight = FontWeight.Bold)
        val value = UntrustedString.of("error\u0000error ok")
        val rendered = render(value, SpanStyle(), omitted = null, match = Regex("error"), matchStyle = marked)
        val spans = rendered.spanStyles.filter { it.item == marked }.map { rendered.text.substring(it.start, it.end) }
        assertEquals(listOf("error", "error"), spans)
        assertEquals("⁨error‹U+0000›error ok⁩", rendered.text)
    }
}
