package io.github.johnnycube.poctos.ui.testing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.LocalPlatformWindowInsets
import androidx.compose.ui.platform.PlatformInsets
import androidx.compose.ui.platform.PlatformWindowInsets

/**
 * A window with what a phone has and a desktop window has not: a camera hole of [cutoutLeft] at its left side, where it is
 * when the phone is held sideways, and an on-screen keyboard of [keyboard] at its bottom, both in pixels at density 1.
 * A sheet that is open does not move when [keyboard] changes: compose it anew for each height, with a `key`.
 */
@OptIn(InternalComposeUiApi::class)
@Composable
fun FakeInsets(cutoutLeft: Int = 0, keyboard: Int = 0, content: @Composable () -> Unit) {
    val insets = object : PlatformWindowInsets {
        override val displayCutout: PlatformInsets = PlatformInsets(left = cutoutLeft)
        override val ime: PlatformInsets = PlatformInsets(bottom = keyboard)
    }
    CompositionLocalProvider(LocalPlatformWindowInsets provides insets, content = content)
}
