package io.github.johnnycube.poctos.ui.text

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.untrusted_omitted
import io.github.johnnycube.poctos.ui.theme.PoctosColors
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.pluralStringResource

/** First strong isolate: the value gets its own direction and cannot reorder the text around it. */
private const val FSI = '⁨'

/** Pop directional isolate: closes [FSI]. */
private const val PDI = '⁩'

/** First code point drawn from a surrogate pair, two chars wide in the raw string. */
private const val SUPPLEMENTARY = 0x10000

/**
 * The one renderer for strings from a cluster or a file. The value is isolated with FSI…PDI so a
 * right-to-left name cannot reorder the row around it, invisible and control characters show as `‹U+XXXX›` markers in
 * a smaller mono face on the escape tint, the length is capped with a visible count of what was cut, and the text is never
 * a link.
 *
 * Screen readers and tests see the visible text without the isolation marks. Tests also see [UntrustedTextCut]: whether
 * [maxLines] cut the text off where it is drawn.
 *
 * [highlights] are ranges of [value] that matched a search, drawn semibold in the text
 * colour: the weight carries the match, not a colour. They index the raw string; an escaped character counts as
 * its own width.
 *
 * [countCut]: false for a name in a chip, which has no room for the count: the ellipsis says that it is cut, and the
 * control's description has the whole name.
 *
 * [spoken] is what a screen reader says instead, where the drawn text has short forms or separators that are read badly:
 * "3.2 gibibytes, 9 hours". It goes through the same escaping; the drawn text stays in the semantics beside it.
 *
 * [highlight] marks its matches within plain runs, for a filter the user typed, semibold on a tinted background; a match never
 * spans an escape, so the marking cannot make an escaped character look like part of the text.
 */
@Composable
fun UntrustedText(
    value: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    maxLength: Int = UntrustedString.DEFAULT_MAX_LENGTH,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.MiddleEllipsis,
    allowLineBreaks: Boolean = false,
    highlights: List<IntRange> = emptyList(),
    highlight: Regex? = null,
    countCut: Boolean = true,
    spoken: String? = null,
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    val untrusted = remember(value, maxLength, allowLineBreaks) { UntrustedString.of(value, maxLength, allowLineBreaks) }
    UntrustedText(untrusted, modifier, style, color, maxLines, overflow, highlights, highlight, countCut, spoken, onTextLayout)
}

/**
 * The whole of a text from a machine or a file, on as many lines as it takes. For what the user checks before trusting
 * it (an endpoint in the review of a talosconfig): an ellipsis there hides the label or the port that matters.
 *
 * Whole within [maxLength], which by default holds the longest address a talosconfig can name, written as a URL with a
 * port, and the sentence around it; the cap of a name ([UntrustedString.DEFAULT_MAX_LENGTH]) would cut a host of 253
 * characters. The same as pock8s's `WholeUntrustedText`.
 */
@Composable
fun WholeUntrustedText(
    value: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    maxLength: Int = WHOLE_MAX_LENGTH,
) {
    UntrustedText(value, modifier, style, color, maxLength = maxLength, maxLines = Int.MAX_VALUE, overflow = TextOverflow.Clip)
}

/** A host of 253 characters as a URL with a port, a bracketed IPv6 address, and words around: pock8s's bound. */
const val WHOLE_MAX_LENGTH: Int = 1024

@Composable
fun UntrustedText(
    value: UntrustedString,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.MiddleEllipsis,
    highlights: List<IntRange> = emptyList(),
    highlight: Regex? = null,
    countCut: Boolean = true,
    spoken: String? = null,
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    val colors = PoctosTheme.colors
    val escapeStyle = escapeSpan(PoctosTheme.type.monoSmall, colors)
    val highlightStyle = SpanStyle(color = colors.text, fontWeight = FontWeight.SemiBold)
    val omittedText = if (value.omitted > 0 && countCut) {
        pluralStringResource(Res.plurals.untrusted_omitted, value.omitted, value.omitted)
    } else {
        null
    }
    val matchStyle = matchSpan(colors)
    val rendered = remember(value, escapeStyle, omittedText, highlights, highlightStyle, highlight, matchStyle) {
        render(value, escapeStyle, omittedText, highlights, highlightStyle, highlight, matchStyle)
    }
    val drawn = value.visibleText + (omittedText?.let { " $it" } ?: "")
    val words = remember(spoken) { spoken?.let { UntrustedString.of(it, EXPANDABLE_MAX_LENGTH, allowLineBreaks = true).visibleText } }
    var cut by remember { mutableStateOf(false) }
    Text(
        text = rendered,
        modifier = modifier.clearAndSetSemantics {
            text = AnnotatedString(drawn)
            if (words != null) contentDescription = words
            this[UntrustedTextCut] = cut
        },
        style = style,
        color = color,
        maxLines = maxLines,
        // A middle ellipsis exists for one line only; a wrapped value ends in an ellipsis after its last line instead.
        overflow = if (maxLines > 1 && overflow == TextOverflow.MiddleEllipsis) TextOverflow.Ellipsis else overflow,
        softWrap = maxLines > 1,
        onTextLayout = {
            cut = it.hasVisualOverflow
            onTextLayout(it)
        },
    )
}

/** Whether an [UntrustedText] is cut off by its line limit where it is drawn; for tests of large font sizes. */
val UntrustedTextCut: SemanticsPropertyKey<Boolean> = SemanticsPropertyKey("UntrustedTextCut")

/**
 * How an escape and the count of cut characters are drawn: in [mono], on the escape tint. The tint and the brackets tell
 * them from the value's own characters, not a fainter colour: what an escape says must be read.
 */
internal fun escapeSpan(mono: TextStyle, colors: PoctosColors): SpanStyle =
    mono.toSpanStyle().copy(color = colors.text, background = colors.escapeBackground)

/** How a filter's match is drawn: the weight carries it, as the tint alone is too close to the ground to tell. */
internal fun matchSpan(colors: PoctosColors): SpanStyle = SpanStyle(background = colors.match, fontWeight = FontWeight.SemiBold)

/** Where a host or an address may wrap: drawn only, never spoken, and no untrusted text is selectable. */
private const val HOST_SEPARATORS = ".:"
private const val ZERO_WIDTH_SPACE = '\u200B'

internal fun render(
    value: UntrustedString,
    escapeStyle: SpanStyle,
    omitted: String?,
    highlights: List<IntRange> = emptyList(),
    highlightStyle: SpanStyle = SpanStyle(),
    match: Regex? = null,
    matchStyle: SpanStyle = SpanStyle(),
): AnnotatedString = buildAnnotatedString {
    append(FSI)
    // A host or an address on its own may wrap after a dot or a colon instead of inside a label. Only a value without
    // whitespace: in a list or a sentence the spaces stay the only breaks, so an address is not split where a space would do.
    val host = value.visibleText.none { it.isWhitespace() } && value.visibleText.any { it in HOST_SEPARATORS }
    // Position in the raw string, which the highlight ranges index; escapes draw longer than the character they stand for.
    var raw = 0
    value.segments.forEach { segment ->
        when (segment) {
            is UntrustedString.Segment.Plain -> {
                val start = length
                // Where each character of the segment is drawn, counted from start; the break marks shift what follows.
                val at = IntArray(segment.text.length + 1)
                segment.text.forEachIndexed { index, char ->
                    at[index] = length - start
                    append(char)
                    if (host && char in HOST_SEPARATORS && index < segment.text.lastIndex) append(ZERO_WIDTH_SPACE)
                }
                at[segment.text.length] = length - start
                highlights.forEach { range ->
                    val from = maxOf(range.first, raw)
                    val to = minOf(range.last + 1, raw + segment.text.length)
                    if (from < to) addStyle(highlightStyle, start + at[from - raw], start + at[to - raw - 1] + 1)
                }
                match?.findAll(segment.text)?.forEach { found ->
                    if (!found.range.isEmpty()) addStyle(matchStyle, start + at[found.range.first], start + at[found.range.last] + 1)
                }
                raw += segment.text.length
            }
            is UntrustedString.Segment.Escaped -> {
                withStyle(escapeStyle) { append("‹${segment.label}›") }
                raw += if (segment.codePoint >= SUPPLEMENTARY) 2 else 1
            }
        }
    }
    append(PDI)
    if (omitted != null) {
        withStyle(escapeStyle) { append(" …$omitted") }
    }
}
