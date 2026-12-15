package io.github.johnnycube.poctos.ui.write

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.WriteFriction
import io.github.johnnycube.poctos.ui.chips.DestructiveButton
import io.github.johnnycube.poctos.ui.chips.TextAction
import io.github.johnnycube.poctos.ui.input.PrivateKeyboard
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.write_type_hostname
import io.github.johnnycube.poctos.ui.resources.write_type_label
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

/**
 * The last step of a write's sheet, and the only code that makes a [Confirmation]: from the button the user held for a
 * second and let go, or from the hostname the user typed. The compiler keeps the makers to `ui-kit`, whose build file alone opts in
 * to the constructors, and `WriteGateArchitectureTest` keeps them to this file (P2-30). The screen above it says what happens;
 * this part asks for the act. [action] labels the button with the outcome ("Reboot talos-worker-2"), never "OK", and
 * [cancel] the way out ("Keep running").
 *
 * The typed field takes the exact text only, so a hostname that differs by case or a trailing space does not confirm,
 * and nothing is filled in for the user. [acknowledgedUnknown] is the attempt of a previous write whose outcome is unknown, which the sheet named above: the
 * confirmation carries it, and a write after an unknown one is sent only with it.
 *
 * [typed] is what the field starts with, and [onTyped] hears every change: the caller keeps the text with its sheet, so a
 * rotation does not lose it and the end of the sheet or of the process does.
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
            WriteFriction.Hold -> Buttons(cancel, onCancel) {
                // Another attempt to acknowledge is another question: a hold that began before it does not answer it.
                key(acknowledgedUnknown) {
                    HoldToConfirmButton(action, onConfirmed = { onConfirm(Confirmation.Held(acknowledgedUnknown)) })
                }
            }
            is WriteFriction.TypedHostname -> {
                // Never in saved state: after the process died the name would stand there again, and the button be ready.
                var text by remember(friction.hostname) { mutableStateOf(typed) }
                Text(stringResource(Res.string.write_type_hostname), style = MaterialTheme.typography.bodyMedium)
                UntrustedText(friction.hostname, style = PoctosTheme.type.code, maxLength = 253, maxLines = 2, allowLineBreaks = false)
                // The keyboard is asked not to learn the machine's name (as pock8s's typed confirmations).
                PrivateKeyboard {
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
                Buttons(cancel, onCancel) {
                    DestructiveButton(
                        onClick = { onConfirm(Confirmation.Typed(text, acknowledgedUnknown)) },
                        // A machine without a name is confirmed by nothing, not by typing nothing.
                        enabled = friction.hostname.isNotBlank() && text == friction.hostname,
                    ) { ActionLabel(action) }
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

@Composable
private fun Buttons(cancel: String, onCancel: () -> Unit, confirm: @Composable () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        TextAction(cancel, onClick = onCancel)
        confirm()
    }
}

/** The hostname field, for tests that type into it. */
const val TYPED_FIELD_TAG: String = "write-typed-hostname"
