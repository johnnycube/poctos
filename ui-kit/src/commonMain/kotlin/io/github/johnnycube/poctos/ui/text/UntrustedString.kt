package io.github.johnnycube.poctos.ui.text

/**
 * A string that came from a cluster or a file (names, labels, reasons, messages), prepared for display.
 *
 * Cluster strings are untrusted (decision 0001): a pod named with a right-to-left override can make `exe.txt` read as
 * `txt.exe`, a zero-width space can make two different namespaces look identical, and a control character can break a
 * row. So every such string goes through this one place: characters that change direction, hide, or control the
 * terminal are replaced by a visible `‹U+XXXX›` marker instead of being applied, and the length is capped with a count
 * of what was cut. Nothing here interprets the text, and it is never turned into a link.
 */
class UntrustedString private constructor(
    val segments: List<Segment>,
    /** Code points cut by the length cap. Shown, so a truncated value never passes for the whole one. */
    val omitted: Int,
) {
    sealed interface Segment {
        data class Plain(val text: String) : Segment

        /** A character shown as its code point instead of being rendered. */
        data class Escaped(val codePoint: Int) : Segment {
            val label: String get() = "U+" + codePoint.toString(HEX).uppercase().padStart(4, '0')
        }
    }

    val hasEscapes: Boolean get() = segments.any { it is Segment.Escaped }

    /** The text as it is drawn, without the isolation marks. For semantics and tests. */
    val visibleText: String
        get() = segments.joinToString("") { segment ->
            when (segment) {
                is Segment.Plain -> segment.text
                is Segment.Escaped -> "‹${segment.label}›"
            }
        }

    override fun equals(other: Any?): Boolean = other is UntrustedString && other.segments == segments && other.omitted == omitted

    override fun hashCode(): Int = 31 * segments.hashCode() + omitted

    override fun toString(): String = "UntrustedString($visibleText, omitted=$omitted)"

    companion object {
        /** Long enough for any Kubernetes name (253) with room for a reason; messages pass a larger cap. */
        const val DEFAULT_MAX_LENGTH: Int = 256

        private const val HEX = 16

        /**
         * Splits [raw] into plain runs and escapes. [maxLength] counts code points, an escape counting as one. Line
         * breaks are escaped unless [allowLineBreaks], because a name with a newline would fake a second row.
         */
        fun of(raw: String, maxLength: Int = DEFAULT_MAX_LENGTH, allowLineBreaks: Boolean = false): UntrustedString {
            val segments = mutableListOf<Segment>()
            val plain = StringBuilder()
            var count = 0
            var omitted = 0
            var index = 0
            while (index < raw.length) {
                val (codePoint, width) = codePointAt(raw, index)
                if (count >= maxLength) {
                    omitted++
                } else {
                    count++
                    if (mustEscape(codePoint, allowLineBreaks)) {
                        if (plain.isNotEmpty()) segments += Segment.Plain(plain.toString()).also { plain.clear() }
                        segments += Segment.Escaped(codePoint)
                    } else {
                        plain.append(raw, index, index + width)
                    }
                }
                index += width
            }
            if (plain.isNotEmpty()) segments += Segment.Plain(plain.toString())
            return UntrustedString(segments, omitted)
        }

        /** Code point and its width in chars. A lone surrogate is returned as itself, so it is escaped, not dropped. */
        internal fun codePointAt(text: String, index: Int): Pair<Int, Int> {
            val high = text[index]
            if (high.isHighSurrogate() && index + 1 < text.length && text[index + 1].isLowSurrogate()) {
                val low = text[index + 1]
                return ((high.code - 0xD800) shl 10) + (low.code - 0xDC00) + 0x10000 to 2
            }
            return high.code to 1
        }

        @Suppress("MagicNumber", "CyclomaticComplexMethod")
        internal fun mustEscape(codePoint: Int, allowLineBreaks: Boolean): Boolean = when (codePoint) {
            0x0A -> !allowLineBreaks
            in 0x00..0x1F, 0x7F, in 0x80..0x9F -> true // C0 and C1 controls, DEL
            0x00AD, 0x034F, 0x061C, 0x115F, 0x1160, 0x17B4, 0x17B5, 0x180E, 0x3164, 0xFFA0 -> true // invisible fillers
            in 0x200B..0x200F -> true // zero-width space, joiners, LRM, RLM
            in 0x2028..0x202E -> true // line and paragraph separators, bidi embeddings and overrides
            in 0x2060..0x206F -> true // word joiner, invisible operators, bidi isolates, deprecated format characters
            0xFEFF -> true // zero-width no-break space
            in 0xFFF9..0xFFFB -> true // interlinear annotation
            in 0xD800..0xDFFF -> true // lone surrogate
            in 0xE0000..0xE007F -> true // tag characters: invisible ASCII
            in 0xE0100..0xE01EF -> true // variation selectors supplement, a known smuggling channel
            else -> false
        }
    }
}
