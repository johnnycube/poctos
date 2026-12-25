package io.github.johnnycube.poctos.ui.testing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.LocalPlatformWindowInsets
import androidx.compose.ui.platform.PlatformInsets
import androidx.compose.ui.platform.PlatformWindowInsets

/**
 * A window with what a phone has and a desktop window has not: a camera hole of [cutoutLeft] at its left side, where it is
 * when the phone is held sideways, or of [cutoutTop] at its top, an on-screen keyboard of [keyboard] and a navigation bar of
 * [bar] at its bottom, all in pixels at density 1. An open sheet follows [keyboard] when it changes, as on a phone.
 */
@OptIn(InternalComposeUiApi::class)
@Composable
fun FakeInsets(cutoutLeft: Int = 0, keyboard: Int = 0, cutoutTop: Int = 0, bar: Int = 0, content: @Composable () -> Unit) {
    val insets = object : PlatformWindowInsets {
        override val displayCutout: PlatformInsets = PlatformInsets(left = cutoutLeft, top = cutoutTop)
        override val ime: PlatformInsets = PlatformInsets(bottom = keyboard)
        override val navigationBars: PlatformInsets = PlatformInsets(bottom = bar)
        override val systemBars: PlatformInsets = PlatformInsets(bottom = bar)
    }
    CompositionLocalProvider(LocalPlatformWindowInsets provides insets, content = content)
}
