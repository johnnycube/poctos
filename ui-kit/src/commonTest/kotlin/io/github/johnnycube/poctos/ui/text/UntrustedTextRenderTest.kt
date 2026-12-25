package io.github.johnnycube.poctos.ui.text

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import io.github.johnnycube.poctos.ui.theme.PoctosColors
import io.github.johnnycube.poctos.ui.theme.ThemeVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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

    /** A host or an address wraps after a dot or a colon, not inside a label, when it is longer than its line. */
    @Test
    fun aHostMayBreakAfterItsDotsAndColons() {
        val rendered = render(UntrustedString.of("garage.example.invalid:50000"), SpanStyle(), omitted = null)
        assertEquals("\u2068garage.\u200Bexample.\u200Binvalid:\u200B50000\u2069", rendered.text)
    }

    /** A list keeps its spaces as the only breaks, so an address is not split while a space would do. */
    @Test
    fun aListOrASentenceGetsNoExtraBreaks() {
        val list = "192.168.10.11, 192.168.10.12"
        assertEquals("\u2068$list\u2069", render(UntrustedString.of(list), SpanStyle(), omitted = null).text)
        val sentence = "dial tcp 10.20.0.13:50000: connect: connection refused"
        assertEquals("\u2068$sentence\u2069", render(UntrustedString.of(sentence), SpanStyle(), omitted = null).text)
    }

    @Test
    fun highlightsInAHostStillMarkTheirOwnCharacters() {
        val accent = SpanStyle(fontWeight = FontWeight.SemiBold)
        val rendered = render(UntrustedString.of("a.b.cd"), SpanStyle(), omitted = null, listOf(4..5), accent)
        // a . ZWSP b . ZWSP c d: raw 4..5 ("cd") is drawn at 7..8, one later for the isolate.
        assertEquals(AnnotatedString.Range(accent, 7, 9), rendered.spanStyles.single())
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

    /** The tint alone is about 2:1 against the ground: the weight says it too, as in a search. */
    @Test
    fun aMatchIsHeavierThanTheTextAroundIt() {
        ThemeVariant.entries.forEach { assertEquals(FontWeight.SemiBold, matchSpan(PoctosColors.of(it)).fontWeight) }
    }

    /** Not even a filter that matches anything, or the words of the escape itself, puts the match tint under an escape. */
    @Test
    fun aMatchNeverCoversAnEscape() {
        val marked = SpanStyle(fontWeight = FontWeight.Bold)
        listOf("(?s).*", "U\\+0000", ".").forEach { filter ->
            val rendered = render(UntrustedString.of("ab\u0000cd"), SpanStyle(), omitted = null, match = Regex(filter), matchStyle = marked)
            val escape = rendered.text.indexOf('‹')..rendered.text.indexOf('›')
            rendered.spanStyles.filter { it.item == marked }.forEach {
                assertTrue(it.end <= escape.first || it.start > escape.last, "$filter marks ${it.start} to ${it.end}")
            }
        }
    }
}
