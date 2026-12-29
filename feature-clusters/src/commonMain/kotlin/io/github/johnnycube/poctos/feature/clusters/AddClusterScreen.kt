package io.github.johnnycube.poctos.feature.clusters

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import io.github.johnnycube.poctos.domain.model.ContextPreview
import io.github.johnnycube.poctos.domain.model.EndpointAddress
import io.github.johnnycube.poctos.domain.model.ImportIssue
import io.github.johnnycube.poctos.domain.model.KeyAlgorithm
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.RoleAdvice
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.allows
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.feature.clusters.resources.Res
import io.github.johnnycube.poctos.feature.clusters.resources.add_advice_admin
import io.github.johnnycube.poctos.feature.clusters.resources.add_advice_admin_unused
import io.github.johnnycube.poctos.feature.clusters.resources.add_advice_more
import io.github.johnnycube.poctos.feature.clusters.resources.add_advice_more_unused
import io.github.johnnycube.poctos.feature.clusters.resources.add_advice_no_reads
import io.github.johnnycube.poctos.feature.clusters.resources.add_advice_none
import io.github.johnnycube.poctos.feature.clusters.resources.add_advice_reader
import io.github.johnnycube.poctos.feature.clusters.resources.add_advice_unknown
import io.github.johnnycube.poctos.feature.clusters.resources.add_back
import io.github.johnnycube.poctos.feature.clusters.resources.add_body
import io.github.johnnycube.poctos.feature.clusters.resources.add_clipboard_empty
import io.github.johnnycube.poctos.feature.clusters.resources.add_context_not_ticked
import io.github.johnnycube.poctos.feature.clusters.resources.add_context_ticked
import io.github.johnnycube.poctos.feature.clusters.resources.add_contexts_count
import io.github.johnnycube.poctos.feature.clusters.resources.add_contexts_title
import io.github.johnnycube.poctos.feature.clusters.resources.add_demo
import io.github.johnnycube.poctos.feature.clusters.resources.add_demo_body
import io.github.johnnycube.poctos.feature.clusters.resources.add_demo_failed
import io.github.johnnycube.poctos.feature.clusters.resources.add_demo_title
import io.github.johnnycube.poctos.feature.clusters.resources.add_endpoint_dialled
import io.github.johnnycube.poctos.feature.clusters.resources.add_endpoint_dialled_https
import io.github.johnnycube.poctos.feature.clusters.resources.add_failure_of
import io.github.johnnycube.poctos.feature.clusters.resources.add_field_ca
import io.github.johnnycube.poctos.feature.clusters.resources.add_field_endpoints
import io.github.johnnycube.poctos.feature.clusters.resources.add_field_key
import io.github.johnnycube.poctos.feature.clusters.resources.add_field_nodes
import io.github.johnnycube.poctos.feature.clusters.resources.add_field_nodes_none
import io.github.johnnycube.poctos.feature.clusters.resources.add_field_roles
import io.github.johnnycube.poctos.feature.clusters.resources.add_field_subject
import io.github.johnnycube.poctos.feature.clusters.resources.add_field_valid
import io.github.johnnycube.poctos.feature.clusters.resources.add_import
import io.github.johnnycube.poctos.feature.clusters.resources.add_open_file
import io.github.johnnycube.poctos.feature.clusters.resources.add_paste
import io.github.johnnycube.poctos.feature.clusters.resources.add_paste_hint
import io.github.johnnycube.poctos.feature.clusters.resources.add_reader_body
import io.github.johnnycube.poctos.feature.clusters.resources.add_reader_command
import io.github.johnnycube.poctos.feature.clusters.resources.add_reader_then
import io.github.johnnycube.poctos.feature.clusters.resources.add_reader_title
import io.github.johnnycube.poctos.feature.clusters.resources.add_reading
import io.github.johnnycube.poctos.feature.clusters.resources.add_review
import io.github.johnnycube.poctos.feature.clusters.resources.add_review_body
import io.github.johnnycube.poctos.feature.clusters.resources.add_review_title
import io.github.johnnycube.poctos.feature.clusters.resources.add_scan
import io.github.johnnycube.poctos.feature.clusters.resources.add_scan_body
import io.github.johnnycube.poctos.feature.clusters.resources.add_scanned
import io.github.johnnycube.poctos.feature.clusters.resources.add_start_over
import io.github.johnnycube.poctos.feature.clusters.resources.add_title
import io.github.johnnycube.poctos.feature.clusters.resources.file_busy
import io.github.johnnycube.poctos.feature.clusters.resources.file_interrupted
import io.github.johnnycube.poctos.feature.clusters.resources.file_timed_out
import io.github.johnnycube.poctos.feature.clusters.resources.import_cut_all
import io.github.johnnycube.poctos.feature.clusters.resources.import_cut_none
import io.github.johnnycube.poctos.feature.clusters.resources.import_cut_not_stored
import io.github.johnnycube.poctos.feature.clusters.resources.import_cut_some
import io.github.johnnycube.poctos.feature.clusters.resources.import_cut_stored
import io.github.johnnycube.poctos.feature.clusters.resources.issue_already_imported
import io.github.johnnycube.poctos.feature.clusters.resources.issue_bad_ca
import io.github.johnnycube.poctos.feature.clusters.resources.issue_bad_certificate
import io.github.johnnycube.poctos.feature.clusters.resources.issue_bad_endpoint
import io.github.johnnycube.poctos.feature.clusters.resources.issue_bad_role_name
import io.github.johnnycube.poctos.feature.clusters.resources.issue_expired
import io.github.johnnycube.poctos.feature.clusters.resources.issue_key_mismatch
import io.github.johnnycube.poctos.feature.clusters.resources.issue_no_ca
import io.github.johnnycube.poctos.feature.clusters.resources.issue_no_certificate
import io.github.johnnycube.poctos.feature.clusters.resources.issue_no_endpoints
import io.github.johnnycube.poctos.feature.clusters.resources.issue_no_key
import io.github.johnnycube.poctos.feature.clusters.resources.issue_not_issued_by_ca
import io.github.johnnycube.poctos.feature.clusters.resources.issue_not_yet_valid
import io.github.johnnycube.poctos.feature.clusters.resources.issue_routes_through_omni
import io.github.johnnycube.poctos.feature.clusters.resources.issue_signs_in_through_omni
import io.github.johnnycube.poctos.feature.clusters.resources.issue_unsupported_key
import io.github.johnnycube.poctos.feature.clusters.resources.issue_unsupported_sign_in
import io.github.johnnycube.poctos.feature.clusters.resources.scan_camera_denied
import io.github.johnnycube.poctos.feature.clusters.resources.scan_camera_settings
import io.github.johnnycube.poctos.feature.clusters.resources.scan_no_camera
import io.github.johnnycube.poctos.feature.clusters.resources.scan_not_a_talosconfig
import io.github.johnnycube.poctos.feature.clusters.resources.scan_open_settings
import io.github.johnnycube.poctos.feature.clusters.resources.scan_too_large
import io.github.johnnycube.poctos.ui.activity.ActivityBar
import io.github.johnnycube.poctos.ui.activity.ButtonProgress
import io.github.johnnycube.poctos.ui.chips.IconAction
import io.github.johnnycube.poctos.ui.chips.PrimaryButton
import io.github.johnnycube.poctos.ui.chips.SecondaryButton
import io.github.johnnycube.poctos.ui.chips.TextAction
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.context.RoleMarker
import io.github.johnnycube.poctos.ui.context.roleAdviceText
import io.github.johnnycube.poctos.ui.failure.failureText
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.keys.AppKey
import io.github.johnnycube.poctos.ui.keys.focusBackAfter
import io.github.johnnycube.poctos.ui.keys.focusPlace
import io.github.johnnycube.poctos.ui.keys.offersKeys
import io.github.johnnycube.poctos.ui.keys.screenTitle
import io.github.johnnycube.poctos.ui.layout.LocalShortWindow
import io.github.johnnycube.poctos.ui.layout.listEndRoom
import io.github.johnnycube.poctos.ui.status.StatusGlyph
import io.github.johnnycube.poctos.ui.text.ExpandableUntrustedText
import io.github.johnnycube.poctos.ui.text.NAME_LINES
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.text.WholeUntrustedText
import io.github.johnnycube.poctos.ui.text.detailLines
import io.github.johnnycube.poctos.ui.text.roleNamesText
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

object AddClusterTags {
    const val OPEN_FILE = "add-open-file"
    const val PASTE = "add-paste"
    const val SCAN = "add-scan"
    const val SCAN_NOTICE = "add-scan-notice"
    const val CAMERA_SETTINGS = "add-camera-settings"
    const val SCANNED = "add-scanned"
    const val DEMO = "add-demo"
    const val DEMO_FAILED = "add-demo-failed"
    const val REVIEW = "add-review"
    const val IMPORT = "add-import"
    const val BACK = "add-back"
    const val DIALLED = "add-dialled"
    const val FILE_NOTICE = "add-file-notice"
    const val IMPORT_CUT = "add-import-cut"

    fun context(name: String): String = "add-context-$name"
}

/**
 * The import of a talosconfig, stateless. [onOpenFile], [onPaste] and [onScanQr] are the platform's: the Android app
 * opens the system file picker, reads the clipboard or starts the QR scanner and answers with [AddClusterIntent.Loaded]
 * or [AddClusterIntent.ScanRefused]. [onOpenCameraSettings] opens the app's settings after Android stopped asking for
 * the camera.
 *
 * [demo] is what the end of the first step offers people without a cluster at hand; null while the demo cluster is there. It is
 * no import, so it goes to the shell, not to this flow.
 *
 * Everything from the talosconfig (context names, endpoints, certificate subjects) is drawn as untrusted text. The CA
 * fingerprint is shown in full and grouped, so it can be compared by eye.
 */
@Composable
fun AddClusterScreen(
    state: AddClusterState,
    onIntent: (AddClusterIntent) -> Unit,
    onOpenFile: () -> Unit,
    onPaste: () -> Unit,
    onScanQr: () -> Unit = {},
    onOpenCameraSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
    demo: DemoOffer? = null,
) {
    // As Android's back: one step back, and from the first step the shell leaves the import.
    val keys: Map<AppKey, () -> Unit> =
        if (state.step == AddClusterStep.SOURCE) emptyMap() else mapOf(AppKey.BACK to { onIntent(AddClusterIntent.StepBack) })
    Column(modifier.fillMaxSize().offersKeys(keys)) {
        ActivityBar(active = state.reading || state.importing, description = stringResource(Res.string.add_reading))
        // Each step starts at its top, whichever way one came to it.
        val scroll = key(state.step) { rememberScrollState() }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(scroll)
                    // Inside what scrolls, so that a swipe beside the text scrolls it too.
                    .wrapContentWidth()
                    .widthIn(max = Dimensions.ProseMaxWidth + 120.dp)
                    .fillMaxWidth()
                    .padding(horizontal = Dimensions.ScreenInset)
                    .padding(top = 12.dp, bottom = listEndRoom(least = 12.dp)),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                StepTitle(state.step) { onIntent(AddClusterIntent.StepBack) }
                when (state.step) {
                    AddClusterStep.SOURCE -> SourceStep(state, onOpenFile, onPaste, onScanQr, onOpenCameraSettings, demo)
                    AddClusterStep.CONTEXTS -> ContextsStep(state, onIntent)
                    AddClusterStep.REVIEW -> ReviewStep(state, onIntent)
                }
                // The source step shows its failure beside the file and paste buttons it belongs to.
                if (state.step != AddClusterStep.SOURCE) state.failure?.let { FailureText(it) }
            }
        }
    }
}

@Composable
private fun FailureText(failure: TalosFailure) {
    // Up to the gateway's 300 characters of a server's message and the sentence around it.
    ExpandableUntrustedText(
        failureText(failure),
        collapsedLines = 6,
        of = stringResource(Res.string.add_failure_of),
        style = MaterialTheme.typography.bodyMedium,
        color = PoctosTheme.colors.status(HealthState.FAILED),
        textModifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** One title for all steps, so that the focus comes back to it with each. */
@Composable
private fun StepTitle(step: AddClusterStep, onBack: () -> Unit) {
    val text = stringResource(
        when (step) {
            AddClusterStep.SOURCE -> Res.string.add_title
            AddClusterStep.CONTEXTS -> Res.string.add_contexts_title
            AddClusterStep.REVIEW -> Res.string.add_review_title
        },
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (step != AddClusterStep.SOURCE) {
            IconAction(PoctosIcons.Back, stringResource(Res.string.add_back), onBack, Modifier.focusPlace(AddClusterTags.BACK))
        }
        Text(text, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.screenTitle(part = step))
    }
}

@Composable
private fun ColumnScope.SourceStep(
    state: AddClusterState,
    onOpenFile: () -> Unit,
    onPaste: () -> Unit,
    onScanQr: () -> Unit,
    onOpenCameraSettings: () -> Unit,
    demo: DemoOffer?,
) {
    val colors = PoctosTheme.colors
    state.importCut?.let { ImportCutNotice(it) }
    Text(stringResource(Res.string.add_body), style = MaterialTheme.typography.bodyMedium, color = colors.textMuted)
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = colors.raised,
        contentColor = colors.text,
        border = BorderStroke(1.dp, colors.line),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RoleMarker(RoleAdvice.READ_ONLY, Modifier.size(18.dp.scaledLikeText()))
                Text(stringResource(Res.string.add_reader_title), style = MaterialTheme.typography.titleSmall)
            }
            Text(stringResource(Res.string.add_reader_body), style = MaterialTheme.typography.bodyMedium)
            SelectionContainer(Modifier.focusRing(PoctosTheme.colors.accent, PoctosShapes.control)) {
                Text(stringResource(Res.string.add_reader_command), style = PoctosTheme.type.monoSmall, color = colors.text)
            }
            Text(stringResource(Res.string.add_reader_then), style = MaterialTheme.typography.bodyMedium)
        }
    }
    PrimaryButton(
        onClick = onOpenFile,
        enabled = !state.reading,
        busy = state.reading,
        modifier = Modifier.fillMaxWidth().focusPlace(AddClusterTags.OPEN_FILE).focusBackAfter(state.reading),
    ) {
        Icon(PoctosIcons.File, contentDescription = null, modifier = Modifier.size(18.dp.scaledLikeText()))
        Text(stringResource(Res.string.add_open_file), modifier = Modifier.padding(start = 8.dp))
    }
    state.fileNotice?.let { FileNoticeLine(it) }
    SecondaryButton(
        onClick = onPaste,
        enabled = !state.reading,
        modifier = Modifier.fillMaxWidth().focusPlace(AddClusterTags.PASTE).focusBackAfter(state.reading),
    ) {
        Icon(PoctosIcons.Paste, contentDescription = null, modifier = Modifier.size(18.dp.scaledLikeText()))
        Text(stringResource(Res.string.add_paste), modifier = Modifier.padding(start = 8.dp))
    }
    Text(stringResource(Res.string.add_paste_hint), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
    if (state.clipboardEmpty) {
        Text(
            stringResource(Res.string.add_clipboard_empty),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    // Only a file or a paste fails here: the reader fails only on what is no talosconfig, which a scan says in its notice.
    state.failure?.let { FailureText(it) }
    SecondaryButton(
        onClick = onScanQr,
        enabled = !state.reading,
        modifier = Modifier.fillMaxWidth().focusPlace(AddClusterTags.SCAN).focusBackAfter(state.reading),
    ) {
        Icon(PoctosIcons.QrCode, contentDescription = null, modifier = Modifier.size(18.dp.scaledLikeText()))
        Text(stringResource(Res.string.add_scan), modifier = Modifier.padding(start = 8.dp))
    }
    Text(stringResource(Res.string.add_scan_body), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
    state.scanNotice?.let { ScanNoticeLine(it, onOpenCameraSettings) }
    demo?.let { TryDemo(it, enabled = !state.reading) }
}

/** The demo cluster on the first step: what its button does ([onTry]), and whether the last try [failed]. */
class DemoOffer(val failed: Boolean = false, val onTry: () -> Unit = {})

@Composable
private fun TryDemo(demo: DemoOffer, enabled: Boolean) {
    val colors = PoctosTheme.colors
    HorizontalDivider(color = colors.line)
    Text(
        stringResource(Res.string.add_demo_title),
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.semantics { heading() },
    )
    Text(stringResource(Res.string.add_demo_body), style = MaterialTheme.typography.bodyMedium, color = colors.textMuted)
    SecondaryButton(
        onClick = demo.onTry,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().focusPlace(AddClusterTags.DEMO),
    ) { Text(stringResource(Res.string.add_demo)) }
    if (demo.failed) {
        Text(
            stringResource(Res.string.add_demo_failed),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.status(HealthState.FAILED),
            modifier = Modifier.testTag(AddClusterTags.DEMO_FAILED).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/**
 * Why the scan gave no talosconfig, with a glyph so the state is not told by colour alone. A refused camera only warns:
 * the other sources still work. After Android stopped asking, the only way left is the app's settings.
 */
@Composable
private fun ScanNoticeLine(notice: ScanNotice, onOpenCameraSettings: () -> Unit) {
    val (state, text) = when (notice) {
        ScanNotice.CAMERA_DENIED -> HealthState.WARNING to Res.string.scan_camera_denied
        ScanNotice.CAMERA_SETTINGS -> HealthState.WARNING to Res.string.scan_camera_settings
        ScanNotice.NO_CAMERA -> HealthState.WARNING to Res.string.scan_no_camera
        ScanNotice.TOO_LARGE -> HealthState.FAILED to Res.string.scan_too_large
        ScanNotice.NOT_A_TALOSCONFIG -> HealthState.FAILED to Res.string.scan_not_a_talosconfig
    }
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatusGlyph(state, Modifier.padding(top = 2.dp), size = 16.dp.scaledLikeText())
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(text),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag(AddClusterTags.SCAN_NOTICE).semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (notice == ScanNotice.CAMERA_SETTINGS) {
                TextAction(
                    stringResource(Res.string.scan_open_settings),
                    onClick = onOpenCameraSettings,
                    // The label starts under the notice's text, not at the button's padding.
                    modifier = Modifier.offset(x = -TEXT_ACTION_INSET).focusPlace(AddClusterTags.CAMERA_SETTINGS),
                )
            }
        }
    }
}

/** Why a picked file gave nothing, with a glyph so the state is not told by colour alone; announced once it shows. */
@Composable
private fun FileNoticeLine(notice: FileNotice) {
    val text = when (notice) {
        FileNotice.TIMED_OUT -> Res.string.file_timed_out
        FileNotice.INTERRUPTED -> Res.string.file_interrupted
        FileNotice.BUSY -> Res.string.file_busy
    }
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatusGlyph(HealthState.WARNING, Modifier.padding(top = 2.dp), size = 16.dp.scaledLikeText())
        Text(
            stringResource(text),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(AddClusterTags.FILE_NOTICE).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** What a lock left of an import: first what happened and what to do, then the names, as untrusted as ever. */
@Composable
private fun ImportCutNotice(cut: ImportCut) {
    val colors = PoctosTheme.colors
    Surface(
        shape = MaterialTheme.shapes.small,
        color = colors.raised,
        contentColor = colors.text,
        border = BorderStroke(1.dp, colors.status(HealthState.WARNING)),
        modifier = Modifier.fillMaxWidth().testTag(AddClusterTags.IMPORT_CUT),
    ) {
        Row(
            Modifier.padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            StatusGlyph(HealthState.WARNING, Modifier.padding(top = 2.dp), size = 16.dp.scaledLikeText())
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(
                        when {
                            cut.notStored.isEmpty() -> Res.string.import_cut_all
                            cut.stored.isEmpty() -> Res.string.import_cut_none
                            else -> Res.string.import_cut_some
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (cut.stored.isNotEmpty()) Field(stringResource(Res.string.import_cut_stored)) { ContextNames(cut.stored) }
                if (cut.notStored.isNotEmpty()) Field(stringResource(Res.string.import_cut_not_stored)) { ContextNames(cut.notStored) }
            }
        }
    }
}

@Composable
private fun ContextNames(names: List<String>) =
    names.forEach { UntrustedText(it, style = MaterialTheme.typography.titleSmall, maxLines = NAME_LINES) }

/** The start padding of a text button's label (Material 3's `TextButtonContentPadding`). */
private val TEXT_ACTION_INSET = 12.dp

@Composable
private fun ColumnScope.ContextsStep(state: AddClusterState, onIntent: (AddClusterIntent) -> Unit) {
    val colors = PoctosTheme.colors
    Text(
        pluralStringResource(Res.plurals.add_contexts_count, state.contexts.size, state.contexts.size),
        style = MaterialTheme.typography.bodyMedium,
        color = colors.textMuted,
    )
    if (state.scanned) ScannedLine()
    state.contexts.forEachIndexed { index, context -> ContextChoice(context, index, context.name in state.selected, onIntent) }
    // Start over goes below Review when the two do not fit, instead of breaking its label.
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        PrimaryButton(
            onClick = { onIntent(AddClusterIntent.Continue) },
            enabled = state.canContinue,
            modifier = Modifier.focusPlace(AddClusterTags.REVIEW),
        ) { Text(stringResource(Res.string.add_review)) }
        TextAction(stringResource(Res.string.add_start_over), onClick = { onIntent(AddClusterIntent.StartOver) })
    }
}

/** After a scan the QR code is still on a screen, and it is the key: the one thing to do now is to close it. */
@Composable
private fun ScannedLine() {
    val colors = PoctosTheme.colors
    Surface(
        shape = MaterialTheme.shapes.small,
        color = colors.raised,
        contentColor = colors.text,
        border = BorderStroke(1.dp, colors.text),
        modifier = Modifier.fillMaxWidth().testTag(AddClusterTags.SCANNED),
    ) {
        Row(
            Modifier.padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(PoctosIcons.QrCode, contentDescription = null, tint = colors.text, modifier = Modifier.size(20.dp.scaledLikeText()))
            Text(stringResource(Res.string.add_scanned), style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun ContextChoice(context: ContextPreview, index: Int, selected: Boolean, onIntent: (AddClusterIntent) -> Unit) {
    val colors = PoctosTheme.colors
    val enabled = context.importable
    // Said in words: of a box that is not ticked TalkBack says nothing by itself.
    val ticked = stringResource(if (selected) Res.string.add_context_ticked else Res.string.add_context_not_ticked)
    // A container, not a control: it holds the checkbox, the name and the context's lines, like a card.
    Surface(
        shape = PoctosShapes.container,
        color = if (selected) colors.selected else Color.Transparent,
        contentColor = colors.text,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.accent else colors.outline),
        modifier = Modifier
            .fillMaxWidth()
            // By its number: the name is in no saved state before it is imported.
            .focusPlace(AddClusterTags.context(context.name), key = "add-context-$index")
            .focusRing(colors.accent, PoctosShapes.container)
            .toggleable(selected, enabled = enabled, role = Role.Checkbox) { onIntent(AddClusterIntent.Toggle(context.name)) }
            .semantics { stateDescription = ticked },
    ) {
        Row(Modifier.padding(end = 12.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.Top) {
            Checkbox(
                checked = selected,
                onCheckedChange = null,
                enabled = enabled,
                colors = CheckboxDefaults.colors(checkedColor = colors.accent, checkmarkColor = colors.onAccent),
                modifier = Modifier.padding(start = 4.dp).size(Dimensions.MinTouchTarget),
            )
            Column(Modifier.weight(1f).padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                UntrustedText(
                    context.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (enabled) colors.text else colors.textMuted,
                    // Whole, up to the length every name has: this is where one is told from another.
                    maxLines = Int.MAX_VALUE,
                )
                if (context.certificate != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RoleMarker(context.roles.advice)
                        Text(roleAdviceText(context.roles.advice), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (context.endpoints.isNotEmpty()) {
                    UntrustedText(
                        context.endpoints.joinToString(", "),
                        style = PoctosTheme.type.monoSmall,
                        color = colors.textMuted,
                        maxLines = detailLines(),
                    )
                }
                context.issues.forEach { IssueLine(it, context) }
            }
        }
    }
}

@Composable
private fun IssueLine(issue: ImportIssue, context: ContextPreview) {
    val state = if (issue.blocks) HealthState.FAILED else HealthState.WARNING
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StatusGlyph(state, Modifier.padding(top = 2.dp), size = 14.dp.scaledLikeText())
        WholeUntrustedText(issueText(issue, context.badEntries), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ColumnScope.ReviewStep(state: AddClusterState, onIntent: (AddClusterIntent) -> Unit) {
    val colors = PoctosTheme.colors
    val body = @Composable {
        Text(stringResource(Res.string.add_review_body), style = MaterialTheme.typography.bodyMedium, color = colors.textMuted)
    }
    // In a short window the fingerprint itself comes first: the sentence would take the room it needs.
    val short = LocalShortWindow.current
    if (!short) body()
    state.chosen.forEach { ReviewCard(it) }
    if (short) body()
    val count = state.chosen.size
    PrimaryButton(
        onClick = { onIntent(AddClusterIntent.Import) },
        enabled = !state.importing,
        busy = state.importing,
        modifier = Modifier.fillMaxWidth().focusPlace(AddClusterTags.IMPORT).focusBackAfter(state.importing),
    ) { ButtonProgress(state.importing) { Text(pluralStringResource(Res.plurals.add_import, count, count)) } }
}

@Composable
private fun ReviewCard(context: ContextPreview) {
    val colors = PoctosTheme.colors
    val certificate = context.certificate
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = colors.surface,
        contentColor = colors.text,
        border = BorderStroke(1.dp, colors.line),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            UntrustedText(context.name, style = MaterialTheme.typography.titleMedium, maxLines = NAME_LINES)
            // First: it is what the user is asked to compare, and it must be in sight when the step opens.
            context.caFingerprint?.let { fingerprint ->
                Field(stringResource(Res.string.add_field_ca)) { Fingerprint(fingerprint.display) }
            }
            RoleAdvice(context)
            Field(stringResource(Res.string.add_field_roles)) {
                Text(roleNamesText(context.roles.names).ifEmpty { "–" }, style = PoctosTheme.type.mono)
            }
            Field(stringResource(Res.string.add_field_endpoints)) {
                // Whole at every size: the endpoint is what the user compares before trusting the key.
                context.endpoints.forEach { endpoint ->
                    WholeUntrustedText(endpoint, style = PoctosTheme.type.mono)
                    EndpointAddress.parse(endpoint)?.takeIf { it.writtenAsUrl }?.let { DialledAddress(it) }
                }
            }
            Field(stringResource(Res.string.add_field_nodes)) {
                if (context.nodes.isEmpty()) {
                    Text(
                        stringResource(Res.string.add_field_nodes_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textMuted,
                    )
                }
                context.nodes.forEach { WholeUntrustedText(it, style = PoctosTheme.type.mono) }
            }
            if (certificate != null) {
                certificate.commonName?.let { name ->
                    Field(stringResource(Res.string.add_field_subject)) { WholeUntrustedText("CN=$name", style = PoctosTheme.type.mono) }
                }
                certificate.notAfter?.let { notAfter ->
                    Field(stringResource(Res.string.add_field_valid)) {
                        Text(notAfter.toString().take(16).replace('T', ' ') + " UTC", style = PoctosTheme.type.mono)
                    }
                }
                Field(stringResource(Res.string.add_field_key)) { Text(keyName(certificate.keyAlgorithm), style = PoctosTheme.type.mono) }
            }
            context.issues.forEach { IssueLine(it, context) }
        }
    }
}

/**
 * Where an endpoint written as a URL goes: its port, or 443 when it names none, as `talosctl` dials it,
 * not apid's 50000. Said under the endpoint, so the review hides no port.
 */
@Composable
private fun DialledAddress(address: EndpointAddress) {
    val text = if (address.port == EndpointAddress.URL_PORT) {
        stringResource(Res.string.add_endpoint_dialled_https, address.toString())
    } else {
        stringResource(Res.string.add_endpoint_dialled, address.toString())
    }
    // Whole: the port is the point of it.
    WholeUntrustedText(
        text,
        Modifier.testTag(AddClusterTags.DIALLED),
        style = MaterialTheme.typography.bodySmall,
        color = PoctosTheme.colors.textMuted,
    )
}

@Composable
private fun RoleAdvice(context: ContextPreview) {
    val colors = PoctosTheme.colors
    val roles = roleNamesText(context.roles.names)
    val writes = MachineActionKind.entries.any(context.roles::allows)
    val (state, text) = when (context.roles.advice) {
        RoleAdvice.READ_ONLY -> HealthState.HEALTHY to stringResource(Res.string.add_advice_reader)
        // Only a role that may reboot or shut down is told about poctos's own writes.
        RoleAdvice.MORE_THAN_READ ->
            HealthState.WARNING to stringResource(if (writes) Res.string.add_advice_more else Res.string.add_advice_more_unused, roles)
        RoleAdvice.UNKNOWN_ROLE ->
            HealthState.WARNING to stringResource(Res.string.add_advice_unknown, roleNamesText(context.roles.unknown))
        RoleAdvice.ADMIN ->
            HealthState.WARNING to stringResource(if (writes) Res.string.add_advice_admin else Res.string.add_advice_admin_unused, roles)
        RoleAdvice.NO_ROLE -> HealthState.FAILED to stringResource(Res.string.add_advice_none)
    }
    // A role that only writes, as os:meta:writer, warns and still shows nothing: both are said before the import.
    val blind = !context.roles.mayRead && (context.roles.advice == RoleAdvice.MORE_THAN_READ || context.roles.advice == RoleAdvice.ADMIN)
    val tint = colors.status(state)
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (state == HealthState.HEALTHY) Color.Transparent else colors.raised,
        contentColor = colors.text,
        border = if (state == HealthState.HEALTHY) null else BorderStroke(1.dp, tint),
    ) {
        Row(
            Modifier.padding(if (state == HealthState.HEALTHY) 0.dp else 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            StatusGlyph(state, Modifier.padding(top = 2.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text, style = MaterialTheme.typography.bodyMedium)
                if (blind) Text(stringResource(Res.string.add_advice_no_reads), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Field(label: String, content: @Composable ColumnScope.() -> Unit) {
    // One stop for a screen reader: "Roles, os:reader".
    Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = PoctosTheme.colors.textMuted)
        content()
    }
}

private fun keyName(algorithm: KeyAlgorithm): String = when (algorithm) {
    KeyAlgorithm.ED25519 -> "Ed25519"
    KeyAlgorithm.ECDSA -> "ECDSA"
    KeyAlgorithm.RSA -> "RSA"
    KeyAlgorithm.UNKNOWN -> "–"
}

/** One sentence per issue. [badEntries] are the talosconfig's text and stand last, so a long one is cut and not the advice. */
@Composable
internal fun issueText(issue: ImportIssue, badEntries: List<String>): String = stringResource(
    when (issue) {
        ImportIssue.NO_ENDPOINTS -> Res.string.issue_no_endpoints
        ImportIssue.BAD_ENDPOINT -> Res.string.issue_bad_endpoint
        ImportIssue.NO_CA -> Res.string.issue_no_ca
        ImportIssue.BAD_CA -> Res.string.issue_bad_ca
        ImportIssue.NO_CERTIFICATE -> Res.string.issue_no_certificate
        ImportIssue.BAD_CERTIFICATE -> Res.string.issue_bad_certificate
        ImportIssue.NO_KEY -> Res.string.issue_no_key
        ImportIssue.BAD_ROLE_NAME -> Res.string.issue_bad_role_name
        ImportIssue.UNSUPPORTED_KEY -> Res.string.issue_unsupported_key
        ImportIssue.KEY_MISMATCH -> Res.string.issue_key_mismatch
        ImportIssue.NOT_ISSUED_BY_CA -> Res.string.issue_not_issued_by_ca
        ImportIssue.CERTIFICATE_EXPIRED -> Res.string.issue_expired
        ImportIssue.CERTIFICATE_NOT_YET_VALID -> Res.string.issue_not_yet_valid
        ImportIssue.ALREADY_IMPORTED -> Res.string.issue_already_imported
        ImportIssue.SIGNS_IN_THROUGH_OMNI -> Res.string.issue_signs_in_through_omni
        ImportIssue.ROUTES_THROUGH_OMNI -> Res.string.issue_routes_through_omni
        ImportIssue.UNSUPPORTED_SIGN_IN -> Res.string.issue_unsupported_sign_in
    },
    badEntries.joinToString(", ") { "“$it”" },
)

/**
 * The CA fingerprint as one text, so selecting and copying it gives the fingerprint exactly. Two halves of eight groups
 * side by side where they fit, a wider space between them; else one half per line, then a quarter, then a pair, never
 * a group split. The text is set exactly as wide as the line that fits, so the wrap falls between groups by itself and
 * no line break enters the text.
 */
@Composable
private fun Fingerprint(display: String) {
    val style = PoctosTheme.type.fingerprint
    val groups = remember(display) { display.split(' ') }
    val half = (groups.size + 1) / 2
    val text = remember(display) {
        buildAnnotatedString {
            append(display)
            val middle = groups.take(half).sumOf { it.length + 1 } - 1
            if (middle in display.indices) addStyle(SpanStyle(letterSpacing = FINGERPRINT_HALF_GAP), middle, middle + 1)
        }
    }
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val available = constraints.maxWidth
        val lineWidth = remember(text, style, available, measurer) {
            generateSequence(groups.size) { if (it > 1) (it + 1) / 2 else null }
                .map { count -> text.subSequence(0, groups.take(count).sumOf { it.length + 1 } - 1) }
                .map { line -> measurer.measure(line, style, softWrap = false).size.width + 1 }
                .firstOrNull { it <= available }
                ?: available
        }
        SelectionContainer(Modifier.focusRing(PoctosTheme.colors.accent, PoctosShapes.control)) {
            Text(text, style = style, modifier = Modifier.width(with(LocalDensity.current) { lineWidth.toDp() }))
        }
    }
}

/** The space between the two halves, wider than between groups, so the halves read apart on one line. */
private val FINGERPRINT_HALF_GAP = 0.9.em
