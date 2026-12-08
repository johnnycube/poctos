package io.github.johnnycube.poctos.feature.logs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.feature.logs.resources.Res
import io.github.johnnycube.poctos.feature.logs.resources.logs_copied
import io.github.johnnycube.poctos.feature.logs.resources.logs_copied_newest
import io.github.johnnycube.poctos.feature.logs.resources.logs_copy
import io.github.johnnycube.poctos.feature.logs.resources.logs_copy_description
import io.github.johnnycube.poctos.feature.logs.resources.logs_ended
import io.github.johnnycube.poctos.feature.logs.resources.logs_ended_empty
import io.github.johnnycube.poctos.feature.logs.resources.logs_filter_clear
import io.github.johnnycube.poctos.feature.logs.resources.logs_filter_placeholder
import io.github.johnnycube.poctos.feature.logs.resources.logs_filtered_empty
import io.github.johnnycube.poctos.feature.logs.resources.logs_follow
import io.github.johnnycube.poctos.feature.logs.resources.logs_follow_again
import io.github.johnnycube.poctos.feature.logs.resources.logs_follow_description
import io.github.johnnycube.poctos.feature.logs.resources.logs_kernel_title
import io.github.johnnycube.poctos.feature.logs.resources.logs_lines
import io.github.johnnycube.poctos.feature.logs.resources.logs_lines_filtered
import io.github.johnnycube.poctos.feature.logs.resources.logs_opening
import io.github.johnnycube.poctos.feature.logs.resources.logs_stopped
import io.github.johnnycube.poctos.feature.logs.resources.logs_subtitle_kernel
import io.github.johnnycube.poctos.feature.logs.resources.logs_subtitle_service
import io.github.johnnycube.poctos.feature.logs.resources.logs_waiting
import io.github.johnnycube.poctos.feature.logs.resources.logs_wrap
import io.github.johnnycube.poctos.feature.logs.resources.logs_wrap_description
import io.github.johnnycube.poctos.ui.activity.ActivityBar
import io.github.johnnycube.poctos.ui.chips.IconAction
import io.github.johnnycube.poctos.ui.chips.RowAction
import io.github.johnnycube.poctos.ui.chips.TextAction
import io.github.johnnycube.poctos.ui.chips.ToggleChip
import io.github.johnnycube.poctos.ui.failure.FailureAction
import io.github.johnnycube.poctos.ui.failure.failureText
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.layout.LocalLayoutClass
import io.github.johnnycube.poctos.ui.layout.TitleWithActions
import io.github.johnnycube.poctos.ui.status.StatusGlyph
import io.github.johnnycube.poctos.ui.text.EXPANDABLE_MAX_LENGTH
import io.github.johnnycube.poctos.ui.text.LARGE_FONT_SCALE
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.text.detailLines
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

object LogsTags {
    const val TITLE = "logs-title"
    const val FILTER = "logs-filter"
    const val FOLLOW = "logs-follow"
    const val WRAP = "logs-wrap"
    const val COPY = "logs-copy"
    const val COPIED = "logs-copied"
    const val STOPPED = "logs-stopped"
    const val FAILURE = "logs-failure"
    const val EMPTY = "logs-empty"
}

/** How long the copy notice stays. Long enough to read twice; the polite live region says it once. */
private const val COPIED_SHOWN_MILLIS = 6_000L

/** The share of the screen's height a stopped stream's banner may take before it scrolls. */
private const val BANNER_SHARE = 0.35f

/** Room for the filter beside the toggles on a wide window. */
private val FilterMaxWidth = 520.dp

/**
 * The log of a service or the kernel log of one machine (backlog P2-2; spec, "Logs"). Stateless: [state] in, [onIntent]
 * out. [onCopy] takes lines of the node: a line holds a token more often than it should, so the app copies them as
 * sensitive, flagged for the keyboard and cleared on lock.
 *
 * Laid out as pock8s's log viewer, so the two read alike: a title over the target, the filter with the toggles, the
 * activity on the hairline, then the log, oldest line first, in the terminal face. Compact windows wrap long lines and
 * stack the filter over the toggles; wider ones keep a line to a row, scrolled sideways, with the filter beside the
 * toggles. A large font stacks them at every width.
 */
@Composable
fun LogsScreen(
    state: LogsState,
    onIntent: (LogsIntent) -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val layout = LocalLayoutClass.current
    val wrap = state.wrap ?: (layout == LayoutClass.COMPACT)
    // The field keeps its own text so typing never waits for the ViewModel; both are saved, so they agree after recreation.
    var filter by rememberSaveable { mutableStateOf(state.filter) }
    val setFilter: (String) -> Unit = { text ->
        filter = text
        onIntent(LogsIntent.FilterChanged(text))
    }
    val copy: () -> Unit = {
        val taken = LogCopy.of(state.rows)
        if (taken.lines > 0) {
            onCopy(taken.text)
            onIntent(LogsIntent.Copied(taken.lines, taken.of))
        }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        // A long failure at a large font must not push the log off a phone: the banner scrolls within a third of it.
        val bannerMax = maxHeight * BANNER_SHARE
        Column(Modifier.fillMaxSize()) {
            Header(state)
            Toolbar(state, onIntent, filter, setFilter, wrap, layout, copy)
            CopiedNotice(state.copied, onIntent)
            ActivityBar(state.opening, stringResource(Res.string.logs_opening, sourceName(state.route.source), state.route.hostname))
            HorizontalDivider(color = PoctosTheme.colors.line)
            if (state.stoppedWithLines) StoppedBanner(state, onIntent, bannerMax)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (state.content) {
                    LogsContent.LINES -> LogList(state, onIntent, wrap, listState)
                    LogsContent.FILTERED_EMPTY -> Block {
                        Muted(stringResource(Res.string.logs_filtered_empty))
                        RowAction(onClick = { setFilter("") }) { Text(stringResource(Res.string.logs_filter_clear)) }
                    }
                    LogsContent.WAITING -> Block { Muted(stringResource(Res.string.logs_waiting)) }
                    LogsContent.ENDED_EMPTY -> Block {
                        Muted(stringResource(Res.string.logs_ended_empty))
                        RowAction(onClick = { onIntent(LogsIntent.Retry) }) { Text(stringResource(Res.string.logs_follow_again)) }
                    }
                    LogsContent.FAILED -> Block {
                        val failure = requireNotNull(state.failure)
                        FailureSentence(failure, Modifier.testTag(LogsTags.FAILURE))
                        FailureAction(failure, onRetry = { onIntent(LogsIntent.Retry) }, onResolve = { onIntent(LogsIntent.Resolve) })
                    }
                }
            }
        }
        state.selected?.let { LineSheet(it, onIntent, onCopy) }
    }
}

@Composable
internal fun sourceName(source: LogSource): String = when (source) {
    is LogSource.Service -> source.id
    LogSource.Kernel -> stringResource(Res.string.logs_kernel_title)
}

/** The source as the title, the machine under it, and how many lines there are; the actions sit in the toolbar. */
@Composable
private fun Header(state: LogsState) {
    val route = state.route
    TitleWithActions(
        title = {
            // A service's id comes from the machine.
            UntrustedText(
                sourceName(route.source),
                style = MaterialTheme.typography.headlineSmall,
                maxLines = detailLines(),
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag(LogsTags.TITLE).semantics { heading() },
            )
        },
        actions = {},
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    val subtitle = when (route.source) {
        is LogSource.Service -> stringResource(Res.string.logs_subtitle_service, route.hostname, route.node)
        LogSource.Kernel -> stringResource(Res.string.logs_subtitle_kernel, route.hostname, route.node)
    }
    UntrustedText(
        subtitle,
        style = PoctosTheme.type.monoSmall,
        color = PoctosTheme.colors.textMuted,
        maxLines = detailLines(),
        modifier = Modifier.padding(horizontal = Dimensions.ScreenInset),
    )
    if (state.bufferedLines > 0) {
        Text(
            if (state.filter.isBlank()) {
                pluralStringResource(Res.plurals.logs_lines, state.bufferedLines, state.bufferedLines)
            } else {
                stringResource(Res.string.logs_lines_filtered, state.lineRows, state.bufferedLines)
            },
            style = MaterialTheme.typography.bodySmall,
            color = PoctosTheme.colors.textMuted,
            modifier = Modifier.padding(horizontal = Dimensions.ScreenInset),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Toolbar(
    state: LogsState,
    onIntent: (LogsIntent) -> Unit,
    filter: String,
    setFilter: (String) -> Unit,
    wrap: Boolean,
    layout: LayoutClass,
    copy: () -> Unit,
) {
    val toggles: @Composable () -> Unit = {
        ToggleChip(
            selected = state.following,
            label = stringResource(Res.string.logs_follow),
            onToggle = { on -> onIntent(if (on) LogsIntent.Follow else LogsIntent.Pause) },
            description = stringResource(Res.string.logs_follow_description),
            modifier = Modifier.testTag(LogsTags.FOLLOW),
        )
        ToggleChip(
            selected = wrap,
            label = stringResource(Res.string.logs_wrap),
            onToggle = { onIntent(LogsIntent.ToggleWrap(wrap)) },
            description = stringResource(Res.string.logs_wrap_description),
            modifier = Modifier.testTag(LogsTags.WRAP),
        )
        TextAction(
            stringResource(Res.string.logs_copy),
            onClick = copy,
            enabled = state.lineRows > 0,
            modifier = Modifier.testTag(LogsTags.COPY),
            leading = { Icon(PoctosIcons.Paste, contentDescription = null, modifier = Modifier.size(18.dp.scaledLikeText())) },
        )
    }
    val stacked = layout == LayoutClass.COMPACT || LocalDensity.current.fontScale >= LARGE_FONT_SCALE
    val padding = Modifier.fillMaxWidth().padding(horizontal = Dimensions.ScreenInset, vertical = 6.dp)
    if (stacked) {
        Column(padding, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterField(filter, setFilter, Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) { toggles() }
        }
    } else {
        Row(padding, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterField(filter, setFilter, Modifier.weight(1f).widthIn(max = FilterMaxWidth))
            toggles()
        }
    }
}

@Composable
private fun FilterField(filter: String, setFilter: (String) -> Unit, modifier: Modifier) {
    val colors = PoctosTheme.colors
    OutlinedTextField(
        value = filter,
        onValueChange = setFilter,
        modifier = modifier.testTag(LogsTags.FILTER),
        singleLine = true,
        textStyle = PoctosTheme.type.monoSmall,
        placeholder = { Text(stringResource(Res.string.logs_filter_placeholder)) },
        leadingIcon = { Icon(PoctosIcons.Search, contentDescription = null, modifier = Modifier.size(20.dp)) },
        trailingIcon = if (filter.isNotEmpty()) {
            { IconAction(PoctosIcons.Close, stringResource(Res.string.logs_filter_clear), { setFilter("") }, tint = colors.textMuted) }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colors.accent,
            unfocusedBorderColor = colors.outline,
            cursorColor = colors.accent,
        ),
    )
}

/**
 * What the last copy took, said once in a polite live region: the count, that the oldest lines stayed behind when not
 * all fit, and that the lock takes the copy off the clipboard. Gone after [COPIED_SHOWN_MILLIS].
 */
@Composable
private fun CopiedNotice(copied: Copied?, onIntent: (LogsIntent) -> Unit) {
    val said by rememberUpdatedState(onIntent)
    LaunchedEffect(copied) {
        if (copied == null) return@LaunchedEffect
        delay(COPIED_SHOWN_MILLIS)
        said(LogsIntent.CopiedSaid)
    }
    if (copied == null) return
    Text(
        if (copied.lines < copied.of) {
            stringResource(Res.string.logs_copied_newest, copied.lines, copied.of)
        } else {
            pluralStringResource(Res.plurals.logs_copied, copied.lines, copied.lines)
        },
        style = MaterialTheme.typography.bodySmall,
        color = PoctosTheme.colors.textMuted,
        modifier = Modifier
            .padding(start = Dimensions.ScreenInset, end = Dimensions.ScreenInset, bottom = 6.dp)
            .testTag(LogsTags.COPIED)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/**
 * The stream stopped while its lines stay readable below: why, and the way to follow again. A polite live region, so a
 * screen reader hears that the log stopped without having to look for it.
 */
@Composable
private fun StoppedBanner(state: LogsState, onIntent: (LogsIntent) -> Unit, maxHeight: Dp) {
    val failure = state.failure
    Surface(color = PoctosTheme.colors.raised, modifier = Modifier.fillMaxWidth().testTag(LogsTags.STOPPED)) {
        Column(
            Modifier
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimensions.ScreenInset, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                if (failure != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Muted(stringResource(Res.string.logs_stopped))
                        FailureSentence(failure)
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                        StatusGlyph(HealthState.SUSPENDED, Modifier.padding(top = 2.dp))
                        Text(stringResource(Res.string.logs_ended), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (failure is TalosFailure.LocalNetworkDenied) {
                FailureAction(failure, onRetry = { onIntent(LogsIntent.Retry) }, onResolve = { onIntent(LogsIntent.Resolve) })
            } else {
                RowAction(onClick = { onIntent(LogsIntent.Retry) }) { Text(stringResource(Res.string.logs_follow_again)) }
            }
        }
    }
    HorizontalDivider(color = PoctosTheme.colors.line)
}

/** The failure sentence with its glyph; a connectivity failure is unknown, not failed, as on the machine screen. */
@Composable
private fun FailureSentence(failure: TalosFailure, modifier: Modifier = Modifier) {
    val state = if (failure.isConnectivity) HealthState.UNKNOWN else HealthState.FAILED
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        StatusGlyph(state, Modifier.padding(top = 2.dp))
        UntrustedText(
            failureText(failure),
            style = MaterialTheme.typography.bodyMedium,
            color = PoctosTheme.colors.text,
            maxLines = Int.MAX_VALUE,
            allowLineBreaks = true,
            maxLength = EXPANDABLE_MAX_LENGTH,
        )
    }
}

/** A state in place of the log; scrolls, so a long failure at a large font is shown whole. */
@Composable
private fun Block(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Dimensions.ScreenInset).testTag(LogsTags.EMPTY),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

@Composable
private fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = PoctosTheme.colors.textMuted)
}
