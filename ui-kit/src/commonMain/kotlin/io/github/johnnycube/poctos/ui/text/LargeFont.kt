package io.github.johnnycube.poctos.ui.text

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp

/**
 * From this font scale on, a phone's line holds so few characters that a name or an address cut to one line loses what
 * tells it apart from its neighbours: three control planes all read "talo…".
 */
const val LARGE_FONT_SCALE: Float = 1.3f

/** Lines a name may take (hostname, service, etcd member, endpoint): wrapped whole, an ellipsis only after that. */
const val NAME_LINES: Int = 3

/**
 * Lines for a second line of a row or a header (addresses, version details, a status reason): one at the normal font
 * size, where it rarely needs more and a cut keeps the rows even, [NAME_LINES] at a large font size.
 */
@Composable
@ReadOnlyComposable
fun detailLines(): Int = if (LocalDensity.current.fontScale >= LARGE_FONT_SCALE) NAME_LINES else 1

/**
 * An icon beside text, grown with the text: [this] dp at the normal font size, and through the same sp curve as the text
 * (non-linear on Android 14 and later) at a larger one, so a glyph stays the size of the word it stands beside.
 */
@Composable
@ReadOnlyComposable
fun Dp.scaledLikeText(): Dp = with(LocalDensity.current) { value.sp.toDp() }
