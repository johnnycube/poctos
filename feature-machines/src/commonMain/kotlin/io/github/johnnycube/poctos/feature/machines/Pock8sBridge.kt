package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.KubernetesApi
import io.github.johnnycube.poctos.domain.model.Pock8sState
import io.github.johnnycube.poctos.feature.machines.resources.Res
import io.github.johnnycube.poctos.feature.machines.resources.bridge_api_server
import io.github.johnnycube.poctos.feature.machines.resources.bridge_endpoint
import io.github.johnnycube.poctos.feature.machines.resources.bridge_foreign
import io.github.johnnycube.poctos.feature.machines.resources.bridge_missing
import io.github.johnnycube.poctos.feature.machines.resources.bridge_open_app
import io.github.johnnycube.poctos.feature.machines.resources.bridge_open_cluster
import io.github.johnnycube.poctos.feature.machines.resources.bridge_title
import io.github.johnnycube.poctos.feature.machines.resources.bridge_unknown
import io.github.johnnycube.poctos.feature.machines.resources.bridge_without_entry
import io.github.johnnycube.poctos.ui.chips.TextAction
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

/** The way to the same cluster in pock8s (P2-8): what the device has, and where the cluster's Kubernetes API is. */
@Immutable
data class Pock8sBridge(val app: Pock8sState, val api: KubernetesApi)

object BridgeTags {
    const val BRIDGE = "members-bridge"
    const val ADDRESS = "members-bridge-address"
    const val OPEN = "members-bridge-open"
}

/** The longest address is 255 characters; at twice the font size on a 320 dp phone that is a dozen lines. */
private const val ADDRESS_LINES = 16

/** A text action's own padding, so its label starts where the lines above it do. */
private val ActionInset = 12.dp

/**
 * Where the cluster's Kubernetes API is, and the way there. The address shows whatever the device has: it is the
 * cluster's, and worth knowing without pock8s. It is drawn whole, since it is what leaves the app. The action says whether
 * pock8s will be told the cluster; without an action a sentence says why, never an empty place.
 */
@Composable
internal fun Pock8sBridgeBlock(bridge: Pock8sBridge, onOpen: () -> Unit) {
    val colors = PoctosTheme.colors
    Column(Modifier.fillMaxWidth().testTag(BridgeTags.BRIDGE), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(Res.string.bridge_title),
            style = MaterialTheme.typography.titleSmall,
            color = colors.textMuted,
            modifier = Modifier.semantics { heading() },
        )
        // One stop for a screen reader: what the address is, then the address.
        Column(
            Modifier.fillMaxWidth().testTag(BridgeTags.ADDRESS).semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val label = when (bridge.api) {
                is KubernetesApi.ClusterEndpoint -> Res.string.bridge_endpoint
                is KubernetesApi.ApiServer -> Res.string.bridge_api_server
                KubernetesApi.Unknown -> Res.string.bridge_unknown
            }
            Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, color = colors.text)
            bridge.api.server?.let {
                UntrustedText(it.url, style = PoctosTheme.type.monoSmall, color = colors.text, maxLines = ADDRESS_LINES)
            }
        }
        val reason = when (bridge.app) {
            Pock8sState.NOT_INSTALLED -> Res.string.bridge_missing
            Pock8sState.FOREIGN_SIGNER -> Res.string.bridge_foreign
            Pock8sState.WITHOUT_ENTRY -> Res.string.bridge_without_entry
            Pock8sState.READY -> null
        }
        if (reason != null) {
            Text(stringResource(reason), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
        }
        val action = when (bridge.app) {
            Pock8sState.READY -> if (bridge.api.server != null) Res.string.bridge_open_cluster else Res.string.bridge_open_app
            Pock8sState.WITHOUT_ENTRY -> Res.string.bridge_open_app
            Pock8sState.NOT_INSTALLED, Pock8sState.FOREIGN_SIGNER -> null
        }
        if (action != null) {
            TextAction(stringResource(action), onOpen, Modifier.offset(x = -ActionInset).testTag(BridgeTags.OPEN))
        }
    }
}
