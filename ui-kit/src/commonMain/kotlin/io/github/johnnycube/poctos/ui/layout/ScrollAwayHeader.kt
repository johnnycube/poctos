package io.github.johnnycube.poctos.ui.layout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.chips.IconAction
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.header_show
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * A screen's [header] above its [content], which scrolls on its own. In a short window ([LocalShortWindow]) the header
 * would leave it a line or nothing: there the two share one scroll, and the content is as high as the whole pane. Down
 * first moves the header out, then the list; up the other way round, and a focus that goes to the header brings it back.
 *
 * [longContent]: a log of thousands of lines, at the end of which the way up to the header would be too long: while it is
 * out of sight, a button at the top brings it back. With [onRefresh] the content refreshes when it is pulled down at its
 * top.
 */
@Composable
fun ScrollAwayHeader(
    header: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    onRefresh: (() -> Unit)? = null,
    longContent: Boolean = false,
    content: @Composable () -> Unit,
) {
    if (!LocalShortWindow.current) {
        Column(modifier.fillMaxSize()) {
            header()
            Pulled(onRefresh, Modifier.weight(1f).fillMaxWidth(), content)
        }
        return
    }
    val scroll = rememberScrollState()
    Pulled(onRefresh, modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val pane = maxHeight
            Column(Modifier.fillMaxSize().nestedScroll(remember(scroll) { HeaderFirst(scroll) }).verticalScroll(scroll)) {
                header()
                Box(Modifier.fillMaxWidth().height(pane)) { content() }
            }
            // Gone with the last pixel of the header, not with the first: what is half seen needs no button.
            val gone by remember(scroll) { derivedStateOf { scroll.maxValue > 0 && scroll.value == scroll.maxValue } }
            if (longContent && gone) {
                val scope = rememberCoroutineScope()
                Surface(
                    shape = PoctosShapes.control,
                    color = PoctosTheme.colors.raised,
                    border = BorderStroke(1.dp, PoctosTheme.colors.outline),
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                ) {
                    IconAction(
                        PoctosIcons.ChevronUp,
                        stringResource(Res.string.header_show),
                        { scope.launch { scroll.animateScrollTo(0) } },
                        Modifier.testTag(SHOW_HEADER_TAG),
                    )
                }
            }
        }
    }
}

/** Test tag of the button that brings a header back. */
const val SHOW_HEADER_TAG: String = "show-header"

/** The way down belongs to the header until it is gone; the way up is the list's first, which needs no help. */
private class HeaderFirst(private val scroll: ScrollState) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        if (available.y < 0 && scroll.canScrollForward) Offset(0f, -scroll.dispatchRawDelta(-available.y)) else Offset.Zero
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Pulled(onRefresh: (() -> Unit)?, modifier: Modifier, content: @Composable () -> Unit) {
    if (onRefresh == null) {
        Box(modifier) { content() }
    } else {
        // Never its own spinner: the progress line says that a refresh runs.
        PullToRefreshBox(isRefreshing = false, onRefresh = onRefresh, modifier = modifier) { content() }
    }
}
