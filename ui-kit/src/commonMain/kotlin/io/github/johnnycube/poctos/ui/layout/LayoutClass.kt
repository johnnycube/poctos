package io.github.johnnycube.poctos.ui.layout

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The window size class every screen is built against (spec, "Adaptive layout"). It is computed from the width the app
 * window gives us, never from the device type: a phone in landscape, a foldable, a tablet in split screen and a desktop
 * window all land on the class their width deserves.
 */
enum class LayoutClass {
    /** Phone portrait: bottom context dock, one pane, bottom sheets. */
    COMPACT,

    /** Foldable, small tablet, phone landscape: the dock stays, list and detail sit side by side. */
    MEDIUM,

    /** Tablet landscape, desktop: left rail, breadcrumb, list and detail, bottom panel. */
    EXPANDED,
    ;

    val usesDock: Boolean get() = this != EXPANDED

    val showsListAndDetail: Boolean get() = this != COMPACT

    companion object {
        /** Material 3 window width breakpoints. */
        val MediumMinWidth: Dp = 600.dp
        val ExpandedMinWidth: Dp = 840.dp

        fun fromWidth(width: Dp): LayoutClass = when {
            width >= ExpandedMinWidth -> EXPANDED
            width >= MediumMinWidth -> MEDIUM
            else -> COMPACT
        }
    }
}

/**
 * The current size class. Static, because it changes only when the window is resized, and then everything below
 * recomposes anyway. Tests and screenshots provide it directly to force a class.
 */
val LocalLayoutClass = staticCompositionLocalOf { LayoutClass.COMPACT }

/**
 * Measures the space the app window gives the content and provides the matching [LayoutClass]. Placed once at the root
 * of the app, so split screen and freeform resizing reclassify on the next layout pass.
 */
@Composable
fun AdaptiveLayout(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    BoxWithConstraints(modifier) {
        CompositionLocalProvider(LocalLayoutClass provides LayoutClass.fromWidth(maxWidth)) {
            content()
        }
    }
}

/** Forces a size class, for tests, screenshots and previews. */
@Composable
fun ProvideLayoutClass(layoutClass: LayoutClass, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutClass provides layoutClass, content = content)
}
