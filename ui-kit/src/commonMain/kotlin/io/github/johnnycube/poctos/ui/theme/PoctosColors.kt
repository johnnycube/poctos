package io.github.johnnycube.poctos.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import io.github.johnnycube.poctos.domain.status.HealthState

/** The three themes the spec asks for: dark by default, an optional true black variant for OLED, and light. */
enum class ThemeVariant { DARK, TRUE_BLACK, LIGHT }

/**
 * Every colour the app uses, by meaning. Chrome is a quiet blue-grey slate; colour is reserved for what it means:
 * status and focus. The accent is violet on purpose, because green, blue, amber, red and grey are all
 * taken by the six health states, and an accent that looks like a status would lie.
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
    /** Focus, the command button, the selected row. Never a status. */
    val accent: Color,
    val onAccent: Color,
    /** Tint of a selected row or tile: the accent, thin enough for muted text and every status colour to keep 4.5:1. */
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
            canvas = Color(0xFF151B20),
            surface = Color(0xFF1A2228),
            raised = Color(0xFF212B33),
            line = Color(0xFF34414B),
            outline = Color(0xFF657682),
            text = Color(0xFFE4EAEE),
            textMuted = Color(0xFF97A5AF),
            accent = Color(0xFFB9A4FF),
            onAccent = Color(0xFF1D1440),
            selected = Color(0x24B9A4FF),
            selectedChip = Color(0x33B9A4FF),
            onFailed = Color(0xFF151B20),
            escapeBackground = Color(0x33B9A4FF),
            scrim = Color(0x99070A0C),
            status = darkStatus,
        )

        /** Same hues as [Dark] on pure black, for OLED panels. Raised chrome keeps a faint lift so edges stay visible. */
        val TrueBlack: PoctosColors = PoctosColors(
            isDark = true,
            canvas = Color(0xFF000000),
            surface = Color(0xFF000000),
            raised = Color(0xFF0F1316),
            line = Color(0xFF29323A),
            outline = Color(0xFF657682),
            text = Color(0xFFE4EAEE),
            textMuted = Color(0xFF97A5AF),
            accent = Color(0xFFB9A4FF),
            onAccent = Color(0xFF1D1440),
            selected = Color(0x24B9A4FF),
            selectedChip = Color(0x33B9A4FF),
            onFailed = Color(0xFF000000),
            escapeBackground = Color(0x40B9A4FF),
            scrim = Color(0xB3000000),
            status = darkStatus,
        )

        /** Cool paper, not cream. Status hues are darkened to keep 4.5:1 against white and against the canvas. */
        val Light: PoctosColors = PoctosColors(
            isDark = false,
            canvas = Color(0xFFEDF1F3),
            surface = Color(0xFFFFFFFF),
            raised = Color(0xFFF7F9FA),
            line = Color(0xFFC9D3D9),
            outline = Color(0xFF7D8B95),
            text = Color(0xFF172027),
            textMuted = Color(0xFF52606A),
            accent = Color(0xFF5B3FD0),
            onAccent = Color(0xFFFFFFFF),
            selected = Color(0x245B3FD0),
            selectedChip = Color(0x295B3FD0),
            onFailed = Color(0xFFFFFFFF),
            escapeBackground = Color(0x265B3FD0),
            scrim = Color(0x66172027),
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
