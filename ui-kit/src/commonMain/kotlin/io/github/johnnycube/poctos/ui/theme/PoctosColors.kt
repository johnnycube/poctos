package io.github.johnnycube.poctos.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import io.github.johnnycube.poctos.domain.status.HealthState

/** The three themes the spec asks for: dark by default, an optional true black variant for OLED, and light. */
enum class ThemeVariant { DARK, TRUE_BLACK, LIGHT }

/**
 * Every colour the app uses, by meaning. Chrome is a quiet warm graphite, the slate of pock8s at the same lightness and
 * turned to a warm hue. There is no accent hue: the accent is the ink itself, bone on dark and near-black on light, so
 * the only colours on a screen are the states of its machines. What the hue used to say is said by form instead: a
 * stand-alone text action is underlined, an action in a row is an outlined slab, the primary action has an ink edge,
 * the focused control a ring, a selected row a leading bar and a selected chip a check.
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
    /** The ink of what acts: the primary edge, text actions, focus, the selected mark, progress. Never a hue, never a status. */
    val accent: Color,
    val onAccent: Color,
    /**
     * Inside the primary button, whose edge is [accent]: a thin ink tint, so the first action of a screen reads as one
     * without a slab of ink. Translucent, so it works on every ground.
     */
    val primaryFill: Color,
    /**
     * Tint of a selected row or tile: the accent, thin enough for muted text and every status colour to keep 4.5:1.
     * Never draw [outline] on it: the control edge falls to 2.76:1 on a selected row in dark and 2.66:1 in true black.
     * A selected thing takes the accent for its edge instead, as the chips and the context choice do.
     */
    val selected: Color,
    /** Tint of a selected chip, a step stronger than [selected] because a chip is small. */
    val selectedChip: Color,
    /** Label on a button filled with the failed colour. */
    val onFailed: Color,
    /** Tint under escaped characters of untrusted text, so an escape never passes for the real text. */
    val escapeBackground: Color,
    val scrim: Color,
    private val status: Map<HealthState, Color>,
) {
    /** Glyph colour of a health state. The glyph shape and the word carry the meaning; colour only speeds it up. */
    fun status(state: HealthState): Color = status.getValue(state)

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
            canvas = Color(0xFF1D1916),
            surface = Color(0xFF25201B),
            raised = Color(0xFF2F2822),
            line = Color(0xFF463D36),
            outline = Color(0xFF7C7168),
            text = Color(0xFFECE8E5),
            textMuted = Color(0xFFAAA199),
            accent = Color(0xFFDBD5CE),
            onAccent = Color(0xFF1D1916),
            primaryFill = Color(0x24DBD5CE),
            selected = Color(0x1FDBD5CE),
            selectedChip = Color(0x33DBD5CE),
            onFailed = Color(0xFF1D1916),
            escapeBackground = Color(0x33DBD5CE),
            scrim = Color(0x990B0907),
            status = darkStatus,
        )

        /** Same hues as [Dark] on pure black, for OLED panels. Raised chrome keeps a faint lift so edges stay visible. */
        val TrueBlack: PoctosColors = PoctosColors(
            isDark = true,
            canvas = Color(0xFF000000),
            surface = Color(0xFF000000),
            raised = Color(0xFF141210),
            line = Color(0xFF36302A),
            outline = Color(0xFF7C7168),
            text = Color(0xFFECE8E5),
            textMuted = Color(0xFFAAA199),
            accent = Color(0xFFDBD5CE),
            onAccent = Color(0xFF15120F),
            primaryFill = Color(0x29DBD5CE),
            selected = Color(0x1FDBD5CE),
            selectedChip = Color(0x33DBD5CE),
            onFailed = Color(0xFF000000),
            escapeBackground = Color(0x40DBD5CE),
            scrim = Color(0xB3000000),
            status = darkStatus,
        )

        /** Warm paper, a step off white. Status hues are darkened to keep 4.5:1 against white and against the canvas. */
        val Light: PoctosColors = PoctosColors(
            isDark = false,
            canvas = Color(0xFFF2F0ED),
            surface = Color(0xFFFFFFFF),
            raised = Color(0xFFFAF8F6),
            line = Color(0xFFD7D0C9),
            outline = Color(0xFF91877C),
            text = Color(0xFF241D16),
            textMuted = Color(0xFF665C51),
            accent = Color(0xFF241D16),
            onAccent = Color(0xFFF2F0ED),
            primaryFill = Color(0x1A241D16),
            selected = Color(0x14241D16),
            selectedChip = Color(0x29241D16),
            onFailed = Color(0xFFFFFFFF),
            escapeBackground = Color(0x26241D16),
            scrim = Color(0x66241D16),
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
