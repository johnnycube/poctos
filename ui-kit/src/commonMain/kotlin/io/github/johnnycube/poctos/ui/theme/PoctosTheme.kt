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
    val type = remember(mono) { poctosType(mono) }
    CompositionLocalProvider(
        LocalPoctosColors provides colors,
        LocalPoctosType provides type,
        LocalTextSelectionColors provides TextSelectionColors(colors.accent, colors.accent.copy(alpha = 0.35f)),
    ) {
        MaterialTheme(colorScheme = colors.toColorScheme(), typography = typography, shapes = PoctosShapes, content = content)
    }
}

object PoctosTheme {
    val colors: PoctosColors
        @Composable @ReadOnlyComposable get() = LocalPoctosColors.current

    val type: PoctosType
        @Composable @ReadOnlyComposable get() = LocalPoctosType.current
}

/**
 * Small radii for controls and rows, one larger radius for surfaces that float (sheets, dialogs). Hierarchy shows in the
 * shape, so a chip never looks like a card.
 */
private val PoctosShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private fun PoctosColors.toColorScheme(): ColorScheme {
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = accent.copy(alpha = 0.18f),
        onPrimaryContainer = text,
        secondary = textMuted,
        onSecondary = canvas,
        background = canvas,
        onBackground = text,
        surface = surface,
        onSurface = text,
        surfaceVariant = raised,
        onSurfaceVariant = textMuted,
        surfaceContainerLowest = canvas,
        surfaceContainerLow = surface,
        surfaceContainer = raised,
        surfaceContainerHigh = raised,
        surfaceContainerHighest = raised,
        outline = line,
        outlineVariant = line,
        error = status(HealthState.FAILED),
        scrim = scrim,
    )
}
