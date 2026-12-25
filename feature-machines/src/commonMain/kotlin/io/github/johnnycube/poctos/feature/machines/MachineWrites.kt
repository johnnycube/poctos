package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.LastWrite
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.NodeName
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.domain.usecase.write.EtcdRisk
import io.github.johnnycube.poctos.domain.usecase.write.FollowState
import io.github.johnnycube.poctos.domain.usecase.write.FollowStep
import io.github.johnnycube.poctos.domain.usecase.write.WindowRequest
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.domain.write.TypedText
import io.github.johnnycube.poctos.domain.write.WriteHold
import io.github.johnnycube.poctos.feature.machines.resources.Res
import io.github.johnnycube.poctos.feature.machines.resources.write_busy
import io.github.johnnycube.poctos.feature.machines.resources.write_busy_hidden
import io.github.johnnycube.poctos.feature.machines.resources.write_demo
import io.github.johnnycube.poctos.feature.machines.resources.write_demo_sheet_shutdown
import io.github.johnnycube.poctos.feature.machines.resources.write_demo_shutdown
import io.github.johnnycube.poctos.feature.machines.resources.write_demo_step_off
import io.github.johnnycube.poctos.feature.machines.resources.write_ended_hidden
import io.github.johnnycube.poctos.feature.machines.resources.write_etcd_last
import io.github.johnnycube.poctos.feature.machines.resources.write_etcd_spare
import io.github.johnnycube.poctos.feature.machines.resources.write_hold
import io.github.johnnycube.poctos.feature.machines.resources.write_hold_now
import io.github.johnnycube.poctos.feature.machines.resources.write_hold_time
import io.github.johnnycube.poctos.feature.machines.resources.write_hold_time_spoken
import io.github.johnnycube.poctos.feature.machines.resources.write_keep_running
import io.github.johnnycube.poctos.feature.machines.resources.write_kind_reboot
import io.github.johnnycube.poctos.feature.machines.resources.write_kind_shutdown
import io.github.johnnycube.poctos.feature.machines.resources.write_last
import io.github.johnnycube.poctos.feature.machines.resources.write_last_aged
import io.github.johnnycube.poctos.feature.machines.resources.write_last_unknown
import io.github.johnnycube.poctos.feature.machines.resources.write_last_unknown_aged
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_earlier
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_etcd
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_lapsed
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_locked
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_log
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_other
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_other_machine
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_server_changed
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_session
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_unverified
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_window
import io.github.johnnycube.poctos.feature.machines.resources.write_outcome_accepted
import io.github.johnnycube.poctos.feature.machines.resources.write_outcome_not_sent
import io.github.johnnycube.poctos.feature.machines.resources.write_outcome_refused
import io.github.johnnycube.poctos.feature.machines.resources.write_plan_nameless
import io.github.johnnycube.poctos.feature.machines.resources.write_plan_other_machine
import io.github.johnnycube.poctos.feature.machines.resources.write_plan_unverified
import io.github.johnnycube.poctos.feature.machines.resources.write_plan_window
import io.github.johnnycube.poctos.feature.machines.resources.write_previous_unknown
import io.github.johnnycube.poctos.feature.machines.resources.write_previous_unknown_aged
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_close
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_late
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_late_of
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_machine
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_machine_of
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_no_restart
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_not_sent
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_poll_failed
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_refused
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_result_of
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_sending
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_started
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_step_of
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_title_reboot
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_title_shutdown
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_unknown
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_unknown_title
import io.github.johnnycube.poctos.feature.machines.resources.write_reboot
import io.github.johnnycube.poctos.feature.machines.resources.write_refused_only
import io.github.johnnycube.poctos.feature.machines.resources.write_refused_quorum
import io.github.johnnycube.poctos.feature.machines.resources.write_refused_unreadable
import io.github.johnnycube.poctos.feature.machines.resources.write_role_no_role
import io.github.johnnycube.poctos.feature.machines.resources.write_role_none
import io.github.johnnycube.poctos.feature.machines.resources.write_role_not_reboot
import io.github.johnnycube.poctos.feature.machines.resources.write_role_not_shutdown
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_control_plane
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_identity
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_preparing
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_reboot
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_shutdown
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_title_reboot
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_title_shutdown
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_unusual_hostname
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_worker
import io.github.johnnycube.poctos.feature.machines.resources.write_show_progress
import io.github.johnnycube.poctos.feature.machines.resources.write_shutdown
import io.github.johnnycube.poctos.feature.machines.resources.write_step_back
import io.github.johnnycube.poctos.feature.machines.resources.write_step_booting
import io.github.johnnycube.poctos.feature.machines.resources.write_step_leaving
import io.github.johnnycube.poctos.feature.machines.resources.write_step_maybe_off
import io.github.johnnycube.poctos.feature.machines.resources.write_step_no_answer_reboot
import io.github.johnnycube.poctos.feature.machines.resources.write_step_no_answer_shutdown
import io.github.johnnycube.poctos.feature.machines.resources.write_step_off
import io.github.johnnycube.poctos.feature.machines.resources.write_step_out_of_reach
import io.github.johnnycube.poctos.feature.machines.resources.write_step_settling
import io.github.johnnycube.poctos.feature.machines.resources.write_step_unconfirmed
import io.github.johnnycube.poctos.feature.machines.resources.write_step_waiting
import io.github.johnnycube.poctos.feature.machines.resources.write_unaskable
import io.github.johnnycube.poctos.feature.machines.resources.write_window_close_action
import io.github.johnnycube.poctos.feature.machines.resources.write_window_closed
import io.github.johnnycube.poctos.feature.machines.resources.write_window_failed
import io.github.johnnycube.poctos.feature.machines.resources.write_window_open
import io.github.johnnycube.poctos.feature.machines.resources.write_window_open_action
import io.github.johnnycube.poctos.feature.machines.resources.write_window_rejected
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.chips.RowAction
import io.github.johnnycube.poctos.ui.chips.SecondaryButton
import io.github.johnnycube.poctos.ui.chips.TextAction
import io.github.johnnycube.poctos.ui.context.windowClock
import io.github.johnnycube.poctos.ui.failure.failureText
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.keys.focusPlace
import io.github.johnnycube.poctos.ui.keys.heldWhileRead
import io.github.johnnycube.poctos.ui.keys.rememberFocusGiver
import io.github.johnnycube.poctos.ui.layout.ActionBesideOrBelow
import io.github.johnnycube.poctos.ui.layout.LocalLayoutClass
import io.github.johnnycube.poctos.ui.overlay.Overlay
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.spoken.Announcer
import io.github.johnnycube.poctos.ui.spoken.AnnouncerHost
import io.github.johnnycube.poctos.ui.spoken.rememberAnnouncer
import io.github.johnnycube.poctos.ui.spoken.spokenAgo
import io.github.johnnycube.poctos.ui.spoken.spokenAs
import io.github.johnnycube.poctos.ui.spoken.spokenLine
import io.github.johnnycube.poctos.ui.spoken.spokenMinutes
import io.github.johnnycube.poctos.ui.spoken.spokenTimeLeft
import io.github.johnnycube.poctos.ui.status.StatusGlyph
import io.github.johnnycube.poctos.ui.text.EXPANDABLE_MAX_LENGTH
import io.github.johnnycube.poctos.ui.text.ExpandableUntrustedText
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.text.WHOLE_MAX_LENGTH
import io.github.johnnycube.poctos.ui.text.roleNamesText
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import io.github.johnnycube.poctos.ui.time.ageAgo
import io.github.johnnycube.poctos.ui.time.ageOf
import io.github.johnnycube.poctos.ui.write.WriteConfirmation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

object WriteTags {
    const val OPEN_WINDOW = "write-open-window"
    const val CLOSE_WINDOW = "write-close-window"
    const val WINDOW_LEFT = "write-window-left"
    const val SHEET = "write-sheet"
    const val PROGRESS = "write-progress"
    const val SHOW_PROGRESS = "write-show-progress"

    fun action(kind: MachineActionKind): String = "write-${kind.name.lowercase()}"
}

/**
 * The machine's Actions (spec, "Before the write"): the write window, the two writes and the last write to this
 * machine. For a machine that nothing can be sent to ([NodeName]) one line says so. Without the role, one line says so and there is no window to open. Outside the window the writes are shown
 * disabled with the reason; while a write to this machine is under way, too, whichever screen, registration or run of the
 * app sent it, and when its view is closed, a button opens it.
 */
@Composable
fun MachineActions(state: MachineWritesState, onIntent: (WriteIntent) -> Unit, modifier: Modifier = Modifier) {
    val access = state.access ?: return
    val colors = PoctosTheme.colors
    val covered = state.sheet != null || state.progress?.hidden == false
    val announcer = rememberAnnouncer()
    WindowOpened(access.windowLeft, announcer)
    Column(
        modifier.fillMaxWidth().keepsFocusOffWrites(open = access.windowLeft != null, covered = covered),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!NodeName.isAskable(state.route.node)) {
            Text(stringResource(Res.string.write_unaskable), style = MaterialTheme.typography.bodyMedium, color = colors.textMuted)
            LastWriteLine(state.lastWrite)
            return@Column
        }
        if (!access.any) {
            Text(roleLine(access.roles, null), style = MaterialTheme.typography.bodyMedium, color = colors.textMuted)
            LastWriteLine(state.lastWrite)
            return@Column
        }
        val left = access.windowLeft
        if (left == null) {
            Text(stringResource(Res.string.write_window_closed), style = MaterialTheme.typography.bodyMedium)
            SecondaryButton(
                onClick = { onIntent(WriteIntent.OpenWindow) },
                // Busy, not disabled: it keeps the keyboard focus for when the prompt was cancelled, and takes no press.
                busy = state.requestingWindow,
                modifier = Modifier.focusPlace(WriteTags.OPEN_WINDOW, key = WINDOW_PLACE),
            ) {
                Icon(PoctosIcons.Power, contentDescription = null, modifier = Modifier.size(18.dp.scaledLikeText()))
                Text(stringResource(Res.string.write_window_open_action), Modifier.padding(start = 8.dp))
            }
        } else {
            // Drawn as it runs, and said in words, as it was when a screen reader came to it, or it would be read out every second.
            val said = stringResource(Res.string.write_window_open, heldWhileRead(WriteTags.WINDOW_LEFT, spokenTimeLeft(left)))
            ActionBesideOrBelow(
                text = {
                    Box {
                        AnnouncerHost(announcer)
                        Text(
                            stringResource(Res.string.write_window_open, windowClock(left)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.status(HealthState.WARNING),
                            modifier = Modifier.clearAndSetSemantics {
                                testTag = WriteTags.WINDOW_LEFT
                                text = AnnotatedString(said)
                            },
                        )
                    }
                },
                action = {
                    TextAction(
                        stringResource(Res.string.write_window_close_action),
                        onClick = { onIntent(WriteIntent.CloseWindow) },
                        modifier = Modifier.focusPlace(WriteTags.CLOSE_WINDOW, key = WINDOW_PLACE),
                    )
                },
            )
        }
        state.windowNotice?.let { WindowNotice(it) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MachineActionKind.entries.filter { it in access.allowed }.forEach { kind ->
                RowAction(
                    onClick = { onIntent(WriteIntent.Start(kind)) },
                    enabled = left != null && !state.busy,
                    modifier = Modifier.focusPlace(WriteTags.action(kind), key = WINDOW_PLACE, takesBack = false),
                ) { Text(actionWord(kind)) }
            }
        }
        MachineActionKind.entries.filter { it !in access.allowed }.forEach { kind ->
            Text(roleLine(access.roles, kind), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
        }
        if (state.progress?.hidden != false && (state.progress != null || state.hold != null)) {
            UnseenWrite(state.viewable, state.hold, onIntent)
        } else if (state.underWay) {
            Text(stringResource(Res.string.write_busy), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
        }
        LastWriteLine(state.lastWrite)
    }
}

/**
 * Says that the write window opened and for how long, once. It opens behind the prompt of the phone, and a screen reader drops
 * what is said while the app comes back to the front, so it waits for that.
 */
@Composable
private fun WindowOpened(left: Duration?, announcer: Announcer) {
    val sentence by rememberUpdatedState(left?.let { stringResource(Res.string.write_window_open, spokenTimeLeft(it)) })
    val window = LocalWindowInfo.current
    val open = left != null
    var before by remember { mutableStateOf(open) }
    LaunchedEffect(open) {
        if (open && !before) {
            snapshotFlow { window.isWindowFocused }.first { it }
            delay(APP_IN_FRONT)
            sentence?.let(announcer::say)
        }
        before = open
    }
}

/**
 * A write whose view is not open: why the actions are off, since when and until when at most, or that it ended, and the way
 * to the view. A write without an answer that another screen sent has no view here.
 */
@Composable
private fun UnseenWrite(progress: WriteProgress?, hold: WriteHold?, onIntent: (WriteIntent) -> Unit) {
    val style = MaterialTheme.typography.bodyMedium
    val spoken = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    val text = @Composable {
        when {
            hold?.accepted == true -> Column {
                // Spoken once, when it comes: the minutes are apart, or they would be read out each time they change.
                Text(stringResource(Res.string.write_hold, kindWord(hold.action)), spoken, style = style)
                HoldTime(hold)
            }
            hold != null -> Text(stringResource(Res.string.write_busy_hidden, kindWord(hold.action)), spoken, style = style)
            progress != null -> {
                val words = if (progress.result == null) Res.string.write_busy_hidden else Res.string.write_ended_hidden
                Text(stringResource(words, kindWord(progress.action)), spoken, style = style)
            }
        }
    }
    if (progress == null) {
        text()
        return
    }
    ActionBesideOrBelow(
        text = text,
        action = {
            TextAction(
                stringResource(Res.string.write_show_progress),
                onClick = { onIntent(WriteIntent.ShowProgress) },
                modifier = Modifier.focusPlace(WriteTags.SHOW_PROGRESS),
            )
        },
    )
}

/** When the write was sent and how long it holds the machine at most. Minutes, so no time of day or locale. */
@Composable
private fun HoldTime(hold: WriteHold) {
    val left = hold.left.inWholeMinutes
    val ago = hold.sentAgo.inWholeMinutes
    val (drawn, said) = if (ago == 0L) {
        stringResource(Res.string.write_hold_now, left).let { it to it }
    } else {
        stringResource(Res.string.write_hold_time, ago, left) to
            stringResource(Res.string.write_hold_time_spoken, spokenAgo(hold.sentAgo), spokenMinutes(left))
    }
    Text(drawn, Modifier.spokenAs(said), style = MaterialTheme.typography.bodySmall, color = PoctosTheme.colors.textMuted)
}

/** The window's button and the writes, for the focus: one place, and only the button is ever given it. */
private const val WINDOW_PLACE = "write-window"

/** Until a screen reader hears again what the app says, after another window was in front. */
private val APP_IN_FRONT = 1.seconds

/**
 * Where the focus goes in the Actions when its control cannot have it, for a keyboard and a screen reader: never to a write.
 * The modifier goes round them.
 *
 * The button that opens the write window goes when the window opens, and everything the window allowed is disabled when it
 * closes, also by itself after its time. The focus then goes to the window's other button, which stands in the same place.
 * A sheet or a progress view that closes ([covered] ends) gives it to the same button, or to the one that opens the
 * progress again, and not back to the write it was opened by: one more Enter must not begin the next one.
 */
@Composable
private fun Modifier.keepsFocusOffWrites(open: Boolean, covered: Boolean): Modifier {
    val focus = rememberFocusGiver()
    var inside by remember { mutableStateOf(false) }
    var before by remember { mutableStateOf(open) }
    var coveredBefore by remember { mutableStateOf(covered) }
    // Read while composing the change, before the button that leaves takes the focus with it.
    val had = inside || focus.readerIsOn(WINDOW_PLACE)
    LaunchedEffect(open) {
        val changed = open != before
        before = open
        if (changed && had && !covered) focus.give(WINDOW_PLACE)
    }
    LaunchedEffect(covered) {
        val closed = coveredBefore && !covered
        coveredBefore = covered
        if (closed && !focus.give(WriteTags.SHOW_PROGRESS)) focus.give(WINDOW_PLACE)
    }
    return onFocusChanged { inside = it.hasFocus }
}

@Composable
private fun WindowNotice(notice: WindowRequest) {
    val text = when (notice) {
        WindowRequest.ProofRejected -> stringResource(Res.string.write_window_rejected)
        is WindowRequest.Failed -> stringResource(Res.string.write_window_failed, failureText(notice.failure))
        WindowRequest.NotAllowed -> stringResource(Res.string.write_role_no_role)
        is WindowRequest.Opened, WindowRequest.Cancelled -> return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        StatusGlyph(HealthState.FAILED)
        // A failure can carry a server's words, such as the names of its certificate: untrusted text, whole.
        UntrustedText(
            text,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = Int.MAX_VALUE,
            allowLineBreaks = true,
            maxLength = EXPANDABLE_MAX_LENGTH,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** The last write from the action log. An unknown outcome has its own glyph and asks to look first; there is no retry. */
@Composable
private fun LastWriteLine(last: LastWrite?) {
    last ?: return
    val colors = PoctosTheme.colors
    val action = kindWord(last.action)
    val age = ageOf(last.at)
    if (last.unknown) {
        val words = @Composable { ago: String? ->
            ago?.let { stringResource(Res.string.write_last_unknown_aged, action, it) }
                ?: stringResource(Res.string.write_last_unknown, action)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            Icon(
                PoctosIcons.OutcomeUnknown,
                contentDescription = null,
                modifier = Modifier.size(18.dp.scaledLikeText()),
                tint = colors.status(HealthState.WARNING),
            )
            Text(
                words(age?.let { ageAgo(it) }),
                Modifier.spokenAs(words(age?.let { spokenAgo(it) })),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        return
    }
    val outcome = stringResource(
        when (last.outcome) {
            ActionOutcome.ACCEPTED -> Res.string.write_outcome_accepted
            ActionOutcome.REFUSED -> Res.string.write_outcome_refused
            else -> Res.string.write_outcome_not_sent
        },
    )
    val words = @Composable { ago: String? ->
        ago?.let { stringResource(Res.string.write_last_aged, action, it, outcome) }
            ?: stringResource(Res.string.write_last, action, outcome)
    }
    Text(
        words(age?.let { ageAgo(it) }),
        Modifier.spokenAs(words(age?.let { spokenAgo(it) })),
        style = MaterialTheme.typography.bodySmall,
        color = colors.textMuted,
    )
}

/**
 * The sheet of a write or the progress after one, over the screen in the ui-kit `Overlay`. [placement] follows the
 * window: a bottom sheet on a phone, a dialog on a tablet.
 */
@Composable
fun MachineWriteOverlay(state: MachineWritesState, onIntent: (WriteIntent) -> Unit, placement: OverlayPlacement) {
    val progress = state.progress?.takeUnless { it.hidden }
    val sheet = state.sheet
    when {
        progress != null -> Overlay(
            title = progressWord(progress.action),
            placement = placement,
            onDismiss = { onIntent(WriteIntent.DismissProgress) },
            heightFraction = 0.85f,
            modifier = Modifier.testTag(WriteTags.PROGRESS),
        ) { ProgressContent(state.route, state.access?.cluster, progress, onIntent) }
        sheet != null -> Overlay(
            title = stringResource(sheetTitle(sheet.action)),
            placement = placement,
            onDismiss = { onIntent(WriteIntent.DismissSheet) },
            heightFraction = 0.9f,
            modifier = Modifier.testTag(WriteTags.SHEET),
        ) { SheetContent(state.route, sheet, onIntent) }
    }
}

@Composable
private fun SheetContent(route: Route.Machine, sheet: WriteSheet, onIntent: (WriteIntent) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(Dimensions.ScreenInset), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (val plan = sheet.plan) {
            null -> Text(stringResource(Res.string.write_sheet_preparing), style = MaterialTheme.typography.bodyMedium)
            is WritePlan.Failed -> FailureLine(plan.failure)
            is WritePlan.NotAllowed -> Text(roleLine(plan.roles, sheet.action), style = MaterialTheme.typography.bodyMedium)
            WritePlan.RequiresWindow -> Text(stringResource(Res.string.write_plan_window), style = MaterialTheme.typography.bodyMedium)
            is WritePlan.Refused -> PlanStop(refusal(plan.risk, route.hostname))
            is WritePlan.Unverified -> PlanStop(stringResource(Res.string.write_plan_unverified, route.node, failureText(plan.failure)))
            is WritePlan.OtherMachine -> PlanStop(
                if (plan.actual.isBlank()) {
                    stringResource(Res.string.write_plan_nameless, plan.node)
                } else {
                    stringResource(Res.string.write_plan_other_machine, plan.node, plan.actual, plan.expected)
                },
            )
            is WritePlan.Ready -> ReadySheet(plan, sheet.typed, onIntent)
        }
    }
}

/** What a sheet says, with names from the cluster: whole at any font size, as it is read before a write. The sheet scrolls. */
@Composable
private fun SheetText(
    text: String,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = Color.Unspecified,
    spoken: String? = null,
) {
    UntrustedText(
        text,
        style = style,
        color = color,
        maxLength = WHOLE_MAX_LENGTH,
        maxLines = Int.MAX_VALUE,
        allowLineBreaks = true,
        spoken = spoken,
    )
}

/** A sheet that sends nothing, and says why in words that carry names from the cluster. */
@Composable
private fun PlanStop(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        StatusGlyph(HealthState.FAILED, Modifier.padding(top = 2.dp))
        SheetText(text)
    }
}

/** The sheet names the machine as its node described itself, which is the machine the write goes to. All it says is [plan]'s. */
@Composable
private fun ReadySheet(plan: WritePlan.Ready, typed: TypedText, onIntent: (WriteIntent) -> Unit) {
    val colors = PoctosTheme.colors
    val target = plan.target
    plan.previousUnknown?.let { previous ->
        val action = kindWord(previous.action)
        val age = ageOf(previous.at)
        val words = @Composable { ago: String? ->
            ago?.let { stringResource(Res.string.write_previous_unknown_aged, action, it, target.hostname) }
                ?: stringResource(Res.string.write_previous_unknown, action, target.hostname)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            Icon(
                PoctosIcons.OutcomeUnknown,
                contentDescription = null,
                modifier = Modifier.size(20.dp.scaledLikeText()),
                tint = colors.status(HealthState.WARNING),
            )
            SheetText(
                words(age?.let { ageAgo(it) }),
                spoken = words(age?.let { spokenAgo(it) }),
            )
        }
    }
    val consequence = when (plan.action) {
        MachineActionKind.REBOOT -> Res.string.write_sheet_reboot
        MachineActionKind.SHUTDOWN -> if (plan.cluster.isDemo) Res.string.write_demo_sheet_shutdown else Res.string.write_sheet_shutdown
    }
    SheetText(stringResource(consequence, target.hostname, target.node, plan.clusterName), style = MaterialTheme.typography.bodyLarge)
    if (plan.cluster.isDemo) SheetText(demoText(plan.action))
    SheetText(
        stringResource(
            Res.string.write_sheet_identity,
            plan.clusterName,
            roleNamesText(plan.roles).ifEmpty { "–" },
            stringResource(if (target.controlPlane) Res.string.write_sheet_control_plane else Res.string.write_sheet_worker),
        ),
        style = MaterialTheme.typography.bodySmall,
        color = colors.textMuted,
    )
    if (plan.unusualHostname) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            StatusGlyph(HealthState.WARNING, Modifier.padding(top = 2.dp))
            SheetText(stringResource(Res.string.write_sheet_unusual_hostname, target.hostname))
        }
    }
    plan.etcd?.let { EtcdWarning(it) }
    WriteConfirmation(
        plan = plan,
        typed = typed,
        cancel = stringResource(Res.string.write_keep_running),
        onConfirm = { onIntent(WriteIntent.Confirm(it)) },
        onCancel = { onIntent(WriteIntent.DismissSheet) },
    )
}

/** Beside what a write does: that it touches no machine in the demo, whose machines come back from a shutdown by themselves. */
@Composable
private fun demoText(action: MachineActionKind): String {
    val demo = stringResource(Res.string.write_demo)
    return if (action == MachineActionKind.SHUTDOWN) "$demo ${stringResource(Res.string.write_demo_shutdown)}" else demo
}

/** What remains of etcd while a control plane node is away: a quorum still, or the sheet would be a refusal. */
@Composable
private fun EtcdWarning(risk: EtcdRisk.Remaining) {
    val words = if (risk.remaining > risk.needed) Res.string.write_etcd_spare else Res.string.write_etcd_last
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        StatusGlyph(HealthState.WARNING, Modifier.padding(top = 2.dp))
        SheetText(stringResource(words, risk.remaining, risk.voting, risk.needed))
    }
}

/** Why a write to a control plane node is refused: nothing to confirm, and no way around it in the app. */
@Composable
private fun refusal(risk: EtcdRisk, hostname: String): String = when (risk) {
    is EtcdRisk.Remaining -> stringResource(Res.string.write_refused_quorum, hostname, risk.remaining, risk.voting, risk.needed)
    EtcdRisk.OnlyControlPlane -> stringResource(Res.string.write_refused_only, hostname)
    is EtcdRisk.Unreadable -> stringResource(Res.string.write_refused_unreadable, hostname, failureText(risk.failure))
}

/**
 * On each sentence of the progress by itself: a screen reader says the one that came. Around all of them it read the whole
 * view again with every step, its button too, and put a full stop after each sentence's own.
 */
private val SaidWhenItComes = Modifier.semantics { liveRegion = LiveRegionMode.Polite }

/**
 * A sentence of the progress, said when it comes. One with a long hostname folds after [lines], with the rest behind "Show all",
 * which says what it belongs to, [of]: several can stand there at once.
 */
@Composable
private fun RowScope.ProgressSentence(
    text: String,
    style: TextStyle = LocalTextStyle.current,
    lines: Int = 4,
    of: StringResource = Res.string.write_progress_result_of,
) = ProgressSentence(text, Modifier.weight(1f), style, lines, of)

@Composable
private fun ProgressSentence(
    text: String,
    modifier: Modifier,
    style: TextStyle,
    lines: Int = 4,
    of: StringResource = Res.string.write_progress_result_of,
) = ExpandableUntrustedText(
    text,
    collapsedLines = lines,
    of = stringResource(of),
    modifier = modifier,
    style = style,
    textModifier = SaidWhenItComes,
)

@Composable
private fun ProgressContent(route: Route.Machine, cluster: String?, progress: WriteProgress, onIntent: (WriteIntent) -> Unit) {
    val colors = PoctosTheme.colors
    val host = route.hostname
    Column(
        Modifier.fillMaxWidth().padding(Dimensions.ScreenInset),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Not in the title: a name from the cluster can be long, and the title is what the app says.
        val machine = if (cluster == null) host else stringResource(Res.string.write_progress_machine, host, cluster)
        ExpandableUntrustedText(
            machine,
            collapsedLines = 4,
            of = stringResource(Res.string.write_progress_machine_of),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
            spoken = spokenLine(machine),
        )
        if (route.cluster.isDemo) Text(demoText(progress.action), style = MaterialTheme.typography.bodyMedium)
        when (val result = progress.result) {
            null -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusGlyph(HealthState.PROGRESSING)
                ProgressSentence(stringResource(Res.string.write_progress_sending, kindWord(progress.action), host))
            }
            is WriteResult.Accepted -> Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusGlyph(HealthState.HEALTHY)
                ProgressSentence(
                    stringResource(Res.string.write_progress_started, progressWord(progress.action), host),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            is WriteResult.Refused -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusGlyph(HealthState.FAILED)
                    ProgressSentence(
                        stringResource(Res.string.write_progress_refused, host, kindWord(progress.action)),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                Box(SaidWhenItComes) { FailureLine(result.failure) }
            }
            is WriteResult.Unknown -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        PoctosIcons.OutcomeUnknown,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp.scaledLikeText()),
                        tint = colors.status(HealthState.WARNING),
                    )
                    Text(
                        stringResource(Res.string.write_progress_unknown_title),
                        SaidWhenItComes,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                ProgressSentence(
                    stringResource(Res.string.write_progress_unknown, host, kindWord(progress.action)),
                    Modifier,
                    style = MaterialTheme.typography.bodyLarge,
                    lines = 6,
                )
            }
            is WriteResult.NotSent -> Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusGlyph(HealthState.SUSPENDED)
                Text(notSentText(progress.action, result.reason), SaidWhenItComes, style = MaterialTheme.typography.bodyLarge)
            }
        }
        progress.follow?.let { FollowSteps(host, it, accepted = progress.result is WriteResult.Accepted, demo = route.cluster.isDemo) }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            SecondaryButton(onClick = { onIntent(WriteIntent.DismissProgress) }, enabled = progress.result != null) {
                Text(stringResource(Res.string.write_progress_close))
            }
        }
    }
}

/**
 * Each step the polls saw, in words; the current one leads with the progress glyph, the end with ready or off. A machine that the
 * write took away is meant to be silent, which "Out of reach" does not say. It stays "Out of reach" where that is a guess: after an
 * unknown outcome, once it is late, and when the look failed on anything but the connection.
 */
@Composable
private fun FollowSteps(host: String, follow: FollowState, accepted: Boolean, demo: Boolean) {
    val colors = PoctosTheme.colors
    val (state, words) = when (follow.step) {
        FollowStep.WAITING -> HealthState.PROGRESSING to stringResource(Res.string.write_step_waiting)
        FollowStep.LEAVING -> HealthState.PROGRESSING to stringResource(
            Res.string.write_step_leaving,
            follow.status?.stage?.name?.lowercase()?.replace('_', ' ').orEmpty(),
        )
        FollowStep.OUT_OF_REACH -> if (accepted && !follow.late && follow.failure?.isConnectivity != false) {
            HealthState.PROGRESSING to stringResource(
                when (follow.action) {
                    MachineActionKind.REBOOT -> Res.string.write_step_no_answer_reboot
                    MachineActionKind.SHUTDOWN -> Res.string.write_step_no_answer_shutdown
                },
            )
        } else {
            HealthState.UNKNOWN to stringResource(Res.string.write_step_out_of_reach)
        }
        FollowStep.BOOTING -> HealthState.PROGRESSING to stringResource(Res.string.write_step_booting)
        FollowStep.SETTLING -> HealthState.PROGRESSING to stringResource(Res.string.write_step_settling, host)
        FollowStep.BACK -> HealthState.HEALTHY to stringResource(Res.string.write_step_back, host)
        // What brings it back stands above for the demo, and is not someone's hand.
        FollowStep.OFF ->
            HealthState.SUSPENDED to stringResource(if (demo) Res.string.write_demo_step_off else Res.string.write_step_off, host)
        FollowStep.MAYBE_OFF -> HealthState.UNKNOWN to stringResource(Res.string.write_step_maybe_off, host)
        FollowStep.UNCONFIRMED -> HealthState.UNKNOWN to stringResource(Res.string.write_step_unconfirmed, host)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        StatusGlyph(state)
        ProgressSentence(words, style = MaterialTheme.typography.bodyMedium, lines = 10, of = Res.string.write_progress_step_of)
    }
    if (follow.noRestartSeen) {
        Text(stringResource(Res.string.write_progress_no_restart), SaidWhenItComes, style = MaterialTheme.typography.bodyMedium)
    } else if (follow.late && !follow.done) {
        ProgressSentence(
            stringResource(Res.string.write_progress_late, host),
            Modifier,
            style = MaterialTheme.typography.bodyMedium,
            of = Res.string.write_progress_late_of,
        )
    }
    follow.failure?.takeIf { !follow.done && !it.isConnectivity }?.let {
        UntrustedText(
            stringResource(Res.string.write_progress_poll_failed, failureText(it)),
            SaidWhenItComes,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
            maxLines = Int.MAX_VALUE,
            allowLineBreaks = true,
            maxLength = EXPANDABLE_MAX_LENGTH,
        )
    }
}

/** Why a write was not sent: the words, and whether they go inside "The reboot was not sent: …" */
internal data class NotSentWording(val words: StringResource, val wrapped: Boolean)

/**
 * The wording of each reason. A server that changed since the confirmation has a sentence of its own, the same as
 * pock8s's: it asks the user to confirm again, not only says what happened.
 */
internal fun notSentWording(reason: NotSentReason): NotSentWording = when (reason) {
    NotSentReason.NO_WINDOW, NotSentReason.WINDOW_CLOSED -> NotSentWording(Res.string.write_not_sent_window, wrapped = true)
    NotSentReason.LOCKED, NotSentReason.CANCELLED -> NotSentWording(Res.string.write_not_sent_locked, wrapped = true)
    NotSentReason.SESSION -> NotSentWording(Res.string.write_not_sent_session, wrapped = true)
    NotSentReason.LAPSED -> NotSentWording(Res.string.write_not_sent_lapsed, wrapped = true)
    NotSentReason.LOG_UNAVAILABLE -> NotSentWording(Res.string.write_not_sent_log, wrapped = true)
    NotSentReason.OTHER_MACHINE -> NotSentWording(Res.string.write_not_sent_other_machine, wrapped = true)
    NotSentReason.UNVERIFIED -> NotSentWording(Res.string.write_not_sent_unverified, wrapped = true)
    NotSentReason.ETCD_QUORUM -> NotSentWording(Res.string.write_not_sent_etcd, wrapped = true)
    NotSentReason.EARLIER_WRITE -> NotSentWording(Res.string.write_not_sent_earlier, wrapped = true)
    NotSentReason.NOT_ALLOWED, NotSentReason.NOT_CONFIRMED, NotSentReason.TICKET_REFUSED ->
        NotSentWording(Res.string.write_not_sent_other, wrapped = true)
    NotSentReason.SERVER_CHANGED -> NotSentWording(Res.string.write_not_sent_server_changed, wrapped = false)
}

@Composable
private fun notSentText(kind: MachineActionKind, reason: NotSentReason): String {
    val wording = notSentWording(reason)
    val words = stringResource(wording.words)
    return if (wording.wrapped) stringResource(Res.string.write_progress_not_sent, kindWord(kind), words) else words
}

@Composable
private fun roleLine(roles: List<String>, kind: MachineActionKind?): String {
    if (roles.isEmpty()) return stringResource(Res.string.write_role_no_role)
    val named = roleNamesText(roles)
    return when (kind) {
        null -> stringResource(Res.string.write_role_none, named)
        MachineActionKind.REBOOT -> stringResource(Res.string.write_role_not_reboot, named)
        MachineActionKind.SHUTDOWN -> stringResource(Res.string.write_role_not_shutdown, named)
    }
}

@Composable
private fun actionWord(kind: MachineActionKind): String = stringResource(
    when (kind) {
        MachineActionKind.REBOOT -> Res.string.write_reboot
        MachineActionKind.SHUTDOWN -> Res.string.write_shutdown
    },
)

/** What was sent, as the title of its progress and in its first sentence. */
@Composable
private fun progressWord(kind: MachineActionKind): String = stringResource(
    when (kind) {
        MachineActionKind.REBOOT -> Res.string.write_progress_title_reboot
        MachineActionKind.SHUTDOWN -> Res.string.write_progress_title_shutdown
    },
)

@Composable
private fun kindWord(kind: MachineActionKind): String = stringResource(
    when (kind) {
        MachineActionKind.REBOOT -> Res.string.write_kind_reboot
        MachineActionKind.SHUTDOWN -> Res.string.write_kind_shutdown
    },
)

private fun sheetTitle(kind: MachineActionKind) = when (kind) {
    MachineActionKind.REBOOT -> Res.string.write_sheet_title_reboot
    MachineActionKind.SHUTDOWN -> Res.string.write_sheet_title_shutdown
}

/**
 * The machine screen with its Actions and, over it, the sheet or the progress of a write. The overlay stays inside the
 * machine's pane, as the log's line sheet does, so on a tablet the member list beside it stays readable.
 */
@Composable
fun MachineScreenWithWrites(
    state: MachineState,
    onIntent: (MachineIntent) -> Unit,
    writeState: MachineWritesState,
    onWriteIntent: (WriteIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize()) {
        MachineScreen(state, onIntent, actions = { MachineActions(writeState, onWriteIntent) })
        MachineWriteOverlay(writeState, onWriteIntent, OverlayPlacement.forPalette(LocalLayoutClass.current))
    }
}
