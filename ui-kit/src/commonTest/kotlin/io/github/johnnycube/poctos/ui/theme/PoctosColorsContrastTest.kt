package io.github.johnnycube.poctos.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.ui.text.escapeSpan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The pairs of tokens listed in [pairs] keep their WCAG 2.x contrast in every theme: 4.5:1 for text, 3:1 for the edge of a
 * control, a glyph, a focus or selection mark (1.4.3, 1.4.11). A token that drifts below its threshold fails here, before
 * any golden is looked at. Translucent tokens are measured composited over the ground they are drawn on, as Skia draws them.
 *
 * The list is kept by hand: a pair that a screen draws and nobody added is not measured. Left out on purpose are disabled
 * controls, which WCAG exempts, hairlines, the scrim, and the layers of hover, focus and press on top of a ground.
 */
class PoctosColorsContrastTest {
    private val themes = mapOf("dark" to PoctosColors.Dark, "true black" to PoctosColors.TrueBlack, "light" to PoctosColors.Light)

    @Test
    fun everyListedPairKeepsItsThreshold() {
        val failures = themes.flatMap { (theme, colors) -> pairs(colors).mapNotNull { it.failure(theme) } }
        if (failures.isNotEmpty()) fail("Token pairs below their threshold:\n" + failures.joinToString("\n"))
    }

    /** Proves the measure: black on white is 21:1, a colour on itself 1:1, and mid grey on white about 4:1. */
    @Test
    fun theMeasureIsWcagContrast() {
        assertEquals(21.0, contrast(Color.Black, Color.White), 0.01)
        assertEquals(1.0, contrast(Color(0xFF7A7A7A), Color(0xFF7A7A7A)), 0.001)
        assertEquals(3.95, contrast(Color(0xFF808080), Color.White), 0.01)
        assertTrue(TokenPair("x", Color(0xFF808080), Color.White, TEXT).failure("test") != null)
    }

    /** Petrol says what can be done or is chosen, never how a machine is: it is the colour of no state, in no theme. */
    @Test
    fun theAccentIsTheColourOfNoState() {
        themes.forEach { (theme, colors) ->
            HealthState.entries.forEach { assertNotEquals(colors.accent, colors.status(it), "$it, $theme") }
        }
    }

    private fun pairs(c: PoctosColors): List<TokenPair> = buildList {
        val grounds = mapOf("canvas" to c.canvas, "surface" to c.surface, "raised" to c.raised)
        grounds.forEach { (name, ground) ->
            add(TokenPair("text on $name", c.text, ground, TEXT))
            add(TokenPair("muted text on $name", c.textMuted, ground, TEXT))
            add(TokenPair("control edge (outline) on $name", c.outline, ground, UI))
            // The label of a text field that has the focus; text actions and links are ink.
            add(TokenPair("accent as text on $name", c.accent, ground, TEXT))
            add(TokenPair("accent mark (focus, selected edge, bar) on $name", c.accent, ground, UI))
            HealthState.entries.forEach { add(TokenPair("$it as text on $name", c.status(it), ground, TEXT)) }
            add(TokenPair("primary label on its tint over $name", c.text, c.primaryFill.compositeOver(ground), TEXT))
            add(TokenPair("primary edge (accent) on its tint over $name", c.accent, c.primaryFill.compositeOver(ground), UI))
        }
        // A selected member row lies on the canvas and holds text, muted text and a status glyph; a selected rail tile
        // lies on the raised rail and holds the cluster's name and its role glyph. Status words are drawn in the text
        // colour (StatusBadge), so a status colour on a selection is a glyph and needs 3:1.
        val selectedRow = c.selected.compositeOver(c.canvas)
        add(TokenPair("text on a selected row", c.text, selectedRow, TEXT))
        add(TokenPair("muted text on a selected row", c.textMuted, selectedRow, TEXT))
        listOf("row" to selectedRow, "rail tile" to c.selected.compositeOver(c.raised)).forEach { (name, ground) ->
            add(TokenPair("text on a selected $name", c.text, ground, TEXT))
            add(TokenPair("selected mark on a selected $name", c.accent, ground, UI))
            HealthState.entries.forEach { add(TokenPair("$it glyph on a selected $name", c.status(it), ground, UI)) }
        }
        listOf("canvas" to c.canvas, "raised" to c.raised).forEach { (name, ground) ->
            add(TokenPair("text on a selected chip over $name", c.text, c.selectedChip.compositeOver(ground), TEXT))
        }
        add(TokenPair("check mark on a checked box (accent fill)", c.onAccent, c.accent, UI))
        add(TokenPair("label on the failed fill", c.onFailed, c.status(HealthState.FAILED), TEXT))
        add(TokenPair("accent edge of a selected chip", c.accent, c.selectedChip.compositeOver(c.canvas), UI))
        // As the spans themselves are drawn, so a change of what stands on a tint is measured too. A match never covers an
        // escape (UntrustedTextRenderTest), so the two tints never lie on each other.
        val escape = escapeSpan(TextStyle(), c)
        (
            grounds + ("a selected row" to selectedRow) + (
                "a selected rail tile" to c.selected.compositeOver(
                    c.raised,
                )
                )
            ).forEach { (name, ground) ->
            add(TokenPair("an escape on its tint over $name", escape.color, escape.background.compositeOver(ground), TEXT))
        }
        add(TokenPair("text on a filter match", c.text, c.match.compositeOver(c.canvas), TEXT))
        grounds.forEach { (name, ground) ->
            add(TokenPair("selected text in a field over $name", c.text, c.textSelection.compositeOver(ground), TEXT))
        }
    }

    private data class TokenPair(val name: String, val foreground: Color, val background: Color, val needed: Double) {
        fun failure(theme: String): String? {
            val ratio = contrast(foreground, background)
            return if (ratio >= needed) null else "  $theme: $name is ${format(ratio)}:1, needs $needed:1"
        }
    }

    private companion object {
        const val TEXT = 4.5
        const val UI = 3.0

        fun contrast(a: Color, b: Color): Double {
            val la = a.luminance().toDouble()
            val lb = b.luminance().toDouble()
            return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
        }

        fun format(value: Double): String = ((value * 100).toInt() / 100.0).toString()
    }
}
