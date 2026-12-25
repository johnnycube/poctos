package io.github.johnnycube.poctos.ui.failure

import androidx.compose.runtime.Composable
import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.ui.resources.Res
import io.github.johnnycube.poctos.ui.resources.failure_auth_cancelled
import io.github.johnnycube.poctos.ui.resources.failure_client_key
import io.github.johnnycube.poctos.ui.resources.failure_invalid_endpoint
import io.github.johnnycube.poctos.ui.resources.failure_invalid_talosconfig
import io.github.johnnycube.poctos.ui.resources.failure_keystore
import io.github.johnnycube.poctos.ui.resources.failure_local_network
import io.github.johnnycube.poctos.ui.resources.failure_local_network_blocked
import io.github.johnnycube.poctos.ui.resources.failure_local_network_denied
import io.github.johnnycube.poctos.ui.resources.failure_name_mismatch
import io.github.johnnycube.poctos.ui.resources.failure_name_mismatch_no_names
import io.github.johnnycube.poctos.ui.resources.failure_no_node_answered
import io.github.johnnycube.poctos.ui.resources.failure_no_screen_lock
import io.github.johnnycube.poctos.ui.resources.failure_not_found
import io.github.johnnycube.poctos.ui.resources.failure_permission_denied
import io.github.johnnycube.poctos.ui.resources.failure_prompt_closed
import io.github.johnnycube.poctos.ui.resources.failure_protocol
import io.github.johnnycube.poctos.ui.resources.failure_reset_incomplete
import io.github.johnnycube.poctos.ui.resources.failure_server
import io.github.johnnycube.poctos.ui.resources.failure_software_keys
import io.github.johnnycube.poctos.ui.resources.failure_timeout
import io.github.johnnycube.poctos.ui.resources.failure_timeout_advice
import io.github.johnnycube.poctos.ui.resources.failure_timeout_short
import io.github.johnnycube.poctos.ui.resources.failure_tls_version
import io.github.johnnycube.poctos.ui.resources.failure_too_many_tries
import io.github.johnnycube.poctos.ui.resources.failure_unaskable
import io.github.johnnycube.poctos.ui.resources.failure_unaskable_advice
import io.github.johnnycube.poctos.ui.resources.failure_unauthenticated
import io.github.johnnycube.poctos.ui.resources.failure_unauthenticated_advice
import io.github.johnnycube.poctos.ui.resources.failure_unexpected
import io.github.johnnycube.poctos.ui.resources.failure_unknown_cluster
import io.github.johnnycube.poctos.ui.resources.failure_unknown_resource_type
import io.github.johnnycube.poctos.ui.resources.failure_unreachable
import io.github.johnnycube.poctos.ui.resources.failure_unreachable_advice
import io.github.johnnycube.poctos.ui.resources.failure_unreachable_short
import io.github.johnnycube.poctos.ui.resources.failure_vault_damaged
import io.github.johnnycube.poctos.ui.resources.failure_vault_file
import io.github.johnnycube.poctos.ui.resources.failure_vault_invalidated
import io.github.johnnycube.poctos.ui.resources.failure_vault_locked
import io.github.johnnycube.poctos.ui.resources.machine_no_name
import org.jetbrains.compose.resources.stringResource

/**
 * One sentence per failure, the same on every screen. Server-supplied parts (gRPC status messages, a host or an endpoint from the
 * talosconfig, the names of a server's certificate) are included as they are, so the result must be drawn with
 * `UntrustedText`.
 */
@Composable
fun failureText(failure: TalosFailure): String = when (failure) {
    TalosFailure.VaultLocked -> stringResource(Res.string.failure_vault_locked)
    TalosFailure.VaultKeyInvalidated -> stringResource(Res.string.failure_vault_invalidated)
    TalosFailure.VaultDamaged -> stringResource(Res.string.failure_vault_damaged)
    TalosFailure.ClientKeyUnreadable -> stringResource(Res.string.failure_client_key)
    TalosFailure.VaultFileUnavailable -> stringResource(Res.string.failure_vault_file)
    TalosFailure.KeystoreUnavailable -> stringResource(Res.string.failure_keystore)
    TalosFailure.SoftwareKeysOnly -> stringResource(Res.string.failure_software_keys)
    TalosFailure.NoScreenLock -> stringResource(Res.string.failure_no_screen_lock)
    TalosFailure.TooManyTries -> stringResource(Res.string.failure_too_many_tries)
    TalosFailure.PromptClosed -> stringResource(Res.string.failure_prompt_closed)
    TalosFailure.ResetIncomplete -> stringResource(Res.string.failure_reset_incomplete)
    TalosFailure.AuthenticationCancelled -> stringResource(Res.string.failure_auth_cancelled)
    is TalosFailure.Unreachable -> stringResource(Res.string.failure_unreachable)
    is TalosFailure.TlsVersionUnsupported -> stringResource(Res.string.failure_tls_version)
    is TalosFailure.ServerNameMismatch -> if (failure.certificateNames.isEmpty()) {
        stringResource(Res.string.failure_name_mismatch_no_names, failure.host)
    } else {
        stringResource(Res.string.failure_name_mismatch, failure.host, failure.certificateNames.joinToString(", "))
    }
    TalosFailure.Timeout -> stringResource(Res.string.failure_timeout)
    is TalosFailure.NoNodeAnswered -> noNodeAnswered(failure, failureText(failure.failure))
    TalosFailure.UnaskableNode -> stringResource(Res.string.failure_unaskable)
    TalosFailure.Unauthenticated -> stringResource(Res.string.failure_unauthenticated)
    is TalosFailure.PermissionDenied -> stringResource(Res.string.failure_permission_denied, failure.message)
    is TalosFailure.NotFound -> stringResource(Res.string.failure_not_found, failure.message)
    is TalosFailure.UnknownResourceType -> stringResource(Res.string.failure_unknown_resource_type, failure.type)
    is TalosFailure.LocalNetworkDenied -> localNetworkText(failure)
    is TalosFailure.Server -> stringResource(Res.string.failure_server, failure.status, failure.message)
    is TalosFailure.Protocol -> stringResource(Res.string.failure_protocol, failure.message)
    is TalosFailure.UnknownCluster -> stringResource(Res.string.failure_unknown_cluster)
    is TalosFailure.InvalidEndpoint -> stringResource(Res.string.failure_invalid_endpoint, failure.endpoint)
    is TalosFailure.InvalidTalosconfig -> stringResource(Res.string.failure_invalid_talosconfig, failure.reason)
    is TalosFailure.Unexpected -> stringResource(Res.string.failure_unexpected, failure.message)
}

/**
 * [failureText] where the failure stands for a whole screen: the ones of the connection and the refused certificate also say
 * what to do. Not inside another sentence, and not beside parts that the same machine answered, where the advice would be wrong.
 */
@Composable
fun failureAdvice(failure: TalosFailure): String = when (failure) {
    is TalosFailure.Unreachable -> stringResource(Res.string.failure_unreachable_advice)
    TalosFailure.Timeout -> stringResource(Res.string.failure_timeout_advice)
    TalosFailure.UnaskableNode -> stringResource(Res.string.failure_unaskable_advice)
    TalosFailure.Unauthenticated -> stringResource(Res.string.failure_unauthenticated_advice)
    is TalosFailure.NoNodeAnswered -> noNodeAnswered(failure, failureAdvice(failure.failure))
    else -> failureText(failure)
}

/** [failureText] for a row with little room, where the machine beside it says which node is meant; its screen says the rest. */
@Composable
fun failureShort(failure: TalosFailure): String = when (failure) {
    is TalosFailure.Unreachable -> stringResource(Res.string.failure_unreachable_short)
    TalosFailure.Timeout -> stringResource(Res.string.failure_timeout_short)
    else -> failureText(failure)
}

/** A machine's hostname as a screen names it; an empty one says so, or the row and the title would name nothing. Untrusted text. */
@Composable
fun machineName(hostname: String): String = hostname.ifBlank { stringResource(Res.string.machine_no_name) }

@Composable
private fun noNodeAnswered(failure: TalosFailure.NoNodeAnswered, why: String): String =
    stringResource(Res.string.failure_no_node_answered, failure.nodes.joinToString(", "), why)

/**
 * The explanation the app shows before it asks for local network access, and after the user denied it: why it asks
 * (homelab clusters live on the LAN), which host needs it, and, once Android no longer shows its dialog, where the user
 * can still allow it. The host comes from the talosconfig, so the text goes through `UntrustedText`.
 */
@Composable
fun localNetworkText(failure: TalosFailure.LocalNetworkDenied): String = stringResource(
    when (failure.permission) {
        LocalNetworkPermission.DENIED -> Res.string.failure_local_network_denied
        LocalNetworkPermission.DENIED_PERMANENTLY -> Res.string.failure_local_network_blocked
        else -> Res.string.failure_local_network
    },
    failure.host,
)
