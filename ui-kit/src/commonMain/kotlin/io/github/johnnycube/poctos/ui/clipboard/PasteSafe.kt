package io.github.johnnycube.poctos.ui.clipboard

/**
 * [text] without the control characters a terminal acts on, for every copy of the app; ported from pock8s, as its rules
 * are shared. A log line or a value from a machine can carry escape sequences, and a copy usually ends in a shell: ESC
 * starts sequences that recolour, retitle or hide text, a carriage return lets a line overwrite what precedes it, and
 * some terminals take U+009B for ESC `[`. So DEL, the C1 controls and every C0 control except tab and line feed go,
 * which multi-line text needs. A Windows line end becomes a line feed, and a lone carriage return a space, so the words
 * on either side of it stay apart.
 *
 * Returns [text] itself when it holds none of them, which is nearly always.
 */
fun pasteSafe(text: String): String {
    if (text.none(::isUnsafe)) return text
    return buildString(text.length) {
        text.forEachIndexed { index, char ->
            when {
                char.code == CR -> if (text.getOrNull(index + 1)?.code != LF) append(' ')
                !isUnsafe(char) -> append(char)
            }
        }
    }
}

private fun isUnsafe(char: Char): Boolean = when (char.code) {
    TAB, LF -> false
    else -> char.code < FIRST_PRINTABLE || char.code in DEL..LAST_C1
}

// Code points rather than char literals, as in pock8s and `LogCopy`: the characters themselves are not for the source.
private const val TAB = 0x09
private const val LF = 0x0A
private const val CR = 0x0D
private const val FIRST_PRINTABLE = 0x20
private const val DEL = 0x7F
private const val LAST_C1 = 0x9F
