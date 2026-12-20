package io.github.johnnycube.poctos.domain.testing

/**
 * The code of a Kotlin source as the architecture tests scan it (`WriteGateArchitectureTest`, `WritesArchitectureTest`):
 * a rule that matches a name must see every use of the name, and nothing that only talks about it. The same in
 * pock8s and poctos, so the two apps scan alike.
 *
 * - Comments go, nested block comments included, so a KDoc that names a call is not one. A block comment leaves a
 *   space and the line breaks it held: the compiler reads `expect/* c */class` as two words, and so must the scan.
 * - A string literal becomes `""`, but the code of its templates stays: `"${client.reboot(node)}"` and `"$writes"` run
 *   code, and the scan sees `client.reboot(node)` and `writes` beside the empty literal.
 * - Backticks go: ``client.`reboot`(node)`` is `client.reboot(node)` to the compiler, so it is to the scan as well.
 * - A character literal becomes `' '`, so `'"'` opens no string.
 *
 * Line breaks outside strings stay where they were, a block comment's included, so a rule may still work line by line
 * (imports) and a line keeps its number.
 */
object KotlinSource {
    fun code(source: String): String = Lexer(source, keepText = false).run { code(inTemplate = false) }

    /**
     * [code], with every backticked name that is no plain identifier, or is a keyword, renamed `backticked`: the view of
     * the scans that tell a type from a value. [code] drops the backticks, so an infix function named `` `as` ``,
     * `` `-as` `` or `` `is` `` would read as a cast or a type check. A plain backticked name stays itself
     * (`` `KubeGateway` ``), so backticks hide no name. Done here, where the literals are known: a backtick inside a
     * string or a character literal is no name and starts none.
     */
    fun valueCode(source: String): String = Lexer(source, keepText = false, renameBackticked = true).run { code(inTemplate = false) }

    /**
     * The source without its comments, strings and character literals kept as they are: for the build files, whose
     * names (a source set's, a build type's) are strings. Backticks go, as in [code].
     */
    fun withoutComments(source: String): String = Lexer(source, keepText = true).run { code(inTemplate = false) }

    private class Lexer(private val text: String, private val keepText: Boolean, private val renameBackticked: Boolean = false) {
        private var at = 0
        private val out = StringBuilder()

        fun run(block: Lexer.() -> Unit): String {
            block()
            return out.toString()
        }

        /** Code up to the end, or up to the brace that closes a `${…}` template when [inTemplate]. */
        fun code(inTemplate: Boolean) {
            var depth = 0
            while (at < text.length) {
                when {
                    text.startsWith("//", at) -> skipLineComment()
                    text.startsWith("/*", at) -> skipBlockComment()
                    text.startsWith("\"\"\"", at) -> string(raw = true)
                    text[at] == '"' -> string(raw = false)
                    text[at] == '\'' -> character()
                    text[at] == '`' -> backticked()
                    text[at] == '{' -> {
                        depth++
                        out.append(text[at++])
                    }
                    text[at] == '}' -> {
                        if (inTemplate && depth == 0) {
                            at++
                            return
                        }
                        depth--
                        out.append(text[at++])
                    }
                    else -> out.append(text[at++])
                }
            }
        }

        private fun skipLineComment() {
            while (at < text.length && text[at] != '\n') at++
        }

        /** A space for the comment, then each line break it held: it parts the words around it, as for the compiler. */
        private fun skipBlockComment() {
            var depth = 0
            var breaks = 0
            out.append(' ')
            while (at < text.length) {
                when {
                    text.startsWith("/*", at) -> {
                        depth++
                        at += 2
                    }
                    text.startsWith("*/", at) -> {
                        depth--
                        at += 2
                        if (depth == 0) break
                    }
                    else -> if (text[at++] == '\n') breaks++
                }
            }
            repeat(breaks) { out.append('\n') }
        }

        /** `""`, then the code of each template, each set apart by spaces; or the literal as it is, if [keepText]. */
        private fun string(raw: Boolean) {
            val start = at
            val mark = out.length
            literal(raw)
            if (keepText) {
                out.setLength(mark)
                out.append(text, start, at.coerceAtMost(text.length))
            }
        }

        private fun literal(raw: Boolean) {
            at += if (raw) 3 else 1
            out.append("\"\"")
            while (at < text.length) {
                val char = text[at]
                when {
                    raw && text.startsWith("\"\"\"", at) -> {
                        // A raw string ends at the last quote of its closing run: `""""` is a quote and the end.
                        while (text.startsWith("\"\"\"\"", at)) at++
                        at += 3
                        return
                    }
                    !raw && char == '"' -> {
                        at++
                        return
                    }
                    !raw && char == '\n' -> return
                    !raw && char == '\\' -> at += 2
                    text.startsWith("\${", at) -> {
                        at += 2
                        out.append(' ')
                        code(inTemplate = true)
                        out.append(' ')
                    }
                    char == '$' && at + 1 < text.length && (text[at + 1] == '`' || text[at + 1].isIdentifierStart()) -> {
                        at++
                        out.append(' ')
                        if (text[at] ==
                            '`'
                        ) {
                            backticked()
                        } else {
                            while (at < text.length && text[at].isIdentifierPart()) out.append(text[at++])
                        }
                        out.append(' ')
                    }
                    else -> at++
                }
            }
        }

        private fun character() {
            val start = at
            at++
            while (at < text.length && text[at] != '\'' && text[at] != '\n') at += if (text[at] == '\\') 2 else 1
            if (at < text.length && text[at] == '\'') at++
            if (keepText) out.append(text, start, at.coerceAtMost(text.length)) else out.append("' '")
        }

        private fun backticked() {
            at++
            val start = at
            while (at < text.length && text[at] != '`' && text[at] != '\n') at++
            val name = text.substring(start, at)
            if (at < text.length && text[at] == '`') at++
            val plain = name.isNotEmpty() && name.first().isIdentifierStart() && name.all { it.isIdentifierPart() } && name !in KEYWORDS
            out.append(if (renameBackticked && !plain) "backticked" else name)
        }

        private fun Char.isIdentifierStart() = this == '_' || isLetter()

        private companion object {
            /** Kotlin's hard and soft keywords and modifiers that change how the scans read what follows them. */
            val KEYWORDS = setOf(
                "as", "is", "in", "out", "if", "else", "when", "fun", "val", "var", "class", "object", "interface", "typealias",
                "return", "throw", "try", "catch", "finally", "for", "while", "do", "break", "continue", "this", "super", "null",
                "true", "false", "package", "import", "by", "where", "get", "set", "init", "constructor", "companion",
            )
        }

        private fun Char.isIdentifierPart() = this == '_' || isLetterOrDigit()
    }
}
