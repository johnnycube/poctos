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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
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
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.write_type_hostname
import io.github.johnnycube.poctos.ui.resources.write_type_label
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

/**
 * The last step of a write's sheet, and the only code that makes a [Confirmation] (`WriteGateArchitectureTest`): from
 * the button the user held for a second, or from the hostname the user typed. The screen above it says what happens;
 * this part asks for the act. [action] labels the button with the outcome ("Reboot talos-worker-2"), never "OK", and
 * [cancel] the way out ("Keep running").
 *
 * The typed field takes the exact text only, so a hostname that differs by case or a trailing space does not confirm,
 * and nothing is filled in for the user. [ready] is false while the sheet still misses something, an upgrade's image.
 * [acknowledgedUnknown] is the attempt of a previous write whose outcome is unknown, which the sheet named above: the
 * confirmation carries it, and a write after an unknown one is sent only with it.
 */
@Composable
fun WriteConfirmation(
    friction: WriteFriction,
    action: String,
    cancel: String,
    onConfirm: (Confirmation) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    ready: Boolean = true,
    acknowledgedUnknown: String? = null,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (friction) {
            WriteFriction.Hold -> Buttons(cancel, onCancel) {
                if (ready) {
                    HoldToConfirmButton(action, onConfirmed = { onConfirm(Confirmation.Held(acknowledgedUnknown)) })
                } else {
                    DestructiveButton(onClick = {}, enabled = false) { ActionLabel(action) }
                }
            }
            is WriteFriction.TypedHostname -> {
                var typed by rememberSaveable(friction.hostname) { mutableStateOf("") }
                Text(stringResource(Res.string.write_type_hostname), style = MaterialTheme.typography.bodyMedium)
                UntrustedText(friction.hostname, style = PoctosTheme.type.code, maxLength = 253, maxLines = 2, allowLineBreaks = false)
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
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
                Buttons(cancel, onCancel) {
                    DestructiveButton(
                        onClick = { onConfirm(Confirmation.Typed(typed, acknowledgedUnknown)) },
                        // A machine without a name is confirmed by nothing, not by typing nothing.
                        enabled = ready && friction.hostname.isNotBlank() && typed == friction.hostname,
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
