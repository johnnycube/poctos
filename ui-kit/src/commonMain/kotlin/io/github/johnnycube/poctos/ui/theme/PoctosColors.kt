package io.github.johnnycube.poctos.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import io.github.johnnycube.poctos.domain.status.HealthState

/** The three themes the spec asks for: dark by default, an optional true black variant for OLED, and light. */
enum class ThemeVariant { DARK, TRUE_BLACK, LIGHT }

/**
 * Every colour the app uses, by meaning. Chrome is grey without a tint. The one hue of its own is petrol, the [accent],
 * and it is used sparingly: for the primary action, for what is selected or switched on, for the focus, the cursor and
 * selected text, and for progress. Every other colour on a screen is the state of a machine. The hue says nothing alone:
 * the primary action has an edge and a semibold label, the focused control a ring, a selected row a leading bar and a
 * selected chip a check. A text action and a link are ink and underlined, an action in a row is an outlined slab.
 */
@Immutable
class PoctosColors(
    val isDark: Boolean,
    /** Behind everything. */
    val canvas: Color,
    /** Lists and panes. */
    val surface: Color,
    /** Dock, rail, breadcrumb, sheets: the chrome that floats above content. */
    val raised: Color,
    /** Hairlines between rows and around cards. Decoration: never the only edge of a control. */
    val line: Color,
    /** The edge of a control: chips, fields, outlined buttons. At least 3:1 on canvas, surface and raised. */
    val outline: Color,
    val text: Color,
    val textMuted: Color,
    /**
     * Petrol: the primary edge, the selected and the switched-on mark, the focus ring, the cursor, progress. Never a
     * state of a machine, and never a text action or a link, which are [text] and underlined.
     */
    val accent: Color,
    val onAccent: Color,
    /**
     * Inside the primary button, whose edge is [accent]: a thin tint of it, so the first action of a screen reads as one
     * without a slab of colour. Translucent, so it works on every ground.
     */
    val primaryFill: Color,
    /**
     * Tint of a selected row or tile: the accent, thin enough for muted text to keep 4.5:1 and a status glyph 3:1.
     * Never draw [outline] on it: the control edge falls to 2.82:1 on a selected row in light, and has little left in dark (3.10:1).
     * A selected thing takes the accent for its edge instead, as the chips and the context choice do.
     */
    val selected: Color,
    /** Tint of a selected chip, a step stronger than [selected] because a chip is small. */
    val selectedChip: Color,
    /** Label on a button filled with the failed colour. */
    val onFailed: Color,
    /** Tint of ink under escaped characters of untrusted text, so an escape never passes for the real text. */
    val escapeBackground: Color,
    val scrim: Color,
    private val status: Map<HealthState, Color>,
) {
    /** Glyph colour of a health state. The glyph shape and the word carry the meaning; colour only speeds it up. */
    fun status(state: HealthState): Color = status.getValue(state)

    /** Behind what matches the filter of a log. */
    val match: Color get() = accent.copy(alpha = 0.32f)

    /** Behind the text selected in a field. */
    val textSelection: Color get() = accent.copy(alpha = 0.35f)

    companion object {
        fun of(variant: ThemeVariant): PoctosColors = when (variant) {
            ThemeVariant.DARK -> Dark
            ThemeVariant.TRUE_BLACK -> TrueBlack
            ThemeVariant.LIGHT -> Light
        }

        private val darkStatus = mapOf(
            HealthState.HEALTHY to Color(0xFF4FC48C),
            HealthState.PROGRESSING to Color(0xFF62A8F2),
            HealthState.WARNING to Color(0xFFE9B44C),
            HealthState.FAILED to Color(0xFFF2675C),
            HealthState.SUSPENDED to Color(0xFFA3ADB5),
            HealthState.UNKNOWN to Color(0xFFA3ADB5),
        )

        val Dark: PoctosColors = PoctosColors(
            isDark = true,
            canvas = Color(0xFF191919),
            surface = Color(0xFF202020),
            raised = Color(0xFF292929),
            line = Color(0xFF3D3D3D),
            outline = Color(0xFF7A7A7A),
            text = Color(0xFFEAEAEA),
            textMuted = Color(0xFFA6A6A6),
            accent = Color(0xFF56C7D9),
            onAccent = Color(0xFF06262B),
            primaryFill = Color(0x2E56C7D9),
            selected = Color(0x2456C7D9),
            selectedChip = Color(0x3D56C7D9),
            onFailed = Color(0xFF191919),
            escapeBackground = Color(0x33EAEAEA),
            scrim = Color(0x99080808),
            status = darkStatus,
        )

        /** Same colours as [Dark] on pure black, for OLED panels. Raised chrome keeps a faint lift so edges stay visible. */
        val TrueBlack: PoctosColors = PoctosColors(
            isDark = true,
            canvas = Color(0xFF000000),
            surface = Color(0xFF000000),
            raised = Color(0xFF121212),
            line = Color(0xFF303030),
            outline = Color(0xFF7A7A7A),
            text = Color(0xFFEAEAEA),
            textMuted = Color(0xFFA6A6A6),
            accent = Color(0xFF56C7D9),
            onAccent = Color(0xFF06262B),
            primaryFill = Color(0x2E56C7D9),
            selected = Color(0x2456C7D9),
            selectedChip = Color(0x3D56C7D9),
            onFailed = Color(0xFF191919),
            escapeBackground = Color(0x40EAEAEA),
            scrim = Color(0xB3000000),
            status = darkStatus,
        )

        /** A grey page, a step off white. Status hues are darkened to keep 4.5:1 against white and against the canvas. */
        val Light: PoctosColors = PoctosColors(
            isDark = false,
            canvas = Color(0xFFF2F2F2),
            surface = Color(0xFFFFFFFF),
            raised = Color(0xFFFAFAFA),
            line = Color(0xFFD4D4D4),
            outline = Color(0xFF878787),
            text = Color(0xFF1B1B1B),
            textMuted = Color(0xFF5C5C5C),
            accent = Color(0xFF00687A),
            onAccent = Color(0xFFFFFFFF),
            primaryFill = Color(0x2400687A),
            selected = Color(0x1700687A),
            selectedChip = Color(0x2B00687A),
            onFailed = Color(0xFFFFFFFF),
            escapeBackground = Color(0x261B1B1B),
            scrim = Color(0x661B1B1B),
            status = mapOf(
                HealthState.HEALTHY to Color(0xFF157B4D),
                HealthState.PROGRESSING to Color(0xFF2264B0),
                HealthState.WARNING to Color(0xFF8F5F00),
                HealthState.FAILED to Color(0xFFC0332A),
                HealthState.SUSPENDED to Color(0xFF5F6B74),
                HealthState.UNKNOWN to Color(0xFF5F6B74),
            ),
        )
    }
}

internal val LocalPoctosColors = staticCompositionLocalOf { PoctosColors.Dark }
