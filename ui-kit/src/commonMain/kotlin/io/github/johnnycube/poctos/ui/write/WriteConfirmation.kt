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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.ShownWrite
import io.github.johnnycube.poctos.domain.write.TypedText
import io.github.johnnycube.poctos.domain.write.WriteFriction
import io.github.johnnycube.poctos.ui.chips.AnswerColumns
import io.github.johnnycube.poctos.ui.chips.AnswerGap
import io.github.johnnycube.poctos.ui.chips.DestructiveButton
import io.github.johnnycube.poctos.ui.chips.TextAction
import io.github.johnnycube.poctos.ui.input.PrivateKeyboard
import io.github.johnnycube.poctos.ui.input.cursorAtEnd
import io.github.johnnycube.poctos.ui.input.cursorSaver
import io.github.johnnycube.poctos.ui.keys.keepsFocusInSheet
import io.github.johnnycube.poctos.ui.overlay.LocalSheetRoom
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.write_reboot_named
import io.github.johnnycube.poctos.ui.resources.write_shutdown_named
import io.github.johnnycube.poctos.ui.resources.write_type_hostname
import io.github.johnnycube.poctos.ui.resources.write_type_label
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

/**
 * The last step of a write's sheet, and the only code that makes a [Confirmation]: from the hostname the user typed.
 * The compiler keeps the makers to `ui-kit`, whose build file alone opts in to the constructors, and the domain, and
 * `WriteGateArchitectureTest` pins the one button that makes one and the one field that fills [typed], each by its line.
 * The screen above it says what happens; this part asks for the act. The button names the outcome ("Reboot talos-worker-2"),
 * never "OK", and [cancel] the way out ("Keep running").
 *
 * Everything comes from the one [plan]: what the button says, the name to type, and what the confirmation carries, the write it
 * was given for and the attempt of a previous write whose outcome is unknown, which the sheet named above. So what the user read
 * on the button is what the write window compares with the write.
 *
 * The typed field takes the exact text only, so a hostname that differs by case or a trailing space does not confirm,
 * and nothing is filled in for the user: [typed] holds what was typed into this field for this plan, and only this field
 * fills it. The caller keeps it with its sheet, so a rotation does not lose the text and the end of the sheet or of the
 * process does.
 */
@Composable
fun WriteConfirmation(
    plan: WritePlan.Ready,
    typed: TypedText,
    cancel: String,
    onConfirm: (Confirmation) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Another sheet starts over with a field of its own: for the other action on the same machine, and for the same write again.
    key(typed, ThisSheet(plan.shown)) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(NameGap)) {
            when (val friction = plan.friction) {
                is WriteFriction.TypedHostname -> {
                    // Never in saved state: after the process died the name would stand there again, and the button be ready. Only
                    // the cursor is, so the typing goes on where it was after a turn.
                    var field by rememberSaveable(stateSaver = cursorSaver(typed.of(plan.shown))) {
                        mutableStateOf(cursorAtEnd(typed.of(plan.shown)))
                    }
                    val text = field.text
                    var typing by remember { mutableStateOf(false) }
                    var nameHeight by remember { mutableIntStateOf(0) }
                    var answerHeight by remember { mutableIntStateOf(0) }
                    val room = LocalSheetRoom.current
                    val density = LocalDensity.current
                    Text(stringResource(Res.string.write_type_hostname), style = MaterialTheme.typography.bodyMedium)
                    UntrustedText(
                        friction.hostname,
                        style = PoctosTheme.type.code,
                        maxLength = 253,
                        // Whole at any font size: it is compared letter by letter, and the end is often what differs.
                        maxLines = Int.MAX_VALUE,
                        overflow = TextOverflow.Clip,
                        allowLineBreaks = false,
                        modifier = Modifier.onSizeChanged { nameHeight = it.height },
                    )
                    val inView = remember { BringIntoViewRequester() }
                    // The name and what is typed are compared: with the keyboard open both are in view, and the button; where
                    // that is more than there is room for, the field and the button.
                    LaunchedEffect(typing, room, nameHeight, answerHeight) {
                        if (!typing) return@LaunchedEffect
                        // After the field brought itself into view, which would leave the name above the edge.
                        withFrameNanos {}
                        withFrameNanos {}
                        val name = nameHeight + with(density) { NameGap.toPx() }
                        val above = if (name + answerHeight <= with(density) { room.height.toPx() }) name else 0f
                        inView.bringIntoView(Rect(0f, -above, 1f, answerHeight.toFloat()))
                    }
                    FieldAndButtons(
                        modifier = Modifier.bringIntoViewRequester(inView).onFocusChanged { typing = it.hasFocus },
                        onAnswerHeight = { answerHeight = it },
                        fieldNeeds = fieldWidthFor(friction.hostname),
                        cancel = { TextAction(cancel, onClick = onCancel) },
                        confirm = {
                            DestructiveButton(
                                onClick = { onConfirm(Confirmation.Typed(text, plan.shown, plan.previousUnknown?.attempt)) },
                                // A machine without a name is confirmed by nothing, not by typing nothing.
                                enabled = friction.hostname.isNotBlank() && text == friction.hostname,
                            ) { ActionLabel(actionNamed(plan)) }
                        },
                    ) {
                        OutlinedTextField(
                            value = field,
                            onValueChange = {
                                field = it
                                typed.type(plan.shown, it.text)
                            },
                            label = { Text(stringResource(Res.string.write_type_label)) },
                            singleLine = true,
                            textStyle = PoctosTheme.type.code,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.None,
                                autoCorrectEnabled = false,
                                keyboardType = KeyboardType.Ascii,
                            ),
                            modifier = Modifier.fillMaxWidth().testTag(TYPED_FIELD_TAG).keepsFocusInSheet(),
                        )
                    }
                }
            }
        }
    }
}

/** A sheet by its very [shown], as [TypedText] tells sheets apart: two for the same write are equal, but not the same. */
private class ThisSheet(private val shown: ShownWrite) {
    override fun equals(other: Any?): Boolean = other is ThisSheet && other.shown === shown

    override fun hashCode(): Int = shown.hashCode()
}

@Composable
private fun actionNamed(plan: WritePlan.Ready): String = stringResource(
    when (plan.action) {
        MachineActionKind.REBOOT -> Res.string.write_reboot_named
        MachineActionKind.SHUTDOWN -> Res.string.write_shutdown_named
    },
    plan.target.hostname,
)

/** The action names a hostname from the cluster: drawn, and spoken, as untrusted text. */
@Composable
private fun ActionLabel(action: String) {
    UntrustedText(action, maxLength = MAX_ACTION_LABEL, maxLines = MAX_ACTION_LINES)
}

/**
 * The typed field with its two buttons below it, which keep their columns at every height ([AnswerColumns]). Where an
 * on-screen keyboard leaves little height, on a phone held sideways ([LocalSheetRoom]), the button that confirms stands
 * beside the field, still in its column, and the way out below: but only if the button then shows its whole label and the
 * field at least [fieldNeeds].
 *
 * One layout for all, not two: the keyboard changes the room while the user types, and a field that moved into another
 * place of the composition would lose the focus and close the keyboard again. [onAnswerHeight]: the height down to the
 * end of the button that confirms.
 */
@Composable
private fun FieldAndButtons(
    cancel: @Composable () -> Unit,
    confirm: @Composable () -> Unit,
    fieldNeeds: Dp,
    onAnswerHeight: (Int) -> Unit,
    modifier: Modifier = Modifier,
    field: @Composable () -> Unit,
) {
    val low = LocalSheetRoom.current.low
    Layout(
        content = {
            // The keyboard is asked not to learn the machine's name (as pock8s's typed confirmations).
            Box(propagateMinConstraints = true) { PrivateKeyboard(field) }
            Box(propagateMinConstraints = true) { cancel() }
            Box(propagateMinConstraints = true) { confirm() }
        },
        modifier = modifier.fillMaxWidth(),
    ) { (fieldPart, outPart, actPart), constraints ->
        val gap = AnswerGap.roundToPx()
        val width = constraints.maxWidth
        val columns = AnswerColumns.of(width, gap, outPart, actPart)
        val out = outPart.measure(Constraints.fixedWidth(columns.out))
        // Never wider than its column: the way out below stands beside it.
        val besideWidth = (width - gap - fieldNeeds.roundToPx()).coerceAtMost(columns.act)
        if (low && besideWidth >= actPart.minIntrinsicWidth(Constraints.Infinity)) {
            val act = actPart.measure(Constraints.fixedWidth(besideWidth))
            val typed = fieldPart.measure(Constraints.fixedWidth(width - gap - besideWidth))
            val line = maxOf(typed.height, act.height)
            onAnswerHeight(line)
            layout(width, line + gap + out.height) {
                typed.placeRelative(0, (line - typed.height) / 2)
                out.placeRelative(columns.outX, line + gap)
                act.placeRelative(width - act.width, (line - act.height) / 2)
            }
        } else {
            val act = actPart.measure(Constraints.fixedWidth(columns.act))
            val typed = fieldPart.measure(Constraints.fixedWidth(width))
            val top = typed.height + gap
            val line = maxOf(out.height, act.height)
            onAnswerHeight(top + line)
            layout(width, top + line) {
                typed.placeRelative(0, 0)
                out.placeRelative(columns.outX, top + (line - out.height) / 2)
                act.placeRelative(columns.actX, top + (line - act.height) / 2)
            }
        }
    }
}

/**
 * The width in which the field shows the name that is typed, or the end of a long one: the mono face is 0.6 em wide, and the
 * field has 16 dp at each side.
 */
@Composable
private fun fieldWidthFor(hostname: String): Dp = with(LocalDensity.current) {
    PoctosTheme.type.code.fontSize.toDp() * 0.6f * hostname.length.coerceIn(8, 16) + 36.dp
}

private val NameGap = 8.dp

/** An action and a hostname of Talos's 63 characters, with the count of what was cut beyond this. */
private const val MAX_ACTION_LABEL = 80

/**
 * A line for every letter, so that the whole name is there however narrow the button and large the font: it says which
 * machine, and an ellipsis would hide the part that differs.
 */
private const val MAX_ACTION_LINES = MAX_ACTION_LABEL

/** The hostname field, for tests that type into it. */
const val TYPED_FIELD_TAG: String = "write-typed-hostname"
