package io.github.johnnycube.poctos.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.status.HealthState

/**
 * The app theme. Material components read [MaterialTheme]; app components read [PoctosTheme.colors] and
 * [PoctosTheme.type], which carry the meanings Material has no slot for (status, monospace).
 */
@Composable
fun PoctosTheme(variant: ThemeVariant = ThemeVariant.DARK, content: @Composable () -> Unit) {
    val colors = PoctosColors.of(variant)
    val sans = sansFamily()
    val mono = monoFamily()
    val typography = remember(sans) { materialTypography(sans) }
    val density = LocalDensity.current
    val type = remember(mono, density) { poctosType(mono, density) }
    CompositionLocalProvider(
        LocalPoctosColors provides colors,
        LocalPoctosType provides type,
        LocalTextSelectionColors provides TextSelectionColors(colors.accent, colors.textSelection),
    ) {
        MaterialTheme(colorScheme = colors.toColorScheme(), typography = typography, shapes = MaterialShapes, content = content)
    }
}

object PoctosTheme {
    val colors: PoctosColors
        @Composable @ReadOnlyComposable
        get() = LocalPoctosColors.current

    val type: PoctosType
        @Composable @ReadOnlyComposable
        get() = LocalPoctosType.current
}

/**
 * The forms of poctos are slabs, as in its mark, where pock8s has the round forms of its loop. One scale, each step
 * twice the one before: marks, controls, containers. A button is a control, so it is a slab and not a pill; pass
 * [control] to every Material button, whose default shape does not come from the theme.
 */
object PoctosShapes {
    /** Bars and other small marks. */
    val mark: Shape = RoundedCornerShape(2.dp)

    /** Everything that is tapped: buttons, chips, tiles, and the notices inside a card. */
    val control: Shape = RoundedCornerShape(4.dp)

    /** Everything that holds content: cards, dialogs, popovers. */
    val container: Shape = RoundedCornerShape(8.dp)

    /** A sheet that grows from the bottom edge. */
    val sheet: Shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)
}

private val MaterialShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(8.dp),
)

/**
 * Every role a Material component of the app can reach is set from the app's tokens, so none falls back to Material's
 * baseline purple: selected chips take [PoctosColors.selectedChip], control edges [PoctosColors.outline], and the label
 * on an error fill [PoctosColors.onFailed].
 */
private fun PoctosColors.toColorScheme(): ColorScheme {
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    val failed = status(HealthState.FAILED)
    val selectedChipOnCanvas = selectedChip.compositeOver(canvas)
    return base.copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = selected.compositeOver(canvas),
        onPrimaryContainer = text,
        inversePrimary = accent,
        secondary = textMuted,
        onSecondary = canvas,
        secondaryContainer = selectedChipOnCanvas,
        onSecondaryContainer = text,
        tertiary = accent,
        onTertiary = onAccent,
        tertiaryContainer = selectedChipOnCanvas,
        onTertiaryContainer = text,
        background = canvas,
        onBackground = text,
        surface = surface,
        onSurface = text,
        surfaceVariant = raised,
        onSurfaceVariant = textMuted,
        surfaceTint = Color.Transparent,
        inverseSurface = text,
        inverseOnSurface = canvas,
        surfaceBright = raised,
        surfaceDim = canvas,
        surfaceContainerLowest = canvas,
        surfaceContainerLow = surface,
        surfaceContainer = raised,
        surfaceContainerHigh = raised,
        surfaceContainerHighest = raised,
        outline = outline,
        outlineVariant = line,
        error = failed,
        onError = onFailed,
        errorContainer = failed.copy(alpha = 0.18f).compositeOver(canvas),
        onErrorContainer = text,
        scrim = scrim,
    )
}
