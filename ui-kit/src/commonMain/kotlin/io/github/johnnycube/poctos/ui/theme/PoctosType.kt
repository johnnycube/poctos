package io.github.johnnycube.poctos.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.atkinson_next_bold
import io.github.johnnycube.poctos.ui.resources.atkinson_next_medium
import io.github.johnnycube.poctos.ui.resources.atkinson_next_regular
import io.github.johnnycube.poctos.ui.resources.atkinson_next_semibold
import io.github.johnnycube.poctos.ui.resources.jetbrains_mono_nf_regular
import io.github.johnnycube.poctos.ui.resources.jetbrains_mono_nf_semibold
import org.jetbrains.compose.resources.Font
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Monospace styles for what the cluster names: identifiers, kind short names, cluster codes, YAML and logs.
 *
 * JetBrains Mono Nerd Font Mono, in a copy made by `ui-kit/tools/mono_font.py`: no ligatures, so `->` and `!=` stay what
 * the machine wrote, and the slashed zero as the default zero, so `0`/`O` stay apart as `1`/`l`/`I` do. It has box
 * drawing, block, powerline and icon glyphs, so a prompt or a TUI in a log or a terminal draws without missing-glyph
 * boxes. Its x-height is 0.55 em against 0.50 em of the text face, so the mono sizes are one sp below their sans
 * neighbours and read as large. Bundled (SIL OFL, `ui-kit/licenses`), which also makes screenshot tests render the same
 * on every machine.
 */
@Immutable
class PoctosType(
    /** Names in lists and pickers. */
    val mono: TextStyle,
    /** Second line of a row, timestamps, short names in pickers. */
    val monoSmall: TextStyle,
    /** Cluster code and kind short name in the dock and the rail. */
    val code: TextStyle,
    /** Palette input. Large enough to read while typing on a phone. */
    val command: TextStyle,
    /**
     * A CA fingerprint, compared group by group against another screen. It keeps the 13 sp of the old second-line style
     * instead of following [monoSmall] down: the user reads every character of it, and at 13 sp half of it, eight
     * groups, still fits one line of a phone's card.
     */
    val fingerprint: TextStyle,
    /**
     * Logs and terminal output, on a cell grid: the size is moved by a fraction of an sp so that a character is a whole
     * number of pixels wide, and the line is the font's own cell, 1.32 em, less one pixel. Box drawing, blocks and
     * powerline glyphs then meet their neighbours in the row and in the next row without seams.
     */
    val terminal: TextStyle,
)

internal val LocalPoctosType = staticCompositionLocalOf<PoctosType> { error("PoctosTheme is missing") }

@Composable
internal fun sansFamily(): FontFamily = FontFamily(
    Font(Res.font.atkinson_next_regular, FontWeight.Normal),
    Font(Res.font.atkinson_next_medium, FontWeight.Medium),
    Font(Res.font.atkinson_next_semibold, FontWeight.SemiBold),
    Font(Res.font.atkinson_next_bold, FontWeight.Bold),
)

@Composable
internal fun monoFamily(): FontFamily = FontFamily(
    Font(Res.font.jetbrains_mono_nf_regular, FontWeight.Normal),
    Font(Res.font.jetbrains_mono_nf_semibold, FontWeight.SemiBold),
)

private fun style(family: FontFamily, size: TextUnit, line: TextUnit, weight: FontWeight, tracking: TextUnit = 0.sp) =
    TextStyle(fontFamily = family, fontSize = size, lineHeight = line, fontWeight = weight, letterSpacing = tracking)

/**
 * A compact scale for a dense tool: body at 15sp, steps of roughly a minor third, no display sizes beyond 28sp. All
 * sizes are in sp, so the system font scale applies everywhere. The larger display and headline slots are capped at 28sp
 * and still set: Material's defaults for them use the platform's default family, which differs per OS.
 */
internal fun materialTypography(sans: FontFamily): Typography = Typography(
    displayLarge = style(sans, 28.sp, 34.sp, FontWeight.SemiBold, (-0.2).sp),
    displayMedium = style(sans, 28.sp, 34.sp, FontWeight.SemiBold, (-0.2).sp),
    displaySmall = style(sans, 28.sp, 34.sp, FontWeight.SemiBold, (-0.2).sp),
    headlineLarge = style(sans, 24.sp, 30.sp, FontWeight.SemiBold),
    headlineMedium = style(sans, 24.sp, 30.sp, FontWeight.SemiBold),
    headlineSmall = style(sans, 22.sp, 28.sp, FontWeight.SemiBold),
    titleLarge = style(sans, 20.sp, 26.sp, FontWeight.SemiBold),
    titleMedium = style(sans, 16.sp, 22.sp, FontWeight.SemiBold),
    titleSmall = style(sans, 14.sp, 20.sp, FontWeight.Medium),
    bodyLarge = style(sans, 16.sp, 24.sp, FontWeight.Normal),
    bodyMedium = style(sans, 15.sp, 22.sp, FontWeight.Normal),
    bodySmall = style(sans, 13.sp, 18.sp, FontWeight.Normal),
    labelLarge = style(sans, 14.sp, 20.sp, FontWeight.Medium),
    labelMedium = style(sans, 13.sp, 18.sp, FontWeight.Medium),
    labelSmall = style(sans, 12.sp, 16.sp, FontWeight.Medium, 0.2.sp),
)

internal fun poctosType(mono: FontFamily, density: Density): PoctosType = PoctosType(
    mono = style(mono, 14.sp, 22.sp, FontWeight.Normal),
    monoSmall = style(mono, 12.sp, 18.sp, FontWeight.Normal),
    code = style(mono, 14.sp, 20.sp, FontWeight.SemiBold),
    command = style(mono, 16.sp, 24.sp, FontWeight.Normal),
    fingerprint = style(mono, 13.sp, 20.sp, FontWeight.Normal),
    terminal = terminalStyle(mono, density),
)

private fun terminalStyle(mono: FontFamily, density: Density): TextStyle = with(density) {
    val advance = (TERMINAL_SIZE.toPx() * MONO_ADVANCE).roundToInt().coerceAtLeast(1)
    // The rasteriser takes the size in 64ths of a pixel, so the size nearest to a whole-pixel advance is a little off
    // it; over a line that adds up to a quarter pixel and a seam. The letter spacing takes the remainder back.
    val size = (advance / MONO_ADVANCE * SIZE_STEPS).roundToInt() / SIZE_STEPS
    val spacing = advance - size * MONO_ADVANCE
    // One pixel less than the cell, so the full-height glyphs of two rows overlap instead of leaving a seam.
    val line = floor(size * MONO_CELL - 1f)
    style(mono, size.toSp(), line.toSp(), FontWeight.Normal, spacing.toSp())
        .copy(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))
}

private val TERMINAL_SIZE = 12.sp

/** Advance of every glyph of the mono face, in em. */
private const val MONO_ADVANCE = 0.6f
private const val SIZE_STEPS = 64f

/** Ascent plus descent of the mono face, in em: the height of one terminal cell. */
private const val MONO_CELL = 1.32f
