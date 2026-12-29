package io.github.johnnycube.poctos.ui.layout

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The room below the last row of a list in an expanded window. The taskbar that a slow swipe up brings on a tablet floats
 * over the app: Android reports 32 dp for it and draws 101 dp, so it covers 69 dp of a pane, which ends above the 32
 * (measured on an emulated tablet of 1280 x 800 dp at 320 dpi with Android 17, the google_apis image of android-37.0; other
 * versions were not measured). pock8s needs less, as its activity panel stands below its lists.
 */
val ListEndRoom: Dp = 72.dp

/**
 * What a list has below its last row, so that the row can be scrolled clear of a floating taskbar: [ListEndRoom] in an
 * expanded window and nothing elsewhere, but never less than [least], the list's own margin. A phone held sideways has no
 * such bar and no height to give. An open keyboard stands where the taskbar would, and leaves too few rows to give one away.
 */
@Composable
fun listEndRoom(least: Dp = 0.dp): Dp {
    val density = LocalDensity.current
    val keyboard = WindowInsets.ime
    // Derived, so that a keyboard sliding in does not compose the list again in each frame.
    val typing by remember(keyboard, density) { derivedStateOf { keyboard.getBottom(density) > 0 } }
    val low = with(density) { LocalWindowInfo.current.containerSize.height.toDp() } < LowWindow
    return if (LocalLayoutClass.current == LayoutClass.EXPANDED && !low && !typing) maxOf(least, ListEndRoom) else least
}
