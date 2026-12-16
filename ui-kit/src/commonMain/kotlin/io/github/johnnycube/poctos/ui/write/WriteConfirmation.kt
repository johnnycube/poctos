package io.github.johnnycube.poctos.ui.write

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.WriteFriction
import io.github.johnnycube.poctos.ui.chips.DestructiveButton
import io.github.johnnycube.poctos.ui.chips.TextAction
import io.github.johnnycube.poctos.ui.input.PrivateKeyboard
import io.github.johnnycube.poctos.ui.overlay.LocalSheetRoom
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.write_type_hostname
import io.github.johnnycube.poctos.ui.resources.write_type_label
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

/**
 * The last step of a write's sheet, and the only code that makes a [Confirmation]: from the hostname the user typed.
 * The compiler keeps the makers to `ui-kit`, whose build file alone opts in to the constructors, and
 * `WriteGateArchitectureTest` keeps them to this file (P2-30). The screen above it says what happens; this part asks
 * for the act. [action] labels the button with the outcome ("Reboot talos-worker-2"), never "OK", and [cancel] the way
 * out ("Keep running").
 *
 * The typed field takes the exact text only, so a hostname that differs by case or a trailing space does not confirm,
 * and nothing is filled in for the user. [acknowledgedUnknown] is the attempt of a previous write whose outcome is
 * unknown, which the sheet named above: the confirmation carries it, and a write after an unknown one is sent only
 * with it.
 *
 * [typed] is what the field starts with, and [onTyped] hears every change: the caller keeps the text with its sheet,
 * so a rotation does not lose it and the end of the sheet or of the process does.
 */
@Composable
fun WriteConfirmation(
    friction: WriteFriction,
    action: String,
    cancel: String,
    onConfirm: (Confirmation) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    acknowledgedUnknown: String? = null,
    typed: String = "",
    onTyped: (String) -> Unit = {},
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (friction) {
            is WriteFriction.TypedHostname -> {
                // Never in saved state: after the process died the name would stand there again, and the button be ready.
                // A sheet for the other action asks for the same name: it starts over.
                var text by remember(friction.hostname, action) { mutableStateOf(typed) }
                var typing by remember { mutableStateOf(false) }
                var nameHeight by remember { mutableIntStateOf(0) }
                var lineHeight by remember { mutableIntStateOf(0) }
                val room = LocalSheetRoom.current
                val density = LocalDensity.current
                Text(stringResource(Res.string.write_type_hostname), style = MaterialTheme.typography.bodyMedium)
                UntrustedText(
                    friction.hostname,
                    style = PoctosTheme.type.code,
                    maxLength = 253,
                    maxLines = 2,
                    allowLineBreaks = false,
                    modifier = Modifier.onSizeChanged { nameHeight = it.height },
                )
                val inView = remember { BringIntoViewRequester() }
                // The name and what is typed are compared: with the keyboard open both are in view, and the button.
                LaunchedEffect(typing, room, nameHeight) {
                    if (!typing || !room.low) return@LaunchedEffect
                    // After the field brought itself into view, which would leave the name above the edge.
                    withFrameNanos {}
                    withFrameNanos {}
                    inView.bringIntoView(Rect(0f, -(nameHeight + with(density) { Gap.toPx() }), 1f, lineHeight.toFloat()))
                }
                FieldAndButtons(
                    modifier = Modifier.bringIntoViewRequester(inView).onFocusChanged { typing = it.hasFocus },
                    onLineHeight = { lineHeight = it },
                    cancel = { TextAction(cancel, onClick = onCancel) },
                    confirm = {
                        DestructiveButton(
                            onClick = { onConfirm(Confirmation.Typed(text, acknowledgedUnknown)) },
                            // A machine without a name is confirmed by nothing, not by typing nothing.
                            enabled = friction.hostname.isNotBlank() && text == friction.hostname,
                        ) { ActionLabel(action) }
                    },
                ) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = {
                            text = it
                            onTyped(it)
                        },
                        label = { Text(stringResource(Res.string.write_type_label)) },
                        singleLine = true,
                        textStyle = PoctosTheme.type.code,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Ascii,
                        ),
                        modifier = Modifier.fillMaxWidth().testTag(TYPED_FIELD_TAG),
                    )
                }
            }
        }
    }
}

/** The action names a hostname from the cluster: drawn, and spoken, as untrusted text. */
@Composable
private fun ActionLabel(action: String) {
    UntrustedText(action, maxLength = MAX_ACTION_LABEL, maxLines = 2)
}

/**
 * The typed field with its two buttons. Above each other, the buttons at the end of the line and below each other where
 * they do not fit one. Where an on-screen keyboard leaves little height, on a phone held sideways ([LocalSheetRoom]), the
 * button that confirms stands beside the field and the way out below.
 *
 * One layout for both, not two: the keyboard changes the room while the user types, and a field that moved into another
 * place of the composition would lose the focus and close the keyboard again. [onLineHeight]: the height of the field
 * and its button beside each other.
 */
@Composable
private fun FieldAndButtons(
    cancel: @Composable () -> Unit,
    confirm: @Composable () -> Unit,
    onLineHeight: (Int) -> Unit,
    modifier: Modifier = Modifier,
    field: @Composable () -> Unit,
) {
    val low = LocalSheetRoom.current.low
    Layout(
        content = {
            // The keyboard is asked not to learn the machine's name (as pock8s's typed confirmations).
            Box(propagateMinConstraints = true) { PrivateKeyboard(field) }
            Box { cancel() }
            Box { confirm() }
        },
        modifier = modifier.fillMaxWidth(),
    ) { (fieldPart, cancelPart, confirmPart), constraints ->
        val gap = Gap.roundToPx()
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val out = cancelPart.measure(loose)
        if (low) {
            // The button names the machine and wraps: it leaves the field at least half.
            val act = confirmPart.measure(loose.copy(maxWidth = (width - gap) / 2))
            val typed = fieldPart.measure(loose.copy(minWidth = width - gap - act.width, maxWidth = width - gap - act.width))
            val line = maxOf(typed.height, act.height)
            onLineHeight(line)
            layout(width, line + gap + out.height) {
                typed.placeRelative(0, (line - typed.height) / 2)
                out.placeRelative(width - out.width, line + gap)
                act.placeRelative(width - act.width, (line - act.height) / 2)
            }
        } else {
            val typed = fieldPart.measure(loose.copy(minWidth = width))
            val act = confirmPart.measure(loose)
            val oneLine = out.width + gap + act.width <= width
            val top = typed.height + gap
            val line = maxOf(out.height, act.height)
            layout(width, top + if (oneLine) line else out.height + gap + act.height) {
                typed.placeRelative(0, 0)
                if (oneLine) {
                    val centre = Alignment.CenterVertically
                    out.placeRelative(width - act.width - gap - out.width, top + centre.align(out.height, line))
                    act.placeRelative(width - act.width, top + centre.align(act.height, line))
                } else {
                    out.placeRelative(width - out.width, top)
                    act.placeRelative(width - act.width, top + out.height + gap)
                }
            }
        }
    }
}

private val Gap = 8.dp

/** A button's label stays a label: an action and a hostname, with the count of what was cut beyond this. */
private const val MAX_ACTION_LABEL = 72

/** The hostname field, for tests that type into it. */
const val TYPED_FIELD_TAG: String = "write-typed-hostname"
