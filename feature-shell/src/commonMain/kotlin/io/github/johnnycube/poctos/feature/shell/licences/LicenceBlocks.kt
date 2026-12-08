package io.github.johnnycube.poctos.feature.shell.licences

import androidx.compose.runtime.Immutable

/**
 * One paragraph of a licence text as the screen draws it. The text itself is shown whole and in order; only its line
 * breaks may change. Licence files are wrapped at about 78 characters, which on a phone leaves a ragged half line after
 * every line. A paragraph of running text is therefore set as one paragraph and wrapped to the width of the screen. A
 * paragraph that is a table, a rule or a run of short lines keeps its line breaks and is drawn in the monospace face.
 */
@Immutable
data class LicenceBlock(val text: String, val keepsLines: Boolean)

object LicenceBlocks {
    /** Paragraphs are separated by blank lines; CRLF files (Apache-2.0.txt) are read as LF. */
    fun of(text: String): List<LicenceBlock> {
        val blocks = mutableListOf<LicenceBlock>()
        val lines = mutableListOf<String>()
        fun flush() {
            if (lines.isNotEmpty()) blocks += block(lines.toList())
            lines.clear()
        }
        for (line in text.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            if (line.isBlank()) flush() else lines += line.trimEnd()
        }
        flush()
        return blocks
    }

    private fun block(lines: List<String>): LicenceBlock {
        if (lines.size == 1) return LicenceBlock(lines.single().trim(), keepsLines = false)
        val keeps = lines.any { isRule(it) || hasColumns(it) } || lines.all { it.trim().length <= SHORT_LINE }
        return if (keeps) {
            // The indent common to every line goes; the indent inside the block stays.
            val common = lines.minOf { line -> line.length - line.trimStart().length }
            LicenceBlock(lines.joinToString("\n") { it.drop(common) }, keepsLines = true)
        } else {
            LicenceBlock(lines.joinToString(" ") { it.trim() }, keepsLines = false)
        }
    }

    /** `=====`, `-----`: a line under a title or around a heading. */
    private fun isRule(line: String): Boolean {
        val rule = line.trim()
        return rule.length >= RULE_LENGTH && rule.all { it in "-=_*#~" }
    }

    /** Two spaces inside a line, but not after a sentence: columns of a table. */
    private fun hasColumns(line: String): Boolean = COLUMNS.containsMatchIn(line.trim())

    private val COLUMNS = Regex("""[^.?!:;)"'\s] {2,}\S""")

    private const val SHORT_LINE = 44
    private const val RULE_LENGTH = 3
}
