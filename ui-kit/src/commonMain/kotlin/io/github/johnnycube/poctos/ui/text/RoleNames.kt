package io.github.johnnycube.poctos.ui.text

import androidx.compose.runtime.Composable
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.role_names_more
import io.github.johnnycube.poctos.ui.text.UntrustedString.Segment
import org.jetbrains.compose.resources.pluralStringResource

/** Longer than any role Talos has; what is cut shows as "…". */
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
    val prepared = UntrustedString.of(name, ROLE_NAME_MAX)
    var quoted = false
    val text = buildString {
        for ((index, segment) in prepared.segments.withIndex()) {
            when (segment) {
                is Segment.Escaped -> append("‹${segment.label}›")
                is Segment.Plain -> segment.text.forEachIndexed { at, char ->
                    // A single blank between two characters shows; one at an end of the name, or beside another, does not.
                    val edge = at == 0 && index == 0 || at == segment.text.lastIndex && index == prepared.segments.lastIndex
                    val hidden = if (char == ' ') edge || segment.text.getOrNull(at - 1) == ' ' else char.isBlank() || char in MARKED
                    if (hidden) append("‹${Segment.Escaped(char.code).label}›") else append(char)
                    if (!hidden && !char.isLetterOrDigit() && !char.isSurrogate() && char !in PLAIN_SIGNS) quoted = true
                }
            }
        }
    }
    val closed = if (quoted) "“$text”" else text
    return if (prepared.omitted > 0) "$closed…" else closed
}

/**
 * Drawn as nothing or as a blank. Beyond Unicode's white space, by code point since no bundled font has them: braille's
 * empty cell and the variation selectors.
 */
@Suppress("MagicNumber")
private fun Char.isBlank(): Boolean = isWhitespace() || code == 0x2800 || code in 0xFE00..0xFE0F || code in 0x180B..0x180F

/** What this function writes itself: a name cannot forge a mark or the end of its quotes. */
private val MARKED = setOf('‹', '›', '“', '”')

/** In a role's name these need no quotes. */
private val PLAIN_SIGNS = setOf(':', '-', '_', '.', '/', '@')
