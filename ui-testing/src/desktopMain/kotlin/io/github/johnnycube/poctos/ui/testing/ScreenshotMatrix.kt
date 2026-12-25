package io.github.johnnycube.poctos.ui.testing

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.ThresholdValidator
import io.github.johnnycube.poctos.ui.activity.ActivityTiming
import io.github.johnnycube.poctos.ui.activity.LocalActivityTiming
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.layout.LocalLargeRows
import io.github.johnnycube.poctos.ui.layout.LocalShortWindow
import io.github.johnnycube.poctos.ui.layout.ProvideLayoutClass
import io.github.johnnycube.poctos.ui.layout.isShortWindow
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import io.github.johnnycube.poctos.ui.theme.ThemeVariant
import io.github.takahirom.roborazzi.captureRoboImage
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * Window sizes of the matrix, one per [LayoutClass], in dp at density 1. Compact is a phone in portrait, medium an
 * unfolded foldable or a small tablet, expanded a tablet in landscape or a desktop window.
 */
enum class ScreenshotSize(val layoutClass: LayoutClass, val width: Int, val height: Int) {
    COMPACT(LayoutClass.COMPACT, 400, 860),
    MEDIUM(LayoutClass.MEDIUM, 720, 960),
    EXPANDED(LayoutClass.EXPANDED, 1280, 800),
}

/** Themes of the matrix. True black is the dark palette on black and is captured only where it differs in layout. */
enum class ScreenshotTheme(val variant: ThemeVariant) {
    DARK(ThemeVariant.DARK),
    LIGHT(ThemeVariant.LIGHT),
    TRUE_BLACK(ThemeVariant.TRUE_BLACK),
}

/** One cell of the matrix, handed to the content so it can adapt its sample data. */
data class ScreenshotVariant(val size: ScreenshotSize, val theme: ScreenshotTheme) {
    val layoutClass: LayoutClass get() = size.layoutClass
    val fileName: String get() = "${size.name.lowercase()}-${theme.name.lowercase().replace('_', '-')}.png"
}

/**
 * The screenshot matrix every screen needs (CONTRIBUTING.md, "Tests"): compact, medium and expanded width, in dark
 * and light. Renders on the JVM desktop target with Roborazzi, so no emulator and no Robolectric.
 *
 * Golden images live next to the tests, in `<module>/screenshots/<name>/<size>-<theme>.png`, and are committed.
 * `./gradlew build` verifies them (`roborazzi.test.verify=true` in `gradle.properties`); record new ones with
 * `./gradlew recordRoborazziDesktop`. The fonts are bundled in ui-kit, so text renders the same on every machine; a
 * tiny pixel threshold absorbs anti-aliasing differences between JDKs.
 *
 * Usage from any UI module's `desktopTest`:
 *
 *     @Test fun dock() = ScreenshotMatrix.capture("context-dock", height = 140) { ContextDock(sampleState, actions) }
 */
@OptIn(ExperimentalTestApi::class)
object ScreenshotMatrix {
    val sizes: List<ScreenshotSize> = ScreenshotSize.entries
    val themes: List<ScreenshotTheme> = listOf(ScreenshotTheme.DARK, ScreenshotTheme.LIGHT)

    /**
     * How long one rendering may take. The default of a minute is too short when `./gradlew build` runs lint, native
     * compilations and several test JVMs in parallel on a small machine; a slow render is not a failed one.
     */
    val TEST_TIMEOUT: Duration = 5.minutes

    /** Share of pixels that may differ before a comparison fails: anti-aliasing, not layout. */
    const val CHANGE_THRESHOLD: Float = 0.002f

    val options: RoborazziOptions = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(resultValidator = ThresholdValidator(CHANGE_THRESHOLD)),
    )

    /**
     * Captures [content] in every cell of [sizes] by [themes]. [height] overrides the window height for components that
     * do not need a whole screen; [width] overrides the size's width, for a phone narrower than the matrix's compact
     * one, keeping the size's layout class; [fontScale] is the system font size, 2 for the largest Android offers.
     * [interact] runs after the first composition, for states reached by input such as an open picker; it receives the
     * cell so it can find size-specific nodes.
     */
    fun capture(
        name: String,
        sizes: List<ScreenshotSize> = this.sizes,
        themes: List<ScreenshotTheme> = this.themes,
        height: Int? = null,
        width: Int? = null,
        fontScale: Float = 1f,
        interact: DesktopComposeUiTest.(ScreenshotVariant) -> Unit = {},
        content: @Composable (ScreenshotVariant) -> Unit,
    ) {
        for (size in sizes) {
            for (theme in themes) {
                val variant = ScreenshotVariant(size, theme)
                render(variant, height ?: size.height, width ?: size.width, fontScale, content = content) {
                    interact(variant)
                    waitForIdle()
                    onRoot().captureRoboImage("screenshots/$name/${variant.fileName}", roborazziOptions = options)
                }
            }
        }
    }

    /** Width of the large-font cell: the narrowest phone, in dp. */
    const val LARGE_FONT_WIDTH: Int = 320

    /** Android's font size setting at 200 %, the scale WCAG asks text to survive. */
    const val LARGE_FONT_SCALE: Float = 2f

    /**
     * Captures [content] with large text: font scale [LARGE_FONT_SCALE] in a compact window [LARGE_FONT_WIDTH] dp wide, in
     * every theme of [themes], as `screenshots/<name>/large-font-<theme>.png`. [height] is the window's: tall enough by
     * default to show a whole page, so a golden shows every line wrapping and nothing cut.
     */
    fun captureLargeFont(
        name: String,
        themes: List<ScreenshotTheme> = this.themes,
        height: Int = 1600,
        content: @Composable (ScreenshotVariant) -> Unit,
    ) {
        for (theme in themes) {
            val variant = ScreenshotVariant(ScreenshotSize.COMPACT, theme)
            render(variant, height, LARGE_FONT_WIDTH, LARGE_FONT_SCALE, content = content) {
                val file = "large-font-${theme.name.lowercase().replace('_', '-')}.png"
                onRoot().captureRoboImage("screenshots/$name/$file", roborazziOptions = options)
            }
        }
    }

    /**
     * Captures [content] on a phone held sideways at font scale [LARGE_FONT_SCALE], where the window is short
     * ([LocalShortWindow]): a small phone in the medium class and a large one in the expanded class, as
     * `screenshots/<name>/sideways-<size>-<theme>.png`.
     */
    fun captureSideways(
        name: String,
        themes: List<ScreenshotTheme> = listOf(ScreenshotTheme.DARK),
        interact: DesktopComposeUiTest.(ScreenshotVariant) -> Unit = {},
        content: @Composable (ScreenshotVariant) -> Unit,
    ) {
        for ((size, window) in SIDEWAYS) {
            for (theme in themes) {
                val variant = ScreenshotVariant(size, theme)
                render(variant, window.second, window.first, LARGE_FONT_SCALE, windowed = true, content = content) {
                    interact(variant)
                    waitForIdle()
                    onRoot().captureRoboImage("screenshots/$name/sideways-${variant.fileName}", roborazziOptions = options)
                }
            }
        }
    }

    /** The windows of [captureSideways], width and height in dp. */
    val SIDEWAYS: Map<ScreenshotSize, Pair<Int, Int>> =
        mapOf(ScreenshotSize.MEDIUM to (780 to 360), ScreenshotSize.EXPANDED to (923 to 411))

    /**
     * Renders [content] in one cell without capturing, for Compose UI tests that need a forced size class and the real
     * theme (fonts included, so text measures as in the app). [windowed]: the height is the app window's, so a low one is a
     * short window as [AdaptiveLayout][io.github.johnnycube.poctos.ui.layout.AdaptiveLayout] finds it; else it is only the
     * room a component is given.
     */
    fun render(
        variant: ScreenshotVariant,
        height: Int = variant.size.height,
        width: Int = variant.size.width,
        fontScale: Float = 1f,
        windowed: Boolean = false,
        content: @Composable (ScreenshotVariant) -> Unit,
        block: DesktopComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest(width = width, height = height, testTimeout = TEST_TIMEOUT) {
        setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale),
                LocalShortWindow provides (windowed && isShortWindow(height.dp, fontScale)),
            ) {
                Themed(variant) { content(variant) }
            }
        }
        waitForIdle()
        block()
    }
}

/** [content] with the app's setting Rows and keys on Large, as the app's root provides it. */
@Composable
fun LargeRows(content: @Composable () -> Unit) = CompositionLocalProvider(LocalLargeRows provides true, content = content)

/**
 * Theme, size class and a canvas-coloured background, as the app provides them at its root. Activity indicators get
 * [ActivityTiming.Still]: busy states show without the delay and draw one fixed frame, so their screenshots are
 * deterministic. A test of the timing itself provides [ActivityTiming.Default] inside its content.
 */
@Composable
fun Themed(variant: ScreenshotVariant, content: @Composable () -> Unit) {
    PoctosTheme(variant.theme.variant) {
        ProvideLayoutClass(variant.layoutClass) {
            CompositionLocalProvider(LocalActivityTiming provides ActivityTiming.Still) {
                Surface(Modifier.fillMaxSize(), color = PoctosTheme.colors.canvas, contentColor = PoctosTheme.colors.text) {
                    content()
                }
            }
        }
    }
}
