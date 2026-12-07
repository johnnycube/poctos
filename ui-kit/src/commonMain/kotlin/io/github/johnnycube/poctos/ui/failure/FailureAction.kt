package io.github.johnnycube.poctos.ui.failure

import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.ui.activity.ButtonProgress
import io.github.johnnycube.poctos.ui.activity.keptWhileBusy
import io.github.johnnycube.poctos.ui.activity.outlineKeptWhileBusy
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.failure_action_grant_access
import io.github.johnnycube.poctos.ui.resources.failure_action_open_settings
import io.github.johnnycube.poctos.ui.resources.failure_action_retry
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import org.jetbrains.compose.resources.stringResource

/**
 * The button under a failure: local network access when only the user can resolve it, because a retry would fail the
 * same way, else a retry. The same words on every screen.
 *
 * Only the retry waits in place: while it runs ([retrying], from `rememberRetryHold`) it keeps its size and shows its
 * progress inside. "Grant access" shows the system dialog in place, or "Open settings" once Android no longer shows it;
 * the screen reconnects by itself afterwards (`RequestLocalNetworkAccess`).
 */
@Composable
fun FailureAction(
    failure: TalosFailure,
    onRetry: () -> Unit,
    onResolve: () -> Unit,
    modifier: Modifier = Modifier,
    retrying: Boolean = false,
) {
    if (failure is TalosFailure.LocalNetworkDenied) {
        // The one filled button: the explanation above it is the rationale, the tap shows the system dialog.
        Button(shape = PoctosShapes.control, onClick = onResolve, modifier = modifier) {
            val blocked = failure.permission == LocalNetworkPermission.DENIED_PERMANENTLY
            Text(stringResource(if (blocked) Res.string.failure_action_open_settings else Res.string.failure_action_grant_access))
        }
        return
    }
    OutlinedButton(
        shape = PoctosShapes.control,
        onClick = onRetry,
        modifier = modifier,
        enabled = !retrying,
        colors = ButtonDefaults.outlinedButtonColors().keptWhileBusy(retrying),
        border = outlineKeptWhileBusy(enabled = true, busy = retrying),
    ) { ButtonProgress(retrying) { Text(stringResource(Res.string.failure_action_retry)) } }
}
