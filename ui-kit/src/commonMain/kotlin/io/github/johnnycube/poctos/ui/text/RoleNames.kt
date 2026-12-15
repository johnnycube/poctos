package io.github.johnnycube.poctos.ui.text

import androidx.compose.runtime.Composable
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.role_names_more
import io.github.johnnycube.poctos.ui.text.UntrustedString.Segment
import org.jetbrains.compose.resources.pluralStringResource

/** Characters of a name as it is shown, its marks included. Longer than any role of Talos; what is cut shows as "…". */
private const val ROLE_NAME_MAX = 64

/** How many names that are no role of Talos are shown: a certificate may hold thousands. */
private const val OTHER_NAMES_MAX = 8

/**
 * The roles of a certificate in one line, for the sentences and fields that name them: "os:reader, custom and 3 more". The
 * certificate may say anything in their place, see [roleNames].
 */
@Composable
fun roleNamesText(names: List<String>): String {
    val (shown, more) = roleNames(names)
    val listed = shown.joinToString(", ")
    return if (more == 0) listed else pluralStringResource(Res.plurals.role_names_more, more, listed, more)
}

/** [shown] is ready for a sentence; [more] names are left out, none of them a role Talos knows. */
internal data class RoleNames(val shown: List<String>, val more: Int)

/**
 * Prepares the organizations of a certificate for display (P2-32). Each is untrusted text ([UntrustedString]), so it cannot
 * turn the sentence around it, hide in it or fill the screen, and beyond that
 *
 * - a role Talos gives rights for is never left out: those come first, all of them, then the names that look like a role,
 *   then the rest, of which only [OTHER_NAMES_MAX] are shown;
 * - a name that could pass for something else in a list, with a comma, a blank or a bracket, stands in “quotes”;
 * - a blank that does not show as one blank is marked by its code point, as is a quote or bracket of this function's own;
 * - a run of such signs is one mark with their number, so that no run pushes the rest of the name, a role, out of sight;
 * - two names that look the same once cut are numbered.
 */
internal fun roleNames(names: List<String>): RoleNames {
    val (talos, others) = names.partition { TalosRole.asTalosReads(it) != null }
    val ordered = others.sortedBy { !it.startsWith("os:") }
    val seen = mutableMapOf<String, Int>()
    val shown = (talos + ordered.take(OTHER_NAMES_MAX)).map { name ->
        val text = roleName(name)
        val count = seen.getOrElse(text) { 0 } + 1
        seen[text] = count
        if (count == 1) text else "$text ($count)"
    }
    return RoleNames(shown, (ordered.size - OTHER_NAMES_MAX).coerceAtLeast(0))
}

private fun roleName(name: String): String {
    val signs = codePoints(name)
    // Nothing but blanks beside the role, which are two marks at most.
    val whole = TalosRole.asTalosReads(name) != null
    var quoted = false
    var index = 0
    val text = StringBuilder()
    while (index < signs.size && (whole || text.length < ROLE_NAME_MAX)) {
        var end = index
        while (end < signs.size && signs.isHidden(end)) end++
        if (end > index) {
            text.append(mark(signs.subList(index, end)))
            index = end
        } else {
            val sign = signs[index++]
            if (sign > Char.MAX_VALUE.code) {
                text.append((((sign - 0x10000) shr 10) + 0xD800).toChar()).append((((sign - 0x10000) and 0x3FF) + 0xDC00).toChar())
            } else {
                text.append(sign.toChar())
                if (!sign.toChar().isLetterOrDigit() && sign.toChar() !in PLAIN_SIGNS) quoted = true
            }
        }
    }
    val closed = if (quoted) "“$text”" else text.toString()
    return if (index < signs.size) "$closed…" else closed
}

private fun codePoints(text: String): List<Int> = buildList {
    var index = 0
    while (index < text.length) {
        val (codePoint, width) = UntrustedString.codePointAt(text, index)
        add(codePoint)
        index += width
    }
}

/** "‹U+0020›" for one sign, "‹U+0020 ×70›" for the same again and again, "‹U+0020… ×70›" for one and others after it. */
private fun mark(signs: List<Int>): String {
    val first = Segment.Escaped(signs.first()).label
    if (signs.size == 1) return "‹$first›"
    return if (signs.all { it == signs.first() }) "‹$first ×${signs.size}›" else "‹$first… ×${signs.size}›"
}

/** Whether the sign at [index] is marked. A single blank between two signs that show is seen; any other blank is not. */
private fun List<Int>.isHidden(index: Int): Boolean {
    val sign = this[index]
    if (sign != SPACE) return isUnseen(sign) || sign <= Char.MAX_VALUE.code && sign.toChar() in MARKED
    fun shows(at: Int) = getOrNull(at).let { it != null && it != SPACE && !isUnseen(it) }
    return !shows(index - 1) || !shows(index + 1)
}

private const val SPACE = 0x20

/**
 * Drawn as nothing or as a blank, or a control. Beyond [UntrustedString]'s and Unicode's white space: braille's empty cell,
 * the variation selectors, and outside the first plane the controls of shorthand and music and the plane of tags. By code
 * point, since no bundled font has them.
 */
@Suppress("MagicNumber")
private fun isUnseen(codePoint: Int): Boolean = UntrustedString.mustEscape(codePoint, allowLineBreaks = false) ||
    codePoint <= Char.MAX_VALUE.code && codePoint.toChar().isWhitespace() ||
    codePoint == 0x2800 || codePoint in 0xFE00..0xFE0F || codePoint in 0x180B..0x180F ||
    codePoint in 0x1BCA0..0x1BCA3 || codePoint in 0x1D173..0x1D17A || codePoint in 0xE0000..0xE0FFF

/** What this function writes itself: a name cannot forge a mark or the end of its quotes. */
private val MARKED = setOf('‹', '›', '“', '”')

/** In a role's name these need no quotes. */
private val PLAIN_SIGNS = setOf(':', '-', '_', '.', '/', '@')
