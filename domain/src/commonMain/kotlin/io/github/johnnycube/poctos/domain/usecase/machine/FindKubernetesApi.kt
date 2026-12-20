package io.github.johnnycube.poctos.domain.usecase.machine

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.KubernetesApi
import io.github.johnnycube.poctos.domain.model.KubernetesServer
import io.github.johnnycube.poctos.domain.model.NodeName
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.port.ClusterSession
import io.github.johnnycube.poctos.domain.port.ClusterSessions

/**
 * Where the cluster's Kubernetes API is served (spec, "Open in pock8s"). Asks the control plane nodes of [members], in
 * their order, until one is in reach, as the etcd member list is asked: a node that reboots does not hide the address.
 * What that node says decides:
 *
 * - it names the cluster's endpoint: that;
 * - it has no list, may not show it, or names no address another device can use: its own API server, if it is a control
 *   plane node, which is not the endpoint and is told apart from it;
 * - any other failure is no answer, and nothing is made up from it: [KubernetesApi.Unknown], as when no node is in reach.
 *   It is never a failure of its own; the machines' rows say what is wrong.
 */
@Inject
class FindKubernetesApi(private val sessions: ClusterSessions) {
    suspend operator fun invoke(cluster: ClusterId, members: List<ClusterMember>): KubernetesApi {
        val found = when (val opened = sessions.open(cluster)) {
            is Outcome.Failure -> KubernetesApi.Unknown
            is Outcome.Success -> opened.value.find(members)
        }
        return (Outcome.Success(found).forActiveCaller() as Outcome.Success).value
    }

    private suspend fun ClusterSession.find(members: List<ClusterMember>): KubernetesApi {
        val controlPlanes = members.filter { it.machineType.isControlPlane }
        // Discovery that lists no control plane still has a machine to ask; one, since workers can be many.
        for (asked in controlPlanes.ifEmpty { members.take(1) }) {
            val reported = when (val answer = kubernetesEndpoint(asked.node)) {
                is Outcome.Success -> answer.value
                is Outcome.Failure -> when {
                    answer.failure.gaveNoAnswer -> continue
                    answer.failure.meansNoList -> null
                    else -> return KubernetesApi.Unknown
                }
            }
            val endpoint = reported?.let { KubernetesServer.of(it.host, it.port) }
            return endpoint?.let(KubernetesApi::ClusterEndpoint) ?: apiServer(asked.takeIf { it.machineType.isControlPlane })
        }
        return KubernetesApi.Unknown
    }

    /** The node lacks the list, or its role may not read it: the same as an empty one. */
    private val TalosFailure.meansNoList: Boolean
        get() = this is TalosFailure.NotFound || this is TalosFailure.PermissionDenied || this is TalosFailure.UnknownResourceType

    /** The node that answered, so the address shown is one that was just in reach. */
    private suspend fun ClusterSession.apiServer(controlPlane: ClusterMember?): KubernetesApi {
        val address = controlPlane?.addresses?.firstOrNull(NodeName::isAskable) ?: return KubernetesApi.Unknown
        val port = apiServerPort(controlPlane.node, controlPlane.id).getOrNull() ?: return KubernetesApi.Unknown
        return KubernetesServer.of(address, port)?.let(KubernetesApi::ApiServer) ?: KubernetesApi.Unknown
    }
}
