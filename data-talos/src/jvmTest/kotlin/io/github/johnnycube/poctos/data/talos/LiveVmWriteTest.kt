package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineStage
import io.github.johnnycube.poctos.domain.model.NotSentReason
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.port.MachineApi
import io.github.johnnycube.poctos.domain.usecase.write.EtcdRisk
import io.github.johnnycube.poctos.domain.usecase.write.FollowState
import io.github.johnnycube.poctos.domain.usecase.write.FollowStep
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.FixMethodOrder
import org.junit.runners.MethodSorters
import java.io.File
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * poctos itself reboots and shuts down a machine: the worker of two throwaway machines that talos-kmp's
 * `compatibility/talos_vm.py create DIR --worker` made in QEMU on this computer, and no other ([VmPairGuard], asked anew for
 * every write). `POCTOS_IT_VM_WRITE` names DIR; without it every test is skipped. All of it is the app's own chain, the write
 * window, the plan, the typed name, the send, the hold, the write channel, the action log's database and the follower; only
 * the prompt, the vault and the screens are stand-ins.
 *
 * ```
 * python3 ../talos-kmp/compatibility/talos_vm.py create /var/tmp/w1 --worker
 * POCTOS_IT_VM_WRITE=/var/tmp/w1 ./gradlew --no-build-cache :data-talos:jvmTest --rerun --tests '*.LiveVmWriteTest' -i
 * python3 ../talos-kmp/compatibility/talos_vm.py destroy /var/tmp/w1
 * ```
 *
 * The app itself, on an emulator on this computer, can be tried on such a pair too: apid's certificate names `10.0.2.2`, which
 * is this computer to an emulator. No guard stands before the app, so the talosconfig of the pair is the only one it may hold, and
 * the pair is made for that run and destroyed after it:
 *
 * ```
 * P=$(sed -n 's/^port=//p' /var/tmp/w1/run.properties)
 * (umask 077; sed "s/127\.0\.0\.1:$P/10.0.2.2:$P/" /var/tmp/w1/operator > /var/tmp/w1/emulator)
 * adb -s emulator-5554 push /var/tmp/w1/emulator /sdcard/Download/w1    # import it in the app, then
 * adb -s emulator-5554 shell rm /sdcard/Download/w1
 * ```
 *
 * The tests run in the order of their names, about 50 minutes in all. A line with `+` is what poctos says, one with `sees` the
 * machine asked four times a second beside it. That another kernel runs is taken from outside poctos, from the
 * script's timeline; that a write arrived, or did not, from the log of the control plane node's apid.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class LiveVmWriteTest {
    private val files = CopyOnWriteArrayList<File>()

    @AfterTest
    fun deleteTheDatabases() = files.forEach { it.delete() }

    private fun database(): File = File.createTempFile("poctos-live", ".db").also {
        files += it
        it.delete()
    }

    private fun say(text: String) = println("W1B ${LocalTime.now().truncatedTo(ChronoUnit.MILLIS)} $text")

    private fun LiveVmCluster.worker(): WriteTarget = run().worker.let { WriteTarget(it.address, it.hostname, controlPlane = false) }

    private fun LiveVmCluster.bootId(): String? = workerTimeline().map { it.substringAfter(" boot id: ", "") }.lastOrNull { "-" in it }

    private fun LiveVmCluster.door(): String = "127.0.0.1:${run().port}"

    private suspend fun describe(api: MachineApi, node: String): String = when (val answer = api.machineStatus(node)) {
        is Outcome.Success -> answer.value.let { now ->
            "${now.stage} ready=${now.ready} ${now.unmetConditions.joinToString { it.name }}".trim()
        }
        is Outcome.Failure -> "${answer.failure::class.simpleName}"
    }

    /** The machine asked four times a second over a connection of its own: each change, with its time since [start]. */
    private fun CoroutineScope.sees(
        app: LiveVmCluster.App,
        node: String,
        start: TimeSource.Monotonic.ValueTimeMark,
        changes: MutableList<String>,
    ): Job =
        launch(Dispatchers.IO) {
            val api = app.api(ONE)
            while (true) {
                val now = describe(api, node)
                if (changes.lastOrNull()?.substringAfter(": ") != now) {
                    changes += "${start.elapsedNow().inWholeMilliseconds / 100 / 10.0} s: $now"
                    say("    sees ${changes.last()}")
                }
                delay(250.milliseconds)
            }
        }

    /** Running and ready for 20 seconds, so that the next write starts from rest. */
    private suspend fun settled(api: MachineApi, node: String) = withTimeout(10.minutes) {
        var since: TimeSource.Monotonic.ValueTimeMark? = null
        while (since?.let { it.elapsedNow() > 20.seconds } != true) {
            val ready = describe(api, node).startsWith("${MachineStage.RUNNING} ready=true")
            since = if (ready) since ?: TimeSource.Monotonic.markNow() else null
            delay(500.milliseconds)
        }
    }

    private fun FollowState.text(): String = "+${startedAt.elapsedNow().inWholeMilliseconds / 100 / 10.0} s $step stage=${status?.stage} " +
        "ready=${status?.ready} unmet=${status?.unmetConditions?.map { it.name }} seenLeaving=$seenLeaving " +
        "failure=${failure?.let { it::class.simpleName }}"

    /** Follows until [end] says so, and says each step poctos shows and how the hold stands at it. */
    private suspend fun LiveVmCluster.App.followed(
        target: WriteTarget,
        from: FollowState,
        id: String = ONE,
        end: suspend (FollowState) -> Boolean,
    ): FollowState {
        var step: FollowStep? = null
        return withTimeout(15.minutes) {
            follow(id, target.node, from).onEach { state ->
                val hold = hold(id, target)
                if (state.step != step) say("  ${state.text()} hold=${hold?.let { "${it.action}, ${it.left} left" }}")
                step = state.step
                assertEquals(state.step != FollowStep.BACK, hold != null, "held until it is back, at ${state.step}")
            }.first { end(it) }
        }
    }

    private suspend fun LiveVmCluster.App.ready(target: WriteTarget, kind: MachineActionKind, id: String = ONE): WritePlan.Ready =
        assertIs<WritePlan.Ready>(plan(id, target, kind), "$kind of ${target.hostname}")

    /** A send the guard let go; what poctos made of it. */
    private suspend fun LiveVmCluster.App.sent(ready: WritePlan.Ready, id: String = ONE): WriteResult {
        val result = send(id, ready)
        assertEquals(emptyList(), refused.toList(), "the guard")
        say("${ready.action} of ${ready.target.hostname} (${ready.target.node}): $result")
        return result
    }

    /** [calm]: after many reboots, whose count would keep the worker not ready for minutes (see the script). */
    private fun live(calm: Boolean = false, block: suspend CoroutineScope.(LiveVmCluster) -> Unit) = runBlocking<Unit> {
        val vm = LiveCluster.vmWrite()
        if (calm) assertEquals(0, vm.script("calm"))
        block(vm)
    }

    /** A reboot five times: what poctos shows, how long it holds, and whether 15 seconds of ready without a break are enough. */
    @Test
    fun aFiveReboots() = live { vm ->
        vm.app(database(), mapOf(ONE to vm.door())).use { app ->
            vm.app(database(), mapOf(ONE to vm.door())).use { beside ->
                val worker = vm.worker()
                val arrivals = vm.arrivals()
                for (n in 1..5) {
                    settled(beside.api(ONE), worker.node)
                    val before = vm.bootId()
                    app.openWindow(ONE)
                    var claimed = TimeSource.Monotonic.markNow()
                    app.onLeaving = { claimed = TimeSource.Monotonic.markNow() }
                    val ready = app.ready(worker, MachineActionKind.REBOOT)
                    assertIs<WriteResult.Accepted>(app.sent(ready))
                    val changes = CopyOnWriteArrayList<String>()
                    val watch = sees(beside, worker.node, claimed, changes)
                    app.followed(worker, app.start(ONE, worker.node, MachineActionKind.REBOOT)) { it.step == FollowStep.BACK }
                    val held = claimed.elapsedNow()
                    val atBack = changes.size
                    delay(45.seconds)
                    watch.cancelAndJoin()
                    assertNotEquals(before, vm.bootId(), "another kernel runs")
                    val after = changes.drop(atBack).ifEmpty { "ready for 45 s" }
                    say("reboot $n: held for $held; after \"back\": $after; all: ${changes.toList()}")
                    assertEquals(atBack, changes.size, "ready without a break after \"back\"")
                }
                assertEquals(List(5) { MachineActionKind.REBOOT to worker.node }, arrivals.all())
                arrivals.close()
            }
        }
    }

    /** While a reboot runs, no other write reaches the machine: not through another registration, not after a new start of the app. */
    @Test
    fun bNoSecondWriteWhileTheFirstRuns() = live(calm = true) { vm ->
        val worker = vm.worker()
        val file = database()
        val arrivals = vm.arrivals()
        val registrations = mapOf(ONE to vm.door(), TWO to vm.door())

        suspend fun LiveVmCluster.App.refusedBothWrites(id: String, moment: String) {
            val hold = assertNotNull(hold(id, worker), moment)
            assertEquals(MachineActionKind.REBOOT to true, hold.action to hold.accepted, moment)
            assertEquals(hold.attempt, last(id, worker)?.attempt, "the earlier write is named, $moment")
            for (action in listOf(MachineAction.Reboot, MachineAction.Shutdown)) {
                assertEquals(WriteResult.NotSent(NotSentReason.EARLIER_WRITE), send(id, worker, action), "$moment, $action")
                assertEquals(ActionOutcome.NOT_SENT to "EARLIER_WRITE", rows().last().let { it.outcome to it.detail }, moment)
            }
            say("$moment, registration $id: both writes not sent, held by ${hold.action} of ${hold.sentAgo} ago, ${hold.left} left at most")
        }

        val first = vm.app(file, registrations)
        settled(first.api(ONE), worker.node)
        val before = vm.bootId()
        first.openWindow(ONE)
        first.openWindow(TWO)
        assertIs<WriteResult.Accepted>(first.sent(first.ready(worker, MachineActionKind.REBOOT)))
        first.refusedBothWrites(TWO, "right after the answer")
        first.refusedBothWrites(ONE, "right after the answer")
        first.followed(worker, first.start(ONE, worker.node, MachineActionKind.REBOOT)) { it.step != FollowStep.LEAVING }
        first.refusedBothWrites(TWO, "gone or booting")
        first.stop()

        // A new process on the same database: the window is closed, the hold comes from the log.
        vm.app(file, registrations).use { second ->
            second.openWindow(ONE)
            second.openWindow(TWO)
            second.refusedBothWrites(ONE, "after a new start")
            second.refusedBothWrites(TWO, "after a new start")
            val taken = assertNotNull(second.hold(TWO, worker))
            // The worker runs again within seconds, so the new run may not see it boot; then it cannot tell, and holds on.
            val running = second.followed(worker, second.start(taken, worker), id = TWO) { it.status?.ready == true }
            second.refusedBothWrites(ONE, "ready again, seen leaving since the new start: ${running.seenLeaving}")
            if (running.seenLeaving) {
                second.followed(worker, running, id = TWO) { it.step == FollowStep.BACK }
            } else {
                assertEquals(FollowStep.WAITING, running.step)
                second.followLate(worker, running, id = TWO)
            }
            assertNull(second.hold(ONE, worker), "free for every registration")
            assertEquals(emptyList(), second.refused.toList())
        }
        assertNotEquals(before, vm.bootId())
        val arrived = arrivals.all()
        say("arrived at apid: $arrived")
        assertEquals(listOf(MachineActionKind.REBOOT to worker.node), arrived)
        arrivals.close()
    }

    /** The connection goes while the request is out: after it arrived, before it arrived, and before there is one. */
    @Test
    fun cTheConnectionGoesDuringTheSend() = live { vm ->
        val relay = vm.relay()
        vm.app(database(), mapOf(ONE to "127.0.0.1:${relay.port}")).use { app ->
            val worker = vm.worker()
            val arrivals = vm.arrivals()
            vm.app(database(), mapOf(ONE to vm.door())).use { beside ->
                val direct = beside.api(ONE)

                /** Sends with the relay turned to [way] as the write leaves, and cuts it a second after it kept something back. */
                suspend fun cutWhile(way: Relay.Way): WriteResult {
                    settled(direct, worker.node)
                    app.openWindow(ONE)
                    val ready = app.ready(worker, MachineActionKind.REBOOT)
                    app.onLeaving = { relay.way = way }
                    val cutter = launch(Dispatchers.IO) {
                        while (!relay.kept) delay(5.milliseconds)
                        delay(1.seconds)
                        relay.cut()
                    }
                    return app.sent(ready).also {
                        cutter.cancelAndJoin()
                        relay.cut()
                        app.onLeaving = {}
                    }
                }

                suspend fun unknownAndNamedNext(result: WriteResult, label: String) {
                    assertIs<WriteResult.Unknown>(result, label)
                    val rows = app.rows().takeLast(2)
                    assertEquals(listOf(ActionOutcome.STARTED, ActionOutcome.UNKNOWN), rows.map { it.outcome }, label)
                    assertNull(app.hold(ONE, worker), "an unknown outcome holds nothing")
                    app.openWindow(ONE)
                    settled(direct, worker.node)
                    val next = app.ready(worker, MachineActionKind.SHUTDOWN)
                    assertEquals(rows.first().attempt, next.previousUnknown?.attempt, "the next confirmation names it, $label")
                    assertEquals(WriteResult.NotSent(NotSentReason.NOT_CONFIRMED), app.send(ONE, worker, MachineAction.Shutdown), label)
                    say("$label: ${rows.map { "${it.outcome} ${it.detail}" }}, named next: ${next.previousUnknown}")
                }

                val before = vm.bootId()
                val answerLost = cutWhile(Relay.Way.NO_ANSWERS)
                assertEquals(1, arrivals.all().size, "it arrived")
                unknownAndNamedNext(answerLost, "cut after the request arrived")
                assertNotEquals(before, vm.bootId(), "it rebooted")

                val between = vm.bootId()
                // Confirmed with the first one named, as the sheet asks.
                val requestLost = cutWhile(Relay.Way.NO_REQUESTS)
                unknownAndNamedNext(requestLost, "cut before the request arrived")
                assertEquals(1, arrivals.all().size, "it never arrived")
                assertEquals(between, vm.bootId(), "the same kernel runs")

                settled(direct, worker.node)
                app.openWindow(ONE)
                val ready = app.ready(worker, MachineActionKind.REBOOT)
                app.onLeaving = { relay.cut(Relay.Way.CLOSED) }
                val nobody = app.sent(ready)
                relay.cut()
                app.onLeaving = {}
                say("cut before there was a request: ${app.rows().takeLast(2).map { "${it.outcome} ${it.detail}" }}")
                assertTrue(nobody is WriteResult.Refused || nobody is WriteResult.NotSent, "nothing left: $nobody")
                assertEquals(1, arrivals.all().size, "it never arrived")
                assertEquals(between, vm.bootId(), "the same kernel runs")
                assertNull(app.hold(ONE, worker))
            }
            arrivals.close()
        }
        relay.close()
    }

    /**
     * The phone loses its network for 40 seconds right after the accepted reboot. A worker is back long before that, so it
     * matters whether poctos got one look at it on its way out. Either way the hold stays while the network is gone.
     */
    private fun theNetworkGoes(
        afterTheFirstLook: Boolean,
        then: suspend LiveVmCluster.App.(WriteTarget, FollowState) -> Unit,
    ) = live(calm = afterTheFirstLook) { vm ->
        val relay = vm.relay()
        val worker = vm.worker()
        vm.app(database(), mapOf(ONE to vm.door())).use { beside ->
            settled(beside.api(ONE), worker.node)
            vm.app(database(), mapOf(ONE to "127.0.0.1:${relay.port}")).use { app ->
                val before = vm.bootId()
                app.openWindow(ONE)
                val ready = app.ready(worker, MachineActionKind.REBOOT)
                val start = TimeSource.Monotonic.markNow()
                assertIs<WriteResult.Accepted>(app.sent(ready))
                var state = app.start(ONE, worker.node, MachineActionKind.REBOOT)
                if (afterTheFirstLook) state = app.followed(worker, state) { true }
                assertEquals(afterTheFirstLook, state.seenLeaving)
                relay.cut(Relay.Way.GONE)
                say("the phone's network is gone")
                val watch = sees(beside, worker.node, start, CopyOnWriteArrayList())
                val back = launch(Dispatchers.IO) {
                    delay(40.seconds)
                    relay.cut()
                    say("the phone's network is back")
                }
                state = app.followed(worker, state) { now ->
                    if (back.isActive) {
                        assertEquals(FollowStep.OUT_OF_REACH, now.step)
                        assertEquals(afterTheFirstLook, now.seenLeaving, "a failed look is no departure")
                    }
                    !back.isActive && now.failure == null
                }
                say("first answer: ${state.text()}")
                app.then(worker, state)
                watch.cancelAndJoin()
                assertNotEquals(before, vm.bootId())
            }
        }
        relay.close()
    }

    @Test
    fun dTheNetworkGoesAfterTheFirstLook() = theNetworkGoes(afterTheFirstLook = true) { worker, state ->
        followed(worker, state) { it.step == FollowStep.BACK }
    }

    /** Nobody saw it leave: "no restart seen", held for its ten minutes, and free after them. */
    @Test
    fun dTheNetworkGoesBeforeTheFirstLook() = theNetworkGoes(afterTheFirstLook = false) { worker, state ->
        assertEquals(FollowStep.WAITING, state.step)
        openWindow(ONE)
        assertEquals(WriteResult.NotSent(NotSentReason.EARLIER_WRITE), send(ONE, worker, MachineAction.Reboot), "still held")
        followLate(worker, state)
    }

    /**
     * Follows while the machine is leaving, which has to last [atLeast]: a pod that stopped at once would show nothing. What
     * is after it comes back, to follow on from.
     */
    private suspend fun LiveVmCluster.App.leaving(
        target: WriteTarget,
        kind: MachineActionKind,
        atLeast: Duration,
        accepted: TimeSource.Monotonic.ValueTimeMark,
    ): FollowState {
        val gone = followed(target, start(ONE, target.node, kind)) { it.step != FollowStep.LEAVING }
        val lasted = accepted.elapsedNow()
        say("  left after $lasted, at least $atLeast expected")
        assertTrue(lasted >= atLeast, "gone after $lasted already, at ${gone.step}")
        return gone
    }

    /** Looks on until the ten minutes are over: held to the end of them, and not a moment longer. */
    private suspend fun LiveVmCluster.App.followLate(worker: WriteTarget, from: FollowState, id: String = ONE) {
        val late = withTimeout(12.minutes) { follow(id, worker.node, from).first { it.late } }
        say("late: ${late.text()} noRestartSeen=${late.noRestartSeen}")
        assertTrue(late.noRestartSeen)
        assertNull(hold(id, worker), "held for ten minutes at most")
    }

    /** The only control plane node: refused in the plan and in the send, and nothing arrives. */
    @Test
    fun eTheControlPlaneNodeGetsNoWrite() = live { vm ->
        val arrivals = vm.arrivals()
        vm.app(database(), mapOf(ONE to vm.door())).use { app ->
            val run = vm.run()
            app.openWindow(ONE)
            for (address in listOf(run.guestAddress, run.controlPlane.address)) {
                val target = WriteTarget(address, run.controlPlane.hostname, controlPlane = true)
                for (action in listOf(MachineAction.Reboot, MachineAction.Shutdown)) {
                    assertEquals(WritePlan.Refused(EtcdRisk.OnlyControlPlane), app.plan(ONE, target, action.kind))
                    assertEquals(WriteResult.NotSent(NotSentReason.ETCD_QUORUM), app.send(ONE, target, action))
                    assertEquals(ActionOutcome.NOT_SENT to "ETCD_QUORUM", app.rows().last().let { it.outcome to it.detail })
                }
            }
            assertEquals(emptyList(), app.refused.toList(), "poctos refused it, before the guard was asked")
        }
        assertEquals(emptyList(), arrivals.all(), "nothing arrived")
        say("both writes to the control plane node: refused in the plan and in the send, nothing arrived")
        arrivals.close()
    }

    /** Shuts the worker down, sees it off and still held, powers it on again and follows it back. */
    private suspend fun CoroutineScope.shutdownAndBack(vm: LiveVmCluster, label: String, leaving: Duration = Duration.ZERO) {
        val worker = vm.worker()
        val file = database()
        vm.app(database(), mapOf(ONE to vm.door())).use { beside ->
            settled(beside.api(ONE), worker.node)
            vm.app(file, mapOf(ONE to vm.door())).use { app ->
                val before = vm.bootId()
                app.openWindow(ONE)
                val ready = app.ready(worker, MachineActionKind.SHUTDOWN)
                val start = TimeSource.Monotonic.markNow()
                assertIs<WriteResult.Accepted>(app.sent(ready))
                val watch = sees(beside, worker.node, start, CopyOnWriteArrayList())
                var started: Job? = null
                app.followed(worker, app.leaving(worker, MachineActionKind.SHUTDOWN, leaving, start)) { state ->
                    if (state.step == FollowStep.OFF && started == null) {
                        say("$label: off; ${vm.workerTimeline().last()}")
                        val second = app.send(ONE, worker, MachineAction.Reboot)
                        assertEquals(WriteResult.NotSent(NotSentReason.EARLIER_WRITE), second, "off frees nothing")
                        started = launch { assertEquals(0, vm.script("start"), "powered on again") }
                    }
                    state.step == FollowStep.BACK
                }
                assertNotNull(started, "it was seen off").join()
                watch.cancelAndJoin()
                assertNotEquals(before, vm.bootId())
                say("$label: back, free again")
            }
        }
    }

    @Test
    fun fAShutdownAndThePowerButton() = live(calm = true) { vm -> shutdownAndBack(vm, "shutdown") }

    /** A pod that takes the whole minute it was given to stop, which a reboot waits for, and the drain of a shutdown. */
    @Test
    fun gAPodThatStopsSlowly() = live { vm ->
        val worker = vm.worker()
        assertEquals(0, vm.script("pod", "slow"))
        vm.app(database(), mapOf(ONE to vm.door())).use { app ->
            vm.app(database(), mapOf(ONE to vm.door())).use { beside ->
                settled(beside.api(ONE), worker.node)
                app.openWindow(ONE)
                val ready = app.ready(worker, MachineActionKind.REBOOT)
                val start = TimeSource.Monotonic.markNow()
                assertIs<WriteResult.Accepted>(app.sent(ready))
                val watch = sees(beside, worker.node, start, CopyOnWriteArrayList())
                // 20 s are the kubelet's for such a pod at a reboot, and the pod's own 60 s the drain's at a shutdown.
                val gone = app.leaving(worker, MachineActionKind.REBOOT, 18.seconds, start)
                app.followed(worker, gone) { it.step == FollowStep.BACK }
                watch.cancelAndJoin()
            }
        }
        assertEquals(0, vm.script("pod", "slow"))
        shutdownAndBack(vm, "shutdown with a slow pod", leaving = 58.seconds)
        assertEquals(0, vm.script("pod", "none"))
    }

    /** A pod that a disruption budget protects: the drain of a shutdown tries for five minutes, then the machine goes off. */
    @Test
    fun hAPodThatMayNotBeEvicted() = live { vm ->
        val worker = vm.worker()
        assertEquals(0, vm.script("pod", "guarded"))
        vm.app(database(), mapOf(ONE to vm.door())).use { app ->
            vm.app(database(), mapOf(ONE to vm.door())).use { beside ->
                settled(beside.api(ONE), worker.node)
                app.openWindow(ONE)
                val ready = app.ready(worker, MachineActionKind.SHUTDOWN)
                val start = TimeSource.Monotonic.markNow()
                assertIs<WriteResult.Accepted>(app.sent(ready))
                val watch = sees(beside, worker.node, start, CopyOnWriteArrayList())
                val end = app.followed(worker, app.leaving(worker, MachineActionKind.SHUTDOWN, 5.minutes, start)) {
                    it.step == FollowStep.OFF || it.step == FollowStep.BACK
                }
                watch.cancelAndJoin()
                say("guarded pod: ${end.text()}; ${vm.workerTimeline().last()}")
                assertEquals(FollowStep.OFF, end.step)
                assertEquals(0, vm.script("start"))
                settled(beside.api(ONE), worker.node)
            }
        }
        assertEquals(0, vm.script("pod", "none"))
    }

    private companion object {
        const val ONE = "one"
        const val TWO = "two"
    }
}
