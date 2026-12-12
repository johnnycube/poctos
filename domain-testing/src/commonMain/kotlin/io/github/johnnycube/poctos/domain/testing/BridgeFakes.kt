package io.github.johnnycube.poctos.domain.testing

import io.github.johnnycube.poctos.domain.model.KubernetesServer
import io.github.johnnycube.poctos.domain.model.Pock8sState
import io.github.johnnycube.poctos.domain.port.Pock8sApp
import kotlinx.coroutines.CompletableDeferred

/** A pock8s in [state]. [opened] holds each time it was opened, with what it was told. */
class FakePock8sApp(var state: Pock8sState = Pock8sState.READY) : Pock8sApp {
    val opened: MutableList<KubernetesServer?> = mutableListOf()

    /** How often the device was asked. */
    var checks: Int = 0
        private set

    /** Keeps the next [open] in its check of the device until it completes. */
    var checking: CompletableDeferred<Unit>? = null

    override suspend fun state(): Pock8sState = state.also { checks++ }

    override suspend fun open(server: KubernetesServer?): Pock8sState {
        checking?.await()
        when (state) {
            Pock8sState.READY -> opened += server
            Pock8sState.WITHOUT_ENTRY -> opened += null
            Pock8sState.NOT_INSTALLED, Pock8sState.FOREIGN_SIGNER -> Unit
        }
        return state
    }
}
