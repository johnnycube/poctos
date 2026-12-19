package io.github.johnnycube.poctos.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The numbers of the sibling contract (spec, "Look: the sibling contract"). The shared ones are those of pock8s; a
 * change here is a change of the contract, which the spec and pock8s change with it. The deliberate differences are
 * asserted too, so that one cannot go away or grow without the spec's list of differences being read again.
 */
class SiblingContractTest {
    @Test
    fun theSpacingIsThatOfPock8s() {
        assertEquals(20.dp, Dimensions.ScreenInset)
        assertEquals(48.dp, Dimensions.MinTouchTarget)
        assertEquals(64.dp, Dimensions.DockHeight)
        assertEquals(88.dp, Dimensions.RailWidth)
        assertEquals(56.dp, Dimensions.BreadcrumbHeight)
    }

    @Test
    fun theTypeScaleIsThatOfPock8s() {
        val type = themed().first
        val scale = mapOf(
            "displayLarge" to type.displayLarge, "headlineLarge" to type.headlineLarge, "headlineSmall" to type.headlineSmall,
            "titleLarge" to type.titleLarge, "titleMedium" to type.titleMedium, "titleSmall" to type.titleSmall,
            "bodyLarge" to type.bodyLarge, "bodyMedium" to type.bodyMedium, "bodySmall" to type.bodySmall,
            "labelLarge" to type.labelLarge, "labelMedium" to type.labelMedium, "labelSmall" to type.labelSmall,
        )
        assertEquals(SHARED_SCALE, scale.mapValues { (_, style) -> style.sizeAndLine() })
    }

    /** Different on purpose: a list row of poctos holds three lines (name, address and version, status). */
    @Test
    fun aListRowIsTallerThanPock8sHomeRow() {
        assertEquals(72.dp, Dimensions.ListRowMinHeight)
    }

    /** Different on purpose until pock8s takes JetBrains Mono: its x-height is larger than Atkinson Mono's, so one sp less. */
    @Test
    fun theMonoSizesAreOneStepBelowPock8s() {
        val type = themed().second
        assertEquals(14.sp to 22.sp, type.mono.sizeAndLine())
        assertEquals(12.sp to 18.sp, type.monoSmall.sizeAndLine())
        assertEquals(14.sp to 20.sp, type.code.sizeAndLine())
        assertEquals(16.sp to 24.sp, type.command.sizeAndLine())
    }

    /** Different on purpose: petrol is poctos's own hue. pock8s has violet, and gets Kubernetes blue (decided). */
    @Test
    fun theAccentIsPetrol() {
        assertEquals(Color(0xFF00687A), PoctosColors.Light.accent)
        assertEquals(Color(0xFF56C7D9), PoctosColors.Dark.accent)
        assertEquals(Color(0xFF56C7D9), PoctosColors.TrueBlack.accent)
    }

    /** Different today: the chrome of poctos has no tint, that of pock8s is a cool slate until it takes these greys (decided). */
    @Test
    fun theNeutralsHaveNoTint() {
        ThemeVariant.entries.map(PoctosColors::of).forEach { colors ->
            with(colors) { listOf(canvas, surface, raised, line, outline, text, textMuted, escapeBackground, scrim) }.forEach {
                assertTrue(it.red == it.green && it.green == it.blue, "$it has a tint")
            }
        }
    }

    /** Different on purpose: pock8s's light Healthy, 1B7F50, is 4.46:1 on the canvas F2F2F2, below 4.5:1 as status text. */
    @Test
    fun lightHealthyIsDarkerThanPock8sForTheGreyCanvas() {
        assertEquals(Color(0xFF157B4D), PoctosColors.Light.status(HealthState.HEALTHY))
        assertEquals(Color(0xFF4FC48C), PoctosColors.Dark.status(HealthState.HEALTHY))
    }

    /** The type scale as PoctosTheme gives it to the screens. */
    private fun themed(): Pair<Typography, PoctosType> {
        var found: Pair<Typography, PoctosType>? = null
        ScreenshotMatrix.render(ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.LIGHT), content = {
            found = MaterialTheme.typography to PoctosTheme.type
        }) { waitForIdle() }
        return checkNotNull(found)
    }

    private fun TextStyle.sizeAndLine(): Pair<TextUnit, TextUnit> = fontSize to lineHeight

    private companion object {
        /** pock8s ui-kit, Pock8sType.kt, main at 09eb51d. */
        val SHARED_SCALE = mapOf(
            "displayLarge" to (28.sp to 34.sp), "headlineLarge" to (24.sp to 30.sp), "headlineSmall" to (22.sp to 28.sp),
            "titleLarge" to (20.sp to 26.sp), "titleMedium" to (16.sp to 22.sp), "titleSmall" to (14.sp to 20.sp),
            "bodyLarge" to (16.sp to 24.sp), "bodyMedium" to (15.sp to 22.sp), "bodySmall" to (13.sp to 18.sp),
            "labelLarge" to (14.sp to 20.sp), "labelMedium" to (13.sp to 18.sp), "labelSmall" to (12.sp to 16.sp),
        )
    }
}
