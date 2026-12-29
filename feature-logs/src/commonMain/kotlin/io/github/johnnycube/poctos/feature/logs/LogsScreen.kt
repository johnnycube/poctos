package io.github.johnnycube.poctos.feature.logs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.feature.logs.resources.Res
import io.github.johnnycube.poctos.feature.logs.resources.logs_broke
import io.github.johnnycube.poctos.feature.logs.resources.logs_copied
import io.github.johnnycube.poctos.feature.logs.resources.logs_copied_newest
import io.github.johnnycube.poctos.feature.logs.resources.logs_copy
import io.github.johnnycube.poctos.feature.logs.resources.logs_copy_description
import io.github.johnnycube.poctos.feature.logs.resources.logs_copy_refused
import io.github.johnnycube.poctos.feature.logs.resources.logs_ended
import io.github.johnnycube.poctos.feature.logs.resources.logs_ended_empty
import io.github.johnnycube.poctos.feature.logs.resources.logs_ended_empty_title
import io.github.johnnycube.poctos.feature.logs.resources.logs_filter_clear
import io.github.johnnycube.poctos.feature.logs.resources.logs_filter_placeholder
import io.github.johnnycube.poctos.feature.logs.resources.logs_filtered_empty
import io.github.johnnycube.poctos.feature.logs.resources.logs_filtered_empty_title
import io.github.johnnycube.poctos.feature.logs.resources.logs_follow
import io.github.johnnycube.poctos.feature.logs.resources.logs_follow_again
import io.github.johnnycube.poctos.feature.logs.resources.logs_follow_description
import io.github.johnnycube.poctos.feature.logs.resources.logs_kernel_title
import io.github.johnnycube.poctos.feature.logs.resources.logs_lines
import io.github.johnnycube.poctos.feature.logs.resources.logs_lines_filtered
import io.github.johnnycube.poctos.feature.logs.resources.logs_not_open
import io.github.johnnycube.poctos.feature.logs.resources.logs_not_open_denied
import io.github.johnnycube.poctos.feature.logs.resources.logs_not_open_no_answer
import io.github.johnnycube.poctos.feature.logs.resources.logs_not_open_rejected
import io.github.johnnycube.poctos.feature.logs.resources.logs_opening
import io.github.johnnycube.poctos.feature.logs.resources.logs_stopped
import io.github.johnnycube.poctos.feature.logs.resources.logs_subtitle_kernel
import io.github.johnnycube.poctos.feature.logs.resources.logs_subtitle_machine
import io.github.johnnycube.poctos.feature.logs.resources.logs_subtitle_service
import io.github.johnnycube.poctos.feature.logs.resources.logs_waiting
import io.github.johnnycube.poctos.feature.logs.resources.logs_waiting_title
import io.github.johnnycube.poctos.feature.logs.resources.logs_wrap
import io.github.johnnycube.poctos.feature.logs.resources.logs_wrap_description
import io.github.johnnycube.poctos.ui.activity.ActivityBar
import io.github.johnnycube.poctos.ui.chips.IconAction
import io.github.johnnycube.poctos.ui.chips.RowAction
import io.github.johnnycube.poctos.ui.chips.TextAction
import io.github.johnnycube.poctos.ui.chips.ToggleChip
import io.github.johnnycube.poctos.ui.clipboard.WhenSensitiveCopyGone
import io.github.johnnycube.poctos.ui.empty.EmptyPane
import io.github.johnnycube.poctos.ui.failure.FailureAction
import io.github.johnnycube.poctos.ui.failure.failureAdvice
import io.github.johnnycube.poctos.ui.failure.failureText
import io.github.johnnycube.poctos.ui.failure.machineName
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.input.PrivateKeyboard
import io.github.johnnycube.poctos.ui.input.cursorAtEnd
import io.github.johnnycube.poctos.ui.input.cursorSaver
import io.github.johnnycube.poctos.ui.input.fieldName
import io.github.johnnycube.poctos.ui.keys.AppKey
import io.github.johnnycube.poctos.ui.keys.focusPlace
import io.github.johnnycube.poctos.ui.keys.offersKeys
import io.github.johnnycube.poctos.ui.keys.requestFocusIfThere
import io.github.johnnycube.poctos.ui.keys.screenTitle
import io.github.johnnycube.poctos.ui.layout.ScrollAwayHeader
import io.github.johnnycube.poctos.ui.layout.TitleWithActions
import io.github.johnnycube.poctos.ui.layout.aboveKeyboard
import io.github.johnnycube.poctos.ui.layout.typingInLittleHeight
import io.github.johnnycube.poctos.ui.spoken.Announcer
import io.github.johnnycube.poctos.ui.spoken.AnnouncerHost
import io.github.johnnycube.poctos.ui.spoken.rememberAnnouncer
import io.github.johnnycube.poctos.ui.spoken.spokenLine
import io.github.johnnycube.poctos.ui.status.StatusGlyph
import io.github.johnnycube.poctos.ui.text.EXPANDABLE_MAX_LENGTH
import io.github.johnnycube.poctos.ui.text.LARGE_FONT_SCALE
import io.github.johnnycube.poctos.ui.text.UntrustedString
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.text.detailLines
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import io.github.johnnycube.poctos.ui.time.recommendedTimeout
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.seconds

object LogsTags {
    const val TITLE = "logs-title"
    const val FILTER = "logs-filter"
    const val FOLLOW = "logs-follow"
    const val WRAP = "logs-wrap"
    const val COPY = "logs-copy"
    const val COPIED = "logs-copied"
    const val STOPPED = "logs-stopped"
    const val FAILURE = "logs-failure"

    /** The empty state of a log: no line yet, none that matches, or ended without one. */
    const val EMPTY = "logs-empty"
}

/**
 * How long the copy notice stays: its 28 to 40 words say when the copy is cleared, which takes longer to read than a
 * count. The polite live region says it once. Longer where Android's accessibility settings ask for it.
 */
private val COPIED_SHOWN = 10.seconds

/** How long the activity runs for a log without a line. */
internal const val QUIET_AFTER_MILLIS = 5_000L

/** The share of the screen's height a stopped stream's banner may take before it scrolls. */
private const val BANNER_SHARE = 0.35f

/** What the filter keeps beside the toggles, about ten letters; with less, the toggles go to the next row. */
private val FilterLeast = 140.dp

/**
 * The width from which a line keeps to one row by default and the filter stands beside the toggles: the log's own width,
 * not the window's, since beside its machine a log has about 400 dp of a medium window. It grows with the font size.
 */
internal val WideLogMinWidth = 600.dp

/**
 * The log of a service or the kernel log of one machine (spec, "Logs"). Stateless: [state] in, [onIntent]
 * out. [onCopy] takes lines of the node: a line holds a token more often than it should, so the app copies them as
 * sensitive, flagged for the keyboard and cleared on lock. It answers false when the platform refused the text.
 * [typedFilter] is what the filter's field starts with: the ViewModel's filter at this moment, as after a lock [state] is
 * still empty when the screen comes back. [place] is the ViewModel's too, so a paused log comes back where it was.
 *
 * Laid out as pock8s's log viewer, so the two read alike: a title over the target, the filter with the toggles, the
 * activity on the hairline, then the log, oldest line first, in the terminal face. Narrower than [WideLogMinWidth]
 * (times the font scale), as on a phone or beside the machine on a medium window, long lines wrap and the filter stands
 * over the toggles; wider, a line keeps to a row, scrolled sideways, with the filter beside the toggles. A large font
 * wraps by default at every width, and moves Copy into the title as an icon, so the log keeps its room on a phone.
 *
 * While the on-screen keyboard is open on a phone held sideways, about 110 dp are left above it. The title, the machine and
 * the count give their place to the filter, the toggles beside it and what fits of the log, and come back when it closes.
 */
@Composable
fun LogsScreen(
    state: LogsState,
    onIntent: (LogsIntent) -> Unit,
    onCopy: (String) -> Boolean,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    typedFilter: String = state.filter,
    place: LogPlace = remember { LogPlace() },
) {
    // The field keeps its own text so typing never waits for the ViewModel. It starts with the ViewModel's, which is the
    // one that is saved: of the field only the cursor is.
    var field by rememberSaveable(stateSaver = cursorSaver(typedFilter)) {
        mutableStateOf(cursorAtEnd(typedFilter))
    }
    val filter = field.text
    val setFilter: (TextFieldValue) -> Unit = { next ->
        val changed = next.text != field.text
        field = next
        if (changed) onIntent(LogsIntent.FilterChanged(next.text))
    }
    val filterFocus = remember { FocusRequester() }
    val modes = LocalInputModeManager.current
    // What clears the filter goes with it, so a keyboard goes on in the field.
    val clearFilter: () -> Unit = {
        setFilter(TextFieldValue())
        if (modes.inputMode == InputMode.Keyboard) filterFocus.requestFocusIfThere()
    }
    val copy: () -> Unit = {
        val taken = LogCopy.of(state.rows)
        if (taken.lines > 0) {
            val copied = onCopy(taken.text)
            onIntent(LogsIntent.Copied(taken.lines, taken.of, refused = !copied))
        }
    }
    val announcer = rememberAnnouncer()
    FilterResult(state, filter, announcer)
    val asksAgain = saysWhyItDidNotOpen(state, announcer)
    val fontScale = LocalDensity.current.fontScale
    val largeFont = fontScale >= LARGE_FONT_SCALE
    BoxWithConstraints(modifier.fillMaxSize().offersKeys(mapOf(AppKey.FILTER to { filterFocus.requestFocusIfThere() }))) {
        val wide = maxWidth >= WideLogMinWidth * fontScale
        val wrap = state.wrap ?: (!wide || largeFont)
        // A long failure at a large font must not push the log off a phone: the banner's text scrolls within a third of it.
        val bannerMax = maxHeight * BANNER_SHARE
        val quiet = quietFor(state)
        val typing = typingInLittleHeight()
        ScrollAwayHeader(
            longContent = true,
            header = {
                if (!typing) Header(state, copyInTitle = largeFont, copy = copy)
                Toolbar(
                    state, onIntent, field, setFilter, clearFilter, filterFocus, wrap,
                    stacked = !wide && !typing, withCopy = !largeFont || typing, tight = typing, copy = copy,
                )
                CopiedNotice(state.copied, onIntent)
                // Said, not drawn: the service id goes through the same escaping as the text on screen.
                val opening =
                    stringResource(
                        Res.string.logs_opening,
                        spoken(sourceName(state.route.source)),
                        spoken(machineName(state.route.hostname)),
                    )
                ActivityBar(state.opening && !quiet, opening)
                HorizontalDivider(color = PoctosTheme.colors.line)
                if (state.stoppedWithLines) StoppedBanner(state, onIntent, bannerMax)
            },
        ) {
            // Not the header, which holds the field that is typed in. With large text on a phone held sideways that stands in one
            // scroll with the log, and pushes the end of the log below the window.
            Box(Modifier.fillMaxSize().aboveKeyboard(reachesBelowWindow = true)) {
                AnnouncerHost(announcer)
                when (state.content) {
                    LogsContent.LINES -> LogList(state, onIntent, wrap, listState, place)
                    // Each empty log says why it is empty and what helps; the filtered one is never "no lines".
                    LogsContent.FILTERED_EMPTY -> EmptyPane(
                        PoctosIcons.Search,
                        stringResource(Res.string.logs_filtered_empty_title),
                        stringResource(Res.string.logs_filtered_empty),
                        Modifier.testTag(LogsTags.EMPTY),
                    ) { RowAction(onClick = clearFilter) { Text(stringResource(Res.string.logs_filter_clear)) } }
                    // While the log opens it is not known to be empty: only the activity runs, and "No lines yet" waits until
                    // the log has stayed quiet, as pock8s keeps its loading apart from its empty log.
                    LogsContent.WAITING -> if (!state.opening || quiet) {
                        EmptyPane(
                            PoctosIcons.File,
                            stringResource(Res.string.logs_waiting_title),
                            stringResource(Res.string.logs_waiting),
                            Modifier.testTag(LogsTags.EMPTY),
                        )
                    }
                    LogsContent.ENDED_EMPTY -> EmptyPane(
                        PoctosIcons.File,
                        stringResource(Res.string.logs_ended_empty_title),
                        stringResource(Res.string.logs_ended_empty),
                        Modifier.testTag(LogsTags.EMPTY),
                    ) { RowAction(onClick = { onIntent(LogsIntent.Retry) }) { Text(stringResource(Res.string.logs_follow_again)) } }
                    LogsContent.FAILED -> Block {
                        val failure = requireNotNull(state.failure)
                        FailureSentence(failure, Modifier.testTag(LogsTags.FAILURE), failureAdvice(failure))
                        val ask = { intent: LogsIntent ->
                            asksAgain()
                            onIntent(intent)
                        }
                        FailureAction(failure, onRetry = { ask(LogsIntent.Retry) }, onResolve = { ask(LogsIntent.Resolve) })
                    }
                }
            }
        }
        state.selected?.let { LineSheet(it, onIntent, onCopy) }
    }
}

/**
 * Says that the log did not open, and in the app's words why: it was opened to be read, and the failure is in its place. Once:
 * the log is asked for again when its screen comes back, and the same failure is no news then. It is again after what this
 * returns was called, as the user asked, and once the log had opened.
 */
@Composable
private fun saysWhyItDidNotOpen(state: LogsState, announcer: Announcer): () -> Unit {
    // The kind of the failure alone is saved, and no word of the node.
    var told by rememberSaveable { mutableStateOf<String?>(null) }
    val failure = state.failure.takeIf { state.content == LogsContent.FAILED }
    val kind = failure?.let { it::class.simpleName }
    val sentence = failure?.let { stringResource(notOpened(it)) }
    val opened = state.bufferedLines > 0 || state.content == LogsContent.ENDED_EMPTY
    LaunchedEffect(kind, opened) {
        if (opened) told = null
        if (sentence == null || kind == told) return@LaunchedEffect
        told = kind
        announcer.say(sentence)
    }
    return { told = null }
}

private fun notOpened(failure: TalosFailure): StringResource = when {
    failure.isConnectivity -> Res.string.logs_not_open_no_answer
    failure is TalosFailure.PermissionDenied -> Res.string.logs_not_open_denied
    failure == TalosFailure.Unauthenticated -> Res.string.logs_not_open_rejected
    else -> Res.string.logs_not_open
}

/**
 * Says what the filter left, once the typing rested for [FILTER_RESTED_MILLIS]: a screen reader stays in the field and
 * hears nothing of the count above it. Only what the user typed is answered: lines that arrive, a cleared field and the
 * filter a rotation brought back say nothing.
 */
@Composable
private fun FilterResult(state: LogsState, filter: String, announcer: Announcer) {
    val current by rememberUpdatedState(state)
    val result by rememberUpdatedState(
        if (state.content == LogsContent.FILTERED_EMPTY) {
            stringResource(Res.string.logs_filtered_empty_title)
        } else {
            stringResource(Res.string.logs_lines_filtered, state.lineRows, state.bufferedLines)
        },
    )
    var answered by remember { mutableStateOf(filter) }
    LaunchedEffect(filter) {
        if (filter == answered) return@LaunchedEffect
        delay(FILTER_RESTED_MILLIS)
        answered = filter
        // The lines are sorted out in the background: the answer is for this text, not the one before.
        snapshotFlow { current.filter }.first { it == filter }
        withFrameNanos {}
        if (filter.isNotBlank() && current.bufferedLines > 0) announcer.say(result)
    }
}

/** Longer than the pause between two letters, with a screen reader's keyboard too. */
private const val FILTER_RESTED_MILLIS = 1_000L

/**
 * Whether the log has been waiting for its first line for [QUIET_AFTER_MILLIS]. Talos says nothing when a stream opens,
 * so a log the node does not write to looks like one still opening: after that long the activity stops, and "No lines
 * yet" says what is known. A line, a failure or another attempt starts it over.
 */
@Composable
private fun quietFor(state: LogsState): Boolean {
    var quiet by remember { mutableStateOf(false) }
    LaunchedEffect(state.opening) {
        quiet = false
        if (state.opening) {
            delay(QUIET_AFTER_MILLIS)
            quiet = true
        }
    }
    return quiet
}

@Composable
internal fun sourceName(source: LogSource): String = when (source) {
    is LogSource.Service -> source.id
    LogSource.Kernel -> stringResource(Res.string.logs_kernel_title)
}

/** Text of a machine as a screen reader should say it: with the escapes `UntrustedText` draws, never raw. */
internal fun spoken(raw: String): String = UntrustedString.of(raw).visibleText

/**
 * The source as the title, the machine under it, and how many lines there are. The actions sit in the toolbar, but for
 * Copy at a large font, which moves here as an icon.
 */
@Composable
private fun Header(state: LogsState, copyInTitle: Boolean, copy: () -> Unit) {
    val route = state.route
    TitleWithActions(
        title = {
            // A service's id comes from the machine.
            UntrustedText(
                sourceName(route.source),
                style = MaterialTheme.typography.headlineSmall,
                maxLines = detailLines(),
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag(LogsTags.TITLE).screenTitle(),
            )
        },
        actions = {
            if (copyInTitle) {
                IconAction(
                    PoctosIcons.Paste,
                    stringResource(Res.string.logs_copy_description),
                    { if (state.lineRows > 0) copy() },
                    Modifier.focusPlace(LogsTags.COPY),
                )
            }
        },
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    // At a large font the kind of log goes, so the machine takes a line less and the log keeps its room.
    val subtitle = when {
        copyInTitle -> stringResource(Res.string.logs_subtitle_machine, machineName(route.hostname), route.node)
        route.source is LogSource.Service -> stringResource(Res.string.logs_subtitle_service, machineName(route.hostname), route.node)
        else -> stringResource(Res.string.logs_subtitle_kernel, machineName(route.hostname), route.node)
    }
    UntrustedText(
        subtitle,
        style = PoctosTheme.type.monoSmall,
        color = PoctosTheme.colors.textMuted,
        maxLines = detailLines(),
        spoken = spokenLine(subtitle),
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

/**
 * The filter over the toggles where it is [stacked], beside them elsewhere. One tree in both, so the filter keeps its focus,
 * and with it the keyboard, when that opens and changes the one into the other. [tight]: no height and no width to give away, so the
 * margins shrink and the field goes without its glyph.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Toolbar(
    state: LogsState,
    onIntent: (LogsIntent) -> Unit,
    filter: TextFieldValue,
    setFilter: (TextFieldValue) -> Unit,
    clearFilter: () -> Unit,
    filterFocus: FocusRequester,
    wrap: Boolean,
    stacked: Boolean,
    withCopy: Boolean,
    tight: Boolean,
    copy: () -> Unit,
) {
    val toggles: @Composable () -> Unit = {
        ToggleChip(
            selected = state.following,
            label = stringResource(Res.string.logs_follow),
            onToggle = { on -> onIntent(if (on) LogsIntent.Follow else LogsIntent.Pause) },
            description = stringResource(Res.string.logs_follow_description),
            modifier = Modifier.focusPlace(LogsTags.FOLLOW),
        )
        ToggleChip(
            selected = wrap,
            label = stringResource(Res.string.logs_wrap),
            onToggle = { onIntent(LogsIntent.ToggleWrap(wrap)) },
            description = stringResource(Res.string.logs_wrap_description),
            modifier = Modifier.focusPlace(LogsTags.WRAP),
        )
        if (withCopy) {
            TextAction(
                stringResource(Res.string.logs_copy),
                onClick = copy,
                enabled = state.lineRows > 0,
                modifier = Modifier.focusPlace(LogsTags.COPY),
                spoken = stringResource(Res.string.logs_copy_description),
                leading = { Icon(PoctosIcons.Paste, contentDescription = null, modifier = Modifier.size(18.dp.scaledLikeText())) },
            )
        }
    }
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = Dimensions.ScreenInset, vertical = if (tight) 2.dp else 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(if (tight) 0.dp else 4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        FilterField(
            filter,
            setFilter,
            clearFilter,
            filterFocus,
            // A fixed width, which the weight stretches: a FlowRow would else ask the field how wide it would like to be.
            if (stacked) Modifier.fillMaxWidth() else Modifier.weight(1f).width(FilterLeast),
            glyph = !tight,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) { toggles() }
    }
}

@Composable
private fun FilterField(
    filter: TextFieldValue,
    setFilter: (TextFieldValue) -> Unit,
    clear: () -> Unit,
    focus: FocusRequester,
    modifier: Modifier,
    glyph: Boolean,
) {
    // A filter is technical text that may name a host or a secret: the keyboard is asked not to learn it or correct it,
    // as the typed hostname of a write is. The box keeps the row's weight for the field.
    Box(modifier) {
        PrivateKeyboard { FilterTextField(filter, setFilter, clear, focus, glyph) }
    }
}

/**
 * The button that clears the filter stands over the field's end, not in its slot for one: there it would be a part of the
 * field, and what is typed while the button has the focus, such as `/`, would go into the filter.
 */
@Composable
private fun FilterTextField(
    filter: TextFieldValue,
    setFilter: (TextFieldValue) -> Unit,
    clear: () -> Unit,
    focus: FocusRequester,
    glyph: Boolean,
) {
    val colors = PoctosTheme.colors
    val name = stringResource(Res.string.logs_filter_placeholder)
    Box {
        OutlinedTextField(
            value = filter,
            onValueChange = setFilter,
            modifier = Modifier.fillMaxWidth().focusRequester(focus).focusPlace(LogsTags.FILTER, field = true),
            singleLine = true,
            textStyle = PoctosTheme.type.monoSmall,
            // One row, as what is typed: a hint of two would make the empty field higher than the keyboard leaves room for.
            placeholder = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            suffix = fieldName(name, filter.text),
            leadingIcon = if (glyph) {
                { Icon(PoctosIcons.Search, contentDescription = null, modifier = Modifier.size(20.dp.scaledLikeText())) }
            } else {
                null
            },
            trailingIcon = if (filter.text.isNotEmpty()) {
                { Spacer(Modifier.size(Dimensions.MinTouchTarget)) }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accent,
                unfocusedBorderColor = colors.outline,
                cursorColor = colors.accent,
            ),
        )
        if (filter.text.isNotEmpty()) {
            IconAction(
                PoctosIcons.Close,
                stringResource(Res.string.logs_filter_clear),
                clear,
                Modifier.align(Alignment.CenterEnd),
                tint = colors.textMuted,
            )
        }
    }
}

/**
 * What the last copy took, said once in a polite live region: the count, that the oldest lines stayed behind when not
 * all fit, and that the lock takes the copy off the clipboard. Gone after [COPIED_SHOWN], or as soon as the copy
 * left the clipboard (cleared, replaced, or the app locked): it would no longer say what the clipboard holds (and
 * once came back with the log after the unlock). A copy the platform refused says so in the
 * same place and for the same time, and goes at a lock too, which the ViewModel sees. It says nothing of what the
 * clipboard holds: an earlier copy may be cleared while it shows.
 */
@Composable
private fun CopiedNotice(copied: Copied?, onIntent: (LogsIntent) -> Unit) {
    val said by rememberUpdatedState(onIntent)
    val shown = recommendedTimeout(COPIED_SHOWN)
    LaunchedEffect(copied, shown) {
        if (copied == null) return@LaunchedEffect
        delay(shown)
        said(LogsIntent.CopiedSaid)
    }
    if (copied == null) return
    if (!copied.refused) WhenSensitiveCopyGone { said(LogsIntent.CopiedSaid) }
    Text(
        when {
            copied.refused -> pluralStringResource(Res.plurals.logs_copy_refused, copied.lines, copied.lines)
            copied.lines < copied.of -> stringResource(Res.string.logs_copied_newest, copied.lines, copied.of)
            else -> pluralStringResource(Res.plurals.logs_copied, copied.lines, copied.lines)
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
            Modifier.padding(horizontal = Dimensions.ScreenInset, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Only the text scrolls: Follow again stays in reach at any font size.
            Box(Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState()).semantics { liveRegion = LiveRegionMode.Polite }) {
                if (failure is TalosFailure.Unreachable) {
                    // The stream had lines, so the node was reached through the cluster's CA: it broke, nothing more.
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                        StatusGlyph(HealthState.UNKNOWN, Modifier.padding(top = 2.dp))
                        Text(stringResource(Res.string.logs_broke), style = MaterialTheme.typography.bodyMedium)
                    }
                } else if (failure != null) {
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
private fun FailureSentence(failure: TalosFailure, modifier: Modifier = Modifier, text: String = failureText(failure)) {
    val state = if (failure.gaveNoAnswer) HealthState.UNKNOWN else HealthState.FAILED
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        StatusGlyph(state, Modifier.padding(top = 2.dp))
        UntrustedText(
            text,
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
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Dimensions.ScreenInset),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

@Composable
private fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = PoctosTheme.colors.textMuted)
}
