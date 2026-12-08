package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.LastWrite
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.domain.usecase.write.EtcdRisk
import io.github.johnnycube.poctos.domain.usecase.write.FollowState
import io.github.johnnycube.poctos.domain.usecase.write.FollowStep
import io.github.johnnycube.poctos.domain.usecase.write.ImageNote
import io.github.johnnycube.poctos.domain.usecase.write.SendMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.WindowRequest
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.feature.machines.resources.Res
import io.github.johnnycube.poctos.feature.machines.resources.write_busy
import io.github.johnnycube.poctos.feature.machines.resources.write_current_version
import io.github.johnnycube.poctos.feature.machines.resources.write_current_version_failed
import io.github.johnnycube.poctos.feature.machines.resources.write_etcd_only
import io.github.johnnycube.poctos.feature.machines.resources.write_etcd_quorum
import io.github.johnnycube.poctos.feature.machines.resources.write_etcd_remaining
import io.github.johnnycube.poctos.feature.machines.resources.write_etcd_unreadable
import io.github.johnnycube.poctos.feature.machines.resources.write_image_downgrade
import io.github.johnnycube.poctos.feature.machines.resources.write_image_hint
import io.github.johnnycube.poctos.feature.machines.resources.write_image_label
import io.github.johnnycube.poctos.feature.machines.resources.write_image_no_version
import io.github.johnnycube.poctos.feature.machines.resources.write_image_other_registry
import io.github.johnnycube.poctos.feature.machines.resources.write_image_review
import io.github.johnnycube.poctos.feature.machines.resources.write_image_same
import io.github.johnnycube.poctos.feature.machines.resources.write_image_skips
import io.github.johnnycube.poctos.feature.machines.resources.write_keep_running
import io.github.johnnycube.poctos.feature.machines.resources.write_kind_reboot
import io.github.johnnycube.poctos.feature.machines.resources.write_kind_shutdown
import io.github.johnnycube.poctos.feature.machines.resources.write_kind_upgrade
import io.github.johnnycube.poctos.feature.machines.resources.write_last
import io.github.johnnycube.poctos.feature.machines.resources.write_last_unknown
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_locked
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_log
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_other
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_other_machine
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_session
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_unverified
import io.github.johnnycube.poctos.feature.machines.resources.write_not_sent_window
import io.github.johnnycube.poctos.feature.machines.resources.write_outcome_accepted
import io.github.johnnycube.poctos.feature.machines.resources.write_outcome_not_sent
import io.github.johnnycube.poctos.feature.machines.resources.write_outcome_refused
import io.github.johnnycube.poctos.feature.machines.resources.write_plan_nameless
import io.github.johnnycube.poctos.feature.machines.resources.write_plan_other_machine
import io.github.johnnycube.poctos.feature.machines.resources.write_plan_refused
import io.github.johnnycube.poctos.feature.machines.resources.write_plan_unverified
import io.github.johnnycube.poctos.feature.machines.resources.write_plan_window
import io.github.johnnycube.poctos.feature.machines.resources.write_previous_unknown
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_close
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_late
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_no_restart
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_not_sent
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_poll_failed
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_refused
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_sending
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_started
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_title
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_unknown
import io.github.johnnycube.poctos.feature.machines.resources.write_progress_unknown_title
import io.github.johnnycube.poctos.feature.machines.resources.write_reboot
import io.github.johnnycube.poctos.feature.machines.resources.write_reboot_named
import io.github.johnnycube.poctos.feature.machines.resources.write_role_no_role
import io.github.johnnycube.poctos.feature.machines.resources.write_role_none
import io.github.johnnycube.poctos.feature.machines.resources.write_role_not_reboot
import io.github.johnnycube.poctos.feature.machines.resources.write_role_not_shutdown
import io.github.johnnycube.poctos.feature.machines.resources.write_role_not_upgrade
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_control_plane
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_identity
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_preparing
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_reboot
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_shutdown
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_title_reboot
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_title_shutdown
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_title_upgrade
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_unusual_hostname
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_upgrade
import io.github.johnnycube.poctos.feature.machines.resources.write_sheet_worker
import io.github.johnnycube.poctos.feature.machines.resources.write_shutdown
import io.github.johnnycube.poctos.feature.machines.resources.write_shutdown_named
import io.github.johnnycube.poctos.feature.machines.resources.write_step_back
import io.github.johnnycube.poctos.feature.machines.resources.write_step_booting
import io.github.johnnycube.poctos.feature.machines.resources.write_step_leaving
import io.github.johnnycube.poctos.feature.machines.resources.write_step_maybe_off
import io.github.johnnycube.poctos.feature.machines.resources.write_step_off
import io.github.johnnycube.poctos.feature.machines.resources.write_step_out_of_reach
import io.github.johnnycube.poctos.feature.machines.resources.write_step_waiting
import io.github.johnnycube.poctos.feature.machines.resources.write_upgrade
import io.github.johnnycube.poctos.feature.machines.resources.write_upgrade_named
import io.github.johnnycube.poctos.feature.machines.resources.write_upgrade_runs
import io.github.johnnycube.poctos.feature.machines.resources.write_upgrade_runs_other
import io.github.johnnycube.poctos.feature.machines.resources.write_upgrade_version_failed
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
import io.github.johnnycube.poctos.ui.layout.ActionBesideOrBelow
import io.github.johnnycube.poctos.ui.layout.LocalLayoutClass
import io.github.johnnycube.poctos.ui.overlay.Overlay
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.status.StatusGlyph
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import io.github.johnnycube.poctos.ui.write.WriteConfirmation
import org.jetbrains.compose.resources.stringResource

object WriteTags {
    const val OPEN_WINDOW = "write-open-window"
    const val CLOSE_WINDOW = "write-close-window"
    const val SHEET = "write-sheet"
    const val PROGRESS = "write-progress"
    const val IMAGE = "write-image"
    const val IMAGE_REVIEW = "write-image-review"

    fun action(kind: MachineActionKind): String = "write-${kind.name.lowercase()}"
}

/**
 * The machine's Actions (spec, "Before the write"): the write window, the three writes and the last write to this
 * machine. Without the role, one line says so and there is no window to open. Outside the window the writes are shown
 * disabled with the reason; while a write to this machine is under way, too.
 */
@Composable
fun MachineActions(state: MachineWritesState, onIntent: (WriteIntent) -> Unit, modifier: Modifier = Modifier) {
    val access = state.access ?: return
    val colors = PoctosTheme.colors
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                busy = state.requestingWindow,
                enabled = !state.requestingWindow,
                modifier = Modifier.testTag(WriteTags.OPEN_WINDOW),
            ) {
                Icon(PoctosIcons.Power, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(Res.string.write_window_open_action), Modifier.padding(start = 8.dp))
            }
        } else {
            ActionBesideOrBelow(
                text = {
                    Text(
                        stringResource(Res.string.write_window_open, windowClock(left)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.status(HealthState.WARNING),
                    )
                },
                action = {
                    TextAction(
                        stringResource(Res.string.write_window_close_action),
                        onClick = { onIntent(WriteIntent.CloseWindow) },
                        modifier = Modifier.testTag(WriteTags.CLOSE_WINDOW),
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
                    modifier = Modifier.testTag(WriteTags.action(kind)),
                ) { Text(actionWord(kind)) }
            }
        }
        MachineActionKind.entries.filter { it !in access.allowed }.forEach { kind ->
            Text(roleLine(access.roles, kind), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
        }
        if (state.busy) Text(stringResource(Res.string.write_busy), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
        LastWriteLine(state.lastWrite)
    }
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
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

/** The last write from the action log. An unknown outcome has its own glyph and asks to look first; there is no retry. */
@Composable
private fun LastWriteLine(last: LastWrite?) {
    last ?: return
    val colors = PoctosTheme.colors
    if (last.unknown) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            Icon(PoctosIcons.OutcomeUnknown, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.status(HealthState.WARNING))
            Text(stringResource(Res.string.write_last_unknown, kindWord(last.action)), style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    val outcome = when (last.outcome) {
        ActionOutcome.ACCEPTED -> Res.string.write_outcome_accepted
        ActionOutcome.REFUSED -> Res.string.write_outcome_refused
        else -> Res.string.write_outcome_not_sent
    }
    Text(
        stringResource(Res.string.write_last, kindWord(last.action), stringResource(outcome)),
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
    val progress = state.progress
    val sheet = state.sheet
    when {
        progress != null -> Overlay(
            title = stringResource(Res.string.write_progress_title),
            placement = placement,
            onDismiss = { onIntent(WriteIntent.DismissProgress) },
            heightFraction = 0.85f,
            modifier = Modifier.testTag(WriteTags.PROGRESS),
        ) { ProgressContent(state.route, progress, onIntent) }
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
            is WritePlan.Refused -> Text(stringResource(Res.string.write_plan_refused), style = MaterialTheme.typography.bodyMedium)
            is WritePlan.Unverified -> PlanStop(stringResource(Res.string.write_plan_unverified, route.node, failureText(plan.failure)))
            is WritePlan.OtherMachine -> PlanStop(
                if (plan.actual.isBlank()) {
                    stringResource(Res.string.write_plan_nameless, plan.node)
                } else {
                    stringResource(Res.string.write_plan_other_machine, plan.node, plan.actual, plan.expected)
                },
            )
            is WritePlan.Ready -> ReadySheet(sheet, plan, onIntent)
        }
    }
}

/** A sheet that sends nothing, and says why in words that carry names from the cluster. */
@Composable
private fun PlanStop(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        StatusGlyph(HealthState.FAILED, Modifier.padding(top = 2.dp))
        UntrustedText(text, style = MaterialTheme.typography.bodyMedium, maxLength = 1024, maxLines = 10, allowLineBreaks = true)
    }
}

/** The sheet names the machine as its node described itself, which is the machine the write goes to. */
@Composable
private fun ReadySheet(sheet: WriteSheet, plan: WritePlan.Ready, onIntent: (WriteIntent) -> Unit) {
    val colors = PoctosTheme.colors
    val target = plan.target
    plan.previousUnknown?.let { previous ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            Icon(PoctosIcons.OutcomeUnknown, contentDescription = null, modifier = Modifier.size(20.dp), tint = colors.status(HealthState.WARNING))
            UntrustedText(
                stringResource(Res.string.write_previous_unknown, kindWord(previous.action), target.hostname),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 8,
                allowLineBreaks = true,
            )
        }
    }
    val consequence = when (sheet.action) {
        MachineActionKind.REBOOT -> Res.string.write_sheet_reboot
        MachineActionKind.SHUTDOWN -> Res.string.write_sheet_shutdown
        MachineActionKind.UPGRADE -> Res.string.write_sheet_upgrade
    }
    UntrustedText(
        stringResource(consequence, target.hostname, target.node, plan.clusterName),
        style = MaterialTheme.typography.bodyLarge,
        maxLines = 12,
        allowLineBreaks = true,
    )
    UntrustedText(
        stringResource(
            Res.string.write_sheet_identity,
            plan.clusterName,
            plan.roles.joinToString(", ").ifEmpty { "–" },
            stringResource(if (target.controlPlane) Res.string.write_sheet_control_plane else Res.string.write_sheet_worker),
        ),
        style = MaterialTheme.typography.bodySmall,
        color = colors.textMuted,
        maxLines = 6,
        allowLineBreaks = true,
    )
    if (plan.unusualHostname) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            StatusGlyph(HealthState.WARNING, Modifier.padding(top = 2.dp))
            UntrustedText(
                stringResource(Res.string.write_sheet_unusual_hostname, target.hostname),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 8,
                allowLineBreaks = true,
            )
        }
    }
    plan.etcd?.let { EtcdWarning(it) }
    if (sheet.action == MachineActionKind.UPGRADE) {
        UpgradeImage(sheet, plan, onIntent)
        ImageToInstall(sheet)
    }
    WriteConfirmation(
        friction = plan.friction,
        action = actionNamed(sheet.action, target.hostname),
        cancel = stringResource(Res.string.write_keep_running),
        onConfirm = { onIntent(WriteIntent.Confirm(it)) },
        onCancel = { onIntent(WriteIntent.DismissSheet) },
        ready = sheet.complete,
        acknowledgedUnknown = plan.previousUnknown?.attempt,
    )
}

/** Warned, never refused (owner question 4). The quorum and the only control plane are failures in colour and word. */
@Composable
private fun EtcdWarning(risk: EtcdRisk) {
    val (state, text) = when (risk) {
        is EtcdRisk.Remaining -> if (risk.quorumLost) {
            HealthState.FAILED to stringResource(Res.string.write_etcd_quorum)
        } else {
            HealthState.WARNING to stringResource(Res.string.write_etcd_remaining, risk.voting, risk.remaining)
        }
        EtcdRisk.OnlyControlPlane -> HealthState.FAILED to stringResource(Res.string.write_etcd_only)
        is EtcdRisk.Unreadable -> HealthState.UNKNOWN to stringResource(Res.string.write_etcd_unreadable, failureText(risk.failure))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        StatusGlyph(state, Modifier.padding(top = 2.dp))
        UntrustedText(text, style = MaterialTheme.typography.bodyMedium, maxLines = 8, allowLineBreaks = true)
    }
}

@Composable
private fun UpgradeImage(sheet: WriteSheet, plan: WritePlan.Ready, onIntent: (WriteIntent) -> Unit) {
    val colors = PoctosTheme.colors
    when (val current = plan.currentVersion) {
        is Outcome.Success -> UntrustedText(
            stringResource(Res.string.write_current_version, current.value.tag),
            style = PoctosTheme.type.mono,
            maxLines = 2,
        )
        is Outcome.Failure -> Text(
            stringResource(Res.string.write_current_version_failed, failureText(current.failure)),
            style = MaterialTheme.typography.bodyMedium,
        )
        null -> Unit
    }
    OutlinedTextField(
        value = sheet.image,
        onValueChange = { onIntent(WriteIntent.Image(it)) },
        label = { Text(stringResource(Res.string.write_image_label)) },
        singleLine = true,
        textStyle = PoctosTheme.type.code,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth().testTag(WriteTags.IMAGE),
    )
    Text(stringResource(Res.string.write_image_hint), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
    sheet.imageNotes.forEach { note ->
        val text = when (note) {
            is ImageNote.Downgrade -> stringResource(Res.string.write_image_downgrade, note.running, note.image)
            is ImageNote.SkipsMinor -> stringResource(Res.string.write_image_skips, note.running, note.image)
            is ImageNote.SameRelease -> stringResource(Res.string.write_image_same, note.tag)
            ImageNote.NoVersion -> stringResource(Res.string.write_image_no_version)
            is ImageNote.OtherRegistry -> stringResource(Res.string.write_image_other_registry, note.repository)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            StatusGlyph(HealthState.WARNING, Modifier.padding(top = 2.dp))
            UntrustedText(text, style = MaterialTheme.typography.bodyMedium, maxLines = 6, allowLineBreaks = true)
        }
    }
}

/**
 * The image as it will be sent, whole and wrapped, right above the button: the field scrolls a long reference out of
 * sight, and a schematic id or a registry is easy to misread there.
 */
@Composable
private fun ImageToInstall(sheet: WriteSheet) {
    val image = sheet.image.trim()
    if (!SendMachineWrite.isImage(image)) return
    Column(Modifier.fillMaxWidth().testTag(WriteTags.IMAGE_REVIEW), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(Res.string.write_image_review), style = MaterialTheme.typography.bodySmall, color = PoctosTheme.colors.textMuted)
        UntrustedText(image, style = PoctosTheme.type.code, maxLength = 512, maxLines = 12, allowLineBreaks = false)
    }
}

@Composable
private fun ProgressContent(route: Route.Machine, progress: WriteProgress, onIntent: (WriteIntent) -> Unit) {
    val colors = PoctosTheme.colors
    val host = route.hostname
    Column(
        Modifier.fillMaxWidth().padding(Dimensions.ScreenInset).semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (val result = progress.result) {
            null -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusGlyph(HealthState.PROGRESSING)
                UntrustedText(stringResource(Res.string.write_progress_sending, kindWord(progress.action), host), maxLines = 4, allowLineBreaks = true)
            }
            is WriteResult.Accepted -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusGlyph(HealthState.HEALTHY)
                UntrustedText(
                    stringResource(Res.string.write_progress_started, actionWord(progress.action), host),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 4,
                    allowLineBreaks = true,
                )
            }
            is WriteResult.Refused -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusGlyph(HealthState.FAILED)
                    UntrustedText(stringResource(Res.string.write_progress_refused, host), style = MaterialTheme.typography.bodyLarge, maxLines = 4)
                }
                FailureLine(result.failure)
            }
            is WriteResult.Unknown -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(PoctosIcons.OutcomeUnknown, contentDescription = null, modifier = Modifier.size(22.dp), tint = colors.status(HealthState.WARNING))
                    Text(stringResource(Res.string.write_progress_unknown_title), style = MaterialTheme.typography.titleMedium)
                }
                UntrustedText(
                    stringResource(Res.string.write_progress_unknown, host, kindWord(progress.action)),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 6,
                    allowLineBreaks = true,
                )
            }
            is WriteResult.NotSent -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusGlyph(HealthState.SUSPENDED)
                Text(stringResource(Res.string.write_progress_not_sent, notSentWords(result.reason)), style = MaterialTheme.typography.bodyLarge)
            }
        }
        progress.follow?.let { FollowSteps(host, progress, it) }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            SecondaryButton(onClick = { onIntent(WriteIntent.DismissProgress) }, enabled = progress.result != null) {
                Text(stringResource(Res.string.write_progress_close))
            }
        }
    }
}

/** Each step the polls saw, in words; the current one leads with the progress glyph, the end with ready or off. */
@Composable
private fun FollowSteps(host: String, progress: WriteProgress, follow: FollowState) {
    val colors = PoctosTheme.colors
    val (state, words) = when (follow.step) {
        FollowStep.WAITING -> HealthState.PROGRESSING to stringResource(Res.string.write_step_waiting)
        FollowStep.LEAVING -> HealthState.PROGRESSING to stringResource(
            Res.string.write_step_leaving,
            follow.status?.stage?.name?.lowercase()?.replace('_', ' ').orEmpty(),
        )
        FollowStep.OUT_OF_REACH -> HealthState.UNKNOWN to stringResource(Res.string.write_step_out_of_reach)
        FollowStep.BOOTING -> HealthState.PROGRESSING to stringResource(Res.string.write_step_booting)
        FollowStep.BACK -> HealthState.HEALTHY to stringResource(Res.string.write_step_back, host)
        FollowStep.OFF -> HealthState.SUSPENDED to stringResource(Res.string.write_step_off, host)
        FollowStep.MAYBE_OFF -> HealthState.UNKNOWN to stringResource(Res.string.write_step_maybe_off, host)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        StatusGlyph(state)
        UntrustedText(words, style = MaterialTheme.typography.bodyMedium, maxLines = 4, allowLineBreaks = true)
    }
    if (follow.noRestartSeen) {
        Text(stringResource(Res.string.write_progress_no_restart), style = MaterialTheme.typography.bodyMedium)
    } else if (follow.late && !follow.done) {
        UntrustedText(stringResource(Res.string.write_progress_late, host), style = MaterialTheme.typography.bodyMedium, maxLines = 4)
    }
    follow.failure?.takeIf { !follow.done && !it.isConnectivity }?.let {
        Text(stringResource(Res.string.write_progress_poll_failed, failureText(it)), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
    }
    when (val version = follow.version) {
        is Outcome.Success -> {
            val expected = progress.expectedRelease
            val upgraded = progress.upgraded
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusGlyph(if (upgraded == false) HealthState.WARNING else HealthState.HEALTHY)
                UntrustedText(
                    if (upgraded == false && expected != null) {
                        stringResource(Res.string.write_upgrade_runs_other, version.value.tag, expected)
                    } else {
                        stringResource(Res.string.write_upgrade_runs, version.value.tag)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 4,
                )
            }
        }
        is Outcome.Failure -> Text(stringResource(Res.string.write_upgrade_version_failed, failureText(version.failure)))
        null -> Unit
    }
}

@Composable
private fun notSentWords(reason: NotSentReason): String = stringResource(
    when (reason) {
        NotSentReason.NO_WINDOW, NotSentReason.WINDOW_CLOSED -> Res.string.write_not_sent_window
        NotSentReason.LOCKED, NotSentReason.CANCELLED -> Res.string.write_not_sent_locked
        NotSentReason.SESSION -> Res.string.write_not_sent_session
        NotSentReason.LOG_UNAVAILABLE -> Res.string.write_not_sent_log
        NotSentReason.OTHER_MACHINE -> Res.string.write_not_sent_other_machine
        NotSentReason.UNVERIFIED -> Res.string.write_not_sent_unverified
        NotSentReason.NOT_ALLOWED, NotSentReason.NOT_CONFIRMED, NotSentReason.TICKET_REFUSED -> Res.string.write_not_sent_other
    },
)

@Composable
private fun roleLine(roles: List<String>, kind: MachineActionKind?): String {
    if (roles.isEmpty()) return stringResource(Res.string.write_role_no_role)
    val named = roles.joinToString(", ")
    return when (kind) {
        null -> stringResource(Res.string.write_role_none, named)
        MachineActionKind.REBOOT -> stringResource(Res.string.write_role_not_reboot, named)
        MachineActionKind.SHUTDOWN -> stringResource(Res.string.write_role_not_shutdown, named)
        MachineActionKind.UPGRADE -> stringResource(Res.string.write_role_not_upgrade, named)
    }
}

@Composable
private fun actionWord(kind: MachineActionKind): String = stringResource(
    when (kind) {
        MachineActionKind.REBOOT -> Res.string.write_reboot
        MachineActionKind.SHUTDOWN -> Res.string.write_shutdown
        MachineActionKind.UPGRADE -> Res.string.write_upgrade
    },
)

@Composable
private fun actionNamed(kind: MachineActionKind, hostname: String): String = stringResource(
    when (kind) {
        MachineActionKind.REBOOT -> Res.string.write_reboot_named
        MachineActionKind.SHUTDOWN -> Res.string.write_shutdown_named
        MachineActionKind.UPGRADE -> Res.string.write_upgrade_named
    },
    hostname,
)

@Composable
private fun kindWord(kind: MachineActionKind): String = stringResource(
    when (kind) {
        MachineActionKind.REBOOT -> Res.string.write_kind_reboot
        MachineActionKind.SHUTDOWN -> Res.string.write_kind_shutdown
        MachineActionKind.UPGRADE -> Res.string.write_kind_upgrade
    },
)

private fun sheetTitle(kind: MachineActionKind) = when (kind) {
    MachineActionKind.REBOOT -> Res.string.write_sheet_title_reboot
    MachineActionKind.SHUTDOWN -> Res.string.write_sheet_title_shutdown
    MachineActionKind.UPGRADE -> Res.string.write_sheet_title_upgrade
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
