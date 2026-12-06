package io.github.johnnycube.poctos.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.atkinson_mono_regular
import io.github.johnnycube.poctos.ui.resources.atkinson_mono_semibold
import io.github.johnnycube.poctos.ui.resources.atkinson_next_bold
import io.github.johnnycube.poctos.ui.resources.atkinson_next_medium
import io.github.johnnycube.poctos.ui.resources.atkinson_next_regular
import io.github.johnnycube.poctos.ui.resources.atkinson_next_semibold
import org.jetbrains.compose.resources.Font

/**
 * Monospace styles for what the cluster names: identifiers, kind short names, cluster codes, YAML and logs.
 *
 * One family in two widths. Atkinson Hyperlegible was drawn for low-vision readers and keeps `0`/`O`, `1`/`l`/`I` and
 * `rn`/`m` apart, which is exactly what reading `api-7d9f8-x2k4q` on a phone in a hurry needs. The mono cut shares its
 * shapes, so a pod name in a sentence does not look pasted in. Both are bundled (SIL OFL, `ui-kit/licenses`), which also
 * makes screenshot tests render the same on every machine.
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
    Font(Res.font.atkinson_mono_regular, FontWeight.Normal),
    Font(Res.font.atkinson_mono_semibold, FontWeight.SemiBold),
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

internal fun poctosType(mono: FontFamily): PoctosType = PoctosType(
    mono = style(mono, 15.sp, 22.sp, FontWeight.Normal),
    monoSmall = style(mono, 13.sp, 18.sp, FontWeight.Normal),
    code = style(mono, 15.sp, 20.sp, FontWeight.SemiBold),
    command = style(mono, 17.sp, 24.sp, FontWeight.Normal),
)
