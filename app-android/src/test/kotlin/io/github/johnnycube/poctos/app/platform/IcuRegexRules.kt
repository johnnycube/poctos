package io.github.johnnycube.poctos.app.platform

import io.github.johnnycube.poctos.domain.testing.ShippedSources
import java.io.File

/**
 * What Android's regex engine refuses or reads otherwise than the JDK's. `java.util.regex.Pattern` on Android is ICU's
 * engine behind the JDK's API (`com.android.icu.util.regex.PatternNative`), and a pattern it refuses throws
 * `PatternSyntaxException` where the JVM tests compiled it without a word: the D1 crash of pock8s's device walk, a bare
 * `}` in its `SecretSealing.PLACEHOLDER`, failed the whole object's class initialisation. So every regex literal of the shipped
 * code is walked here by these rules, which are stricter than either engine where the two differ or where a construct
 * came to ICU only in some Android release:
 *
 * - a `}` or `]` outside a character class must be escaped (ICU refuses a bare `}`; the walk's crash points at it, past
 *   the `[^}]` before it, which ICU took);
 * - a `{` must open a quantifier, `{n}`, `{n,}` or `{n,m}`, after something it can repeat;
 * - no `\p{…}` or `\P{…}`: `\p{Alpha}` and the other POSIX names are ASCII in the JDK and Unicode in ICU, and the
 *   `java…`, `Is…` and `In…` forms are the JDK's;
 * - no `\h`, `\H`, `\v`, `\R`, `\X`, `\N{…}` or `\b{…}`: ICU has them only from some release on, or reads them otherwise;
 * - inline flags only `i`, `m`, `s` and `x`: `(?d)`, `(?u)`, `(?U)` and `(?c)` are the JDK's (`UNICODE_CHARACTER_CLASS`
 *   is refused on Android);
 * - a lookbehind holds no unbounded quantifier (`*`, `+`, `{n,}`): ICU needs a bounded length;
 * - in a character class no `&&` and no `--`: ICU reads `--` as a set difference, and its intersection is written
 *   otherwise; no `]` first in a class;
 * - a named group's name is ASCII letters and digits, starting with a letter (the same in both since Android 8);
 * - a back reference names a group the pattern has (`(a)\2`, `\2(a)`, `\8`): the JDK compiles one beyond the count,
 *   ICU refuses it (`U_REGEX_INVALID_BACK_REF`); a back reference of several digits is held to the whole number;
 * - no `[:` inside a character class or at its start: `[[:alpha:]]` and `[:alpha:]` compile in both, but ICU reads a
 *   POSIX set where the JDK reads the characters.
 *
 * `\Q…\E` (what `Regex.escape` makes on the JVM), `\Z`, `\z`, `\A`, `\G`, possessive and lazy quantifiers, atomic
 * groups and named groups are the same in both and allowed. Not refused, as no pattern can avoid them: `\d`, `\w`, `\s`,
 * `\b` and `(?i)` are Unicode-aware on Android and ASCII on the JDK, so a validator spells `[0-9]`, `[A-Za-z]`.
 */
internal object IcuRegexRules {
    /** The problems of [pattern], each with its index; empty when both engines read it alike. */
    fun problems(pattern: String): List<String> = Walker(pattern).run()

    private val QUANTIFIER = Regex("""\{(\d+)(,(\d*))?\}""")
    private val GROUP_NAME = Regex("[A-Za-z][A-Za-z0-9]*")
    private const val SAME_FLAGS = "imsx"
    private const val NOT_EVERYWHERE = "hHvRXN"
    private const val KNOWN_LETTERS = "dDsSwWbBAGZzntrfaeQEpPhHvRXNxuck"

    /**
     * The capture groups of [p]: each `(` that is not escaped, not quoted and not in a character class, and opens a plain
     * or a named group.
     */
    private fun countCaptures(p: String): Int {
        var count = 0
        var i = 0
        var depth = 0
        while (i < p.length) {
            val c = p[i]
            when {
                c == '\\' && p.getOrNull(i + 1) == 'Q' -> i = p.indexOf("\\E", i + 2).let { if (it < 0) p.length else it + 2 }
                c == '\\' -> i += 2
                c == '[' -> {
                    depth++
                    i++
                    if (depth == 1 && p.getOrNull(i) == '^') i++
                    if (depth == 1 && p.getOrNull(i) == ']') i++
                }
                c == ']' && depth > 0 -> {
                    depth--
                    i++
                }
                c == '(' && depth == 0 -> {
                    val named = p.startsWith("(?<", i) && p.getOrNull(i + 3) !in listOf('=', '!')
                    if (p.getOrNull(i + 1) != '?' || named) count++
                    i++
                }
                else -> i++
            }
        }
        return count
    }

    private class Walker(private val p: String) {
        private val problems = mutableListOf<String>()
        private var i = 0

        /** The open groups, innermost last: true for a lookbehind. */
        private val groups = ArrayDeque<Boolean>()

        /** Whether what came last can take a quantifier. */
        private var atom = false

        /** The capture groups of the whole pattern, for its back references, which may stand before their group. */
        private val captures = countCaptures(p)

        fun run(): List<String> {
            while (i < p.length) step()
            if (groups.isNotEmpty()) problem("an unclosed group")
            return problems
        }

        private fun problem(what: String) {
            problems += "$what at index $i"
        }

        private fun step() {
            when (p[i]) {
                '\\' -> atom = escape()
                '[' -> {
                    characterClass()
                    atom = true
                }
                ']' -> literal("an unescaped ] outside a character class")
                '}' -> literal("an unescaped } outside a character class")
                '{' -> braces()
                '(' -> group()
                ')' -> {
                    if (groups.isEmpty()) problem("an unmatched )") else groups.removeLast()
                    i++
                    atom = true
                }
                '*', '+' -> quantifier(unbounded = true)
                '?' -> quantifier(unbounded = false)
                '|', '^' -> {
                    i++
                    atom = false
                }
                else -> {
                    i++
                    atom = true
                }
            }
        }

        private fun literal(problem: String) {
            problem(problem)
            i++
            atom = true
        }

        /** One escape at [i]; whether it stands for a character (an assertion takes no quantifier). */
        private fun escape(): Boolean {
            val next = p.getOrNull(i + 1)
            if (next == null) {
                problem("a trailing backslash")
                i++
                return false
            }
            when {
                next == 'Q' -> {
                    val end = p.indexOf("\\E", i + 2)
                    i = if (end < 0) p.length else end + 2
                }
                next == 'p' || next == 'P' -> {
                    problem("\\$next: the class names differ between the JDK and ICU")
                    skipBraced(i + 2)
                }
                next == 'b' && p.getOrNull(i + 2) == '{' -> {
                    problem("\\b{…}: the JDK's only")
                    skipBraced(i + 2)
                }
                next in NOT_EVERYWHERE -> {
                    problem("\\$next: not the same on every Android release")
                    if (p.getOrNull(i + 2) == '{') skipBraced(i + 2) else i += 2
                }
                next == 'x' -> if (p.getOrNull(i + 2) == '{') skipBraced(i + 2) else i += 4
                next == 'u' -> i += 6
                next == 'c' -> i += 3
                next == 'k' -> i = p.indexOf('>', i).let { if (it < 0) p.length else it + 1 }
                next.isDigit() -> {
                    val start = i + 1
                    i += 2
                    while (i < p.length && p[i].isDigit()) i++
                    val number = p.substring(start, i).toBigInteger()
                    if (next != '0' && number > captures.toBigInteger()) {
                        problem("\\$number: a back reference to a group the pattern does not have ($captures)")
                    }
                }
                next.isLetter() && next !in KNOWN_LETTERS -> {
                    problem("an unknown escape \\$next")
                    i += 2
                }
                else -> i += 2
            }
            return next !in "bBAGZz"
        }

        private fun skipBraced(from: Int) {
            i = if (p.getOrNull(from) == '{') p.indexOf('}', from).let { if (it < 0) p.length else it + 1 } else from + 1
        }

        private fun characterClass() {
            i++
            // ICU's POSIX set opens with `[:` (negated `[:^`); `[^:` is a negated class that starts with a colon in both.
            if (p.getOrNull(i) == ':') problem("[: at the start of a character class: ICU may read a POSIX set")
            if (p.getOrNull(i) == '^') i++
            if (p.getOrNull(i) == ']') {
                problem("a ] first in a character class")
                i++
            }
            var depth = 1
            while (i < p.length && depth > 0) {
                val c = p[i]
                when {
                    c == '\\' -> escape()
                    c == '[' -> {
                        if (p.getOrNull(i + 1) == ':') problem("[: in a character class: ICU reads a POSIX set")
                        depth++
                        i++
                    }
                    c == ']' -> {
                        depth--
                        i++
                    }
                    c == '&' && p.getOrNull(i + 1) == '&' -> {
                        problem("&& in a character class")
                        i += 2
                    }
                    c == '-' && p.getOrNull(i + 1) == '-' -> {
                        problem("-- in a character class: ICU reads a set difference")
                        i += 2
                    }
                    else -> i++
                }
            }
            if (depth > 0) problem("an unclosed character class")
        }

        private fun braces() {
            val match = QUANTIFIER.matchAt(p, i)
            if (match == null || !atom) {
                literal("a { that opens no quantifier")
                return
            }
            val unbounded = match.groupValues[2].isNotEmpty() && match.groupValues[3].isEmpty()
            if (unbounded && groups.any { it }) problem("an unbounded quantifier in a lookbehind")
            i = match.range.last + 1
            suffix()
        }

        private fun quantifier(unbounded: Boolean) {
            if (!atom) problem("a quantifier after nothing it can repeat")
            if (unbounded && groups.any { it }) problem("an unbounded quantifier in a lookbehind")
            i++
            suffix()
        }

        /** A lazy or possessive quantifier's mark; after a quantifier nothing can be repeated. */
        private fun suffix() {
            if (p.getOrNull(i) == '?' || p.getOrNull(i) == '+') i++
            atom = false
        }

        private fun group() {
            atom = false
            i++
            if (p.getOrNull(i) != '?') {
                groups.addLast(false)
                return
            }
            i++
            when {
                p.startsWith("<=", i) || p.startsWith("<!", i) -> {
                    i += 2
                    groups.addLast(true)
                }
                p.startsWith("<", i) -> {
                    val end = p.indexOf('>', i)
                    val name = if (end < 0) "" else p.substring(i + 1, end)
                    if (!GROUP_NAME.matches(name)) problem("a group name other than ASCII letters and digits")
                    i = if (end < 0) p.length else end + 1
                    groups.addLast(false)
                }
                p.getOrNull(i) in listOf(':', '=', '!', '>') -> {
                    i++
                    groups.addLast(false)
                }
                else -> flags()
            }
        }

        private fun flags() {
            val start = i
            while (i < p.length && (p[i].isLetter() || p[i] == '-')) i++
            p.substring(start, i).filter { it != '-' && it !in SAME_FLAGS }.forEach { problem("the flag (?$it), which ICU lacks") }
            when (p.getOrNull(i)) {
                ':' -> {
                    i++
                    groups.addLast(false)
                }
                ')' -> i++
                else -> problem("an unknown group (?")
            }
        }
    }
}

/** One part of a Kotlin string literal: decoded text, or a template's expression. */
internal sealed interface LiteralPart {
    data class Text(val text: String) : LiteralPart

    data class Template(val expression: String) : LiteralPart
}

internal class StringLiteral(val start: Int, val end: Int, val parts: List<LiteralPart>)

/**
 * A Kotlin file as the regex scan reads it: its string literals, decoded, and its code with every comment, string and
 * character literal blanked, line breaks kept. The scan finds calls only in the code, so a regex in a comment, a KDoc or
 * a string's text is not taken for one.
 */
internal class KotlinFile(val text: String) {
    val strings = mutableMapOf<Int, StringLiteral>()
    private val blanked = StringBuilder(text)
    val code: String

    init {
        var i = 0
        while (i < text.length) {
            i = when {
                text.startsWith("//", i) -> text.indexOf('\n', i).let { if (it < 0) text.length else it }.also { blank(i, it) }
                text.startsWith("/*", i) -> blockComment(i).also { blank(i, it) }
                text.startsWith("\"\"\"", i) -> literal(i, raw = true)
                text[i] == '"' -> literal(i, raw = false)
                text[i] == '\'' -> charLiteral(i).also { blank(i, it) }
                else -> i + 1
            }
        }
        code = blanked.toString()
    }

    fun lineOf(offset: Int): Int = text.substring(0, offset).count { it == '\n' } + 1

    private fun blank(from: Int, to: Int) {
        for (k in from until minOf(to, text.length)) if (blanked[k] != '\n') blanked.setCharAt(k, ' ')
    }

    private fun blockComment(from: Int): Int {
        var depth = 0
        var i = from
        while (i < text.length) {
            when {
                text.startsWith("/*", i) -> {
                    depth++
                    i += 2
                }
                text.startsWith("*/", i) -> {
                    depth--
                    i += 2
                    if (depth == 0) return i
                }
                else -> i++
            }
        }
        return i
    }

    private fun charLiteral(from: Int): Int {
        var i = from + 1
        if (text.getOrNull(i) == '\\') i++
        i++
        while (i < text.length && text[i] != '\'' && text[i] != '\n') i++
        return i + 1
    }

    /** The literal at [from], recorded and blanked; the offset after it. */
    private fun literal(from: Int, raw: Boolean): Int {
        val parts = mutableListOf<LiteralPart>()
        val buffer = StringBuilder()
        fun flush() {
            if (buffer.isNotEmpty()) parts += LiteralPart.Text(buffer.toString())
            buffer.clear()
        }
        var i = from + if (raw) 3 else 1
        while (i < text.length) {
            val c = text[i]
            when {
                raw && text.startsWith("\"\"\"", i) -> {
                    var end = i + 3
                    while (text.getOrNull(end) == '"') {
                        buffer.append('"')
                        end++
                    }
                    i = end
                    break
                }
                !raw && c == '"' -> {
                    i++
                    break
                }
                !raw && c == '\n' -> break
                !raw && c == '\\' -> {
                    val next = text.getOrNull(i + 1)
                    if (next == 'u') {
                        buffer.append(text.substring(i + 2, i + 6).toInt(16).toChar())
                        i += 6
                    } else {
                        buffer.append(ESCAPES[next] ?: next ?: ' ')
                        i += 2
                    }
                }
                c == '$' && text.getOrNull(i + 1) == '{' -> {
                    flush()
                    val end = templateEnd(i + 2)
                    parts += LiteralPart.Template(text.substring(i + 2, end).trim())
                    i = end + 1
                }
                c == '$' && text.getOrNull(i + 1)?.let { it.isLetter() || it == '_' } == true -> {
                    flush()
                    var end = i + 1
                    while (end < text.length && (text[end].isLetterOrDigit() || text[end] == '_')) end++
                    parts += LiteralPart.Template(text.substring(i + 1, end))
                    i = end
                }
                else -> {
                    buffer.append(c)
                    i++
                }
            }
        }
        flush()
        strings[from] = StringLiteral(from, i, parts)
        blank(from, i)
        return i
    }

    /** The offset of the `}` that closes a template opened before [from], past nested braces and strings. */
    private fun templateEnd(from: Int): Int {
        var depth = 0
        var i = from
        while (i < text.length) {
            when {
                text.startsWith("\"\"\"", i) -> i = literal(i, raw = true)
                text[i] == '"' -> i = literal(i, raw = false)
                text[i] == '{' -> {
                    depth++
                    i++
                }
                text[i] == '}' -> {
                    if (depth == 0) return i
                    depth--
                    i++
                }
                else -> i++
            }
        }
        return i
    }

    private companion object {
        val ESCAPES = mapOf('t' to '\t', 'b' to '\b', 'n' to '\n', 'r' to '\r', '\'' to '\'', '"' to '"', '\\' to '\\', '$' to '$')
    }
}

/**
 * The regexes of the main code under a root, as [ShippedSources] reads it: every `Regex(…)`, `Pattern.compile(…)` and
 * `….toRegex()`/`….toPattern()` on a literal. A pattern is the literal's text with each template and each
 * `Regex.escape(…)` filled in: a `val` holding a literal by its name (`$FORBIDDEN` of the same file, `Owner.NAME` of
 * the file that declares `object Owner` or `class Owner`), an escape as `\Qx\E`. What cannot be filled in is [Found.opaque], by its
 * expression, and stands as `x`; the test names each such expression.
 */
internal object RegexScan {
    /** A regex of the code: its file relative to the root, its line, the pattern as filled in, and what was opaque in it. */
    data class Found(val file: String, val line: Int, val pattern: String?, val opaque: List<String>)

    private val CALL = Regex("""\bRegex\s*\(|\bPattern\s*\.\s*compile\s*\(""")
    private val RECEIVER_CALL = Regex("""\??\.\s*to(Regex|Pattern)\s*\(""")
    private val CONSTANT = Regex("""\bval\s+([A-Za-z_][A-Za-z0-9_]*)\s*(?::\s*String\s*)?=""")
    private val NAME = Regex("""[A-Za-z_][A-Za-z0-9_]*(\s*\.\s*[A-Za-z_][A-Za-z0-9_]*)*""")
    private const val ESCAPE = "Regex.escape("

    fun scan(root: File): List<Found> {
        val files = ShippedSources.files(root).toList().sortedBy { it.path }.associateWith { KotlinFile(it.readText()) }
        val constants = files.flatMap { (file, kotlin) -> constants(file, kotlin) }.groupBy({ it.first }, { it.second })
        return files.flatMap { (file, kotlin) ->
            val name = file.relativeTo(root).invariantSeparatorsPath
            regexes(kotlin).map { (offset, pieces) ->
                val opaque = mutableListOf<String>()
                val pattern = pieces?.let { fill(it, file, constants, opaque, depth = 0) }
                Found(name, kotlin.lineOf(offset), pattern, if (pieces == null) listOf(source(kotlin, offset)) else opaque)
            }
        }
    }

    /** A `val` whose value is a literal expression, with the code of its file, which says who declares it. */
    private class Constant(val file: File, val code: String, val pieces: List<Piece>)

    /** Pieces of an expression: a literal, an escape, or a name. */
    private sealed interface Piece {
        data class Literal(val literal: StringLiteral) : Piece

        data object Escape : Piece

        data class Name(val name: String) : Piece
    }

    /** Each regex construction's offset and its pattern's pieces, or null pieces when its argument is not literal. */
    private fun regexes(kotlin: KotlinFile): List<Pair<Int, List<Piece>?>> {
        val calls = CALL.findAll(kotlin.code).map { it.range.first to expression(kotlin, it.range.last + 1) }
        val receivers = RECEIVER_CALL.findAll(kotlin.code).map { match ->
            var before = match.range.first - 1
            while (before >= 0 && kotlin.text[before].isWhitespace()) before--
            match.range.first to kotlin.strings.values.firstOrNull { it.end == before + 1 }?.let { listOf(Piece.Literal(it)) }
        }
        return (calls + receivers).sortedBy { it.first }.toList()
    }

    /** The pieces of the literal expression at [from], up to its `,` or `)`; null when it is anything else. */
    private fun expression(kotlin: KotlinFile, from: Int): List<Piece>? {
        val pieces = mutableListOf<Piece>()
        var i = skip(kotlin.text, from)
        while (true) {
            val literal = kotlin.strings[i]
            when {
                literal != null -> {
                    pieces += Piece.Literal(literal)
                    i = literal.end
                }
                kotlin.text.startsWith(ESCAPE, i) -> {
                    pieces += Piece.Escape
                    i = closing(kotlin.code, i + ESCAPE.length) + 1
                }
                else -> {
                    val name = NAME.matchAt(kotlin.text, i) ?: return null
                    pieces += Piece.Name(name.value.filterNot { it.isWhitespace() })
                    i = name.range.last + 1
                }
            }
            i = skip(kotlin.text, i)
            when (kotlin.text.getOrNull(i)) {
                '+' -> i = skip(kotlin.text, i + 1)
                ',', ')' -> return pieces
                else -> return null
            }
        }
    }

    private fun skip(text: String, from: Int): Int {
        var i = from
        while (i < text.length && text[i].isWhitespace()) i++
        return i
    }

    /** The offset of the `)` that closes a parenthesis opened before [from], in code whose strings are blanked. */
    private fun closing(code: String, from: Int): Int {
        var depth = 0
        for (i in from until code.length) {
            when (code[i]) {
                '(' -> depth++
                ')' -> if (depth == 0) return i else depth--
            }
        }
        return code.length
    }

    /** What stands in a call that takes no literal, for the test's list: the receiver call or the argument as written. */
    private fun source(kotlin: KotlinFile, offset: Int): String {
        val call = kotlin.code.substring(offset)
        RECEIVER_CALL.matchAt(kotlin.code, offset)?.let { return "to${it.groupValues[1]}()" }
        val open = call.indexOf('(')
        val end = closing(kotlin.code, offset + open + 1)
        return kotlin.text.substring(offset + open + 1, end).substringBefore(',').trim()
    }

    /** The constants of [file]: each `val NAME = <literal expression>` with its pieces. */
    private fun constants(file: File, kotlin: KotlinFile): List<Pair<String, Constant>> =
        CONSTANT.findAll(kotlin.code).mapNotNull { match ->
            val start = skip(kotlin.text, match.range.last + 1)
            if (kotlin.strings[start] == null) return@mapNotNull null
            val pieces = expressionToLineEnd(kotlin, start) ?: return@mapNotNull null
            match.groupValues[1] to Constant(file, kotlin.code, pieces)
        }.toList()

    /** A constant's value: a literal expression that ends its line (or goes on after a `+`). */
    private fun expressionToLineEnd(kotlin: KotlinFile, from: Int): List<Piece>? {
        val pieces = mutableListOf<Piece>()
        var i = from
        while (true) {
            val literal = kotlin.strings[i] ?: return null
            pieces += Piece.Literal(literal)
            i = literal.end
            while (i < kotlin.text.length && kotlin.text[i] == ' ') i++
            if (kotlin.text.getOrNull(i) != '+') return pieces
            i = skip(kotlin.text, i + 1)
        }
    }

    private fun fill(
        pieces: List<Piece>,
        file: File,
        constants: Map<String, List<Constant>>,
        opaque: MutableList<String>,
        depth: Int,
    ): String = pieces.joinToString("") { piece ->
        when (piece) {
            is Piece.Literal -> piece.literal.parts.joinToString("") { part ->
                when (part) {
                    is LiteralPart.Text -> part.text
                    is LiteralPart.Template -> expressionValue(part.expression, file, constants, opaque, depth)
                }
            }
            Piece.Escape -> "\\Qx\\E"
            is Piece.Name -> expressionValue(piece.name, file, constants, opaque, depth)
        }
    }

    private fun expressionValue(
        expression: String,
        file: File,
        constants: Map<String, List<Constant>>,
        opaque: MutableList<String>,
        depth: Int,
    ): String {
        if (expression.startsWith(ESCAPE) && expression.endsWith(")")) return "\\Qx\\E"
        val name = expression.takeIf { NAME.matches(it) }?.substringAfterLast('.')?.trim()
        val candidates = name?.let { constants[it] }.orEmpty()
        // A bare name is the same file's; `Owner.NAME` the one of the file that declares `object Owner` or `class Owner`.
        val owner = expression.substringBeforeLast('.', "").substringAfterLast('.').trim()
        val value = if (owner.isEmpty()) {
            candidates.singleOrNull { it.file == file }
        } else {
            candidates.singleOrNull { Regex("""\b(object|class)\s+$owner\b""").containsMatchIn(it.code) }
        }
        if (value == null || depth > MAX_DEPTH) {
            opaque += expression
            return "x"
        }
        return fill(value.pieces, value.file, constants, opaque, depth + 1)
    }

    private const val MAX_DEPTH = 8
}
