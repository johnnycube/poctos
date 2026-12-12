package io.github.johnnycube.poctos.domain.usecase.bridge

import io.github.johnnycube.poctos.domain.model.KubernetesServer
import io.github.johnnycube.poctos.domain.model.Pock8sState
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakePock8sApp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class Pock8sUseCasesTest {
    private val sessions = FakeClusterSessions()
    private val app = FakePock8sApp()
    private val open = OpenInPock8s(app, sessions)
    private val server = KubernetesServer.of("k8s.example", 6443)!!

    @Test
    fun theAddressGoesToPock8s() = runTest {
        assertEquals(Pock8sState.READY, CheckPock8s(app)())
        assertEquals(Pock8sState.READY, open(server))
        assertEquals(Pock8sState.READY, open(null))
        assertEquals(listOf(server, null), app.opened)
    }

    @Test
    fun whatIsFoundOnTheDeviceIsTheAnswer() = runTest {
        app.state = Pock8sState.FOREIGN_SIGNER
        assertEquals(Pock8sState.FOREIGN_SIGNER, open(server))
        assertEquals(emptyList(), app.opened)
    }

    @Test
    fun nothingIsSentWhileLocked() = runTest {
        sessions.disposeAll()
        assertNull(open(server))
        assertEquals(emptyList(), app.opened)
        sessions.resume()
        open(server)
        assertEquals(listOf<KubernetesServer?>(server), app.opened)
    }

    /** The check of the signer takes a moment; a lock in it ends the send, and the unlock does not bring it back. */
    @Test
    fun aLockDuringTheCheckStopsTheSend() = runTest {
        val check = CompletableDeferred<Unit>().also { app.checking = it }
        var answer: Pock8sState? = null
        val tap = launch { answer = open(server) }
        runCurrent()
        sessions.disposeAll()
        check.complete(Unit)
        sessions.resume()
        tap.join()
        assertNull(answer)
        assertEquals(emptyList(), app.opened)
    }
}
