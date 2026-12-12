package io.github.johnnycube.poctos.domain.port

import io.github.johnnycube.poctos.domain.model.KubernetesServer
import io.github.johnnycube.poctos.domain.model.Pock8sState

/** pock8s, the Kubernetes app of the same developer, on this device (spec, "Open in pock8s"). The one other app poctos sees. */
interface Pock8sApp {
    suspend fun state(): Pock8sState

    /**
     * Checks again what is installed and opens it, when it is pock8s: at the cluster [server] names, or as from the launcher
     * for null. Returns what it found; only [Pock8sState.READY] was told [server], and no state but it and
     * [Pock8sState.WITHOUT_ENTRY] was opened. pock8s answers nothing, so nothing says whether it knows the cluster.
     */
    suspend fun open(server: KubernetesServer?): Pock8sState
}
