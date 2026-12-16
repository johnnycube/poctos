package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.johnnycube.poctos.domain.model.LastWrite
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.usecase.lock.WhileUnlocked
import io.github.johnnycube.poctos.domain.usecase.machine.ObserveReloads
import io.github.johnnycube.poctos.domain.usecase.write.CloseWriteWindow
import io.github.johnnycube.poctos.domain.usecase.write.FollowMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.FollowState
import io.github.johnnycube.poctos.domain.usecase.write.ObserveLastWrite
import io.github.johnnycube.poctos.domain.usecase.write.ObserveWriteAccess
import io.github.johnnycube.poctos.domain.usecase.write.ObserveWriteHold
import io.github.johnnycube.poctos.domain.usecase.write.PlanMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.RequestWriteWindow
import io.github.johnnycube.poctos.domain.usecase.write.SendMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.WindowRequest
import io.github.johnnycube.poctos.domain.usecase.write.WriteAccess
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.domain.write.WriteHold
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The use cases of a machine's writes. One holder, so the composition root passes them at once. */
class MachineWritesUseCases(
    val observeWriteAccess: ObserveWriteAccess,
    val requestWriteWindow: RequestWriteWindow,
    val closeWriteWindow: CloseWriteWindow,
    val observeLastWrite: ObserveLastWrite,
    val observeWriteHold: ObserveWriteHold,
    val planMachineWrite: PlanMachineWrite,
    val sendMachineWrite: SendMachineWrite,
    val followMachineWrite: FollowMachineWrite,
    val observeReloads: ObserveReloads,
    val whileUnlocked: WhileUnlocked,
)

/**
 * The confirmation sheet of one write. [plan] is null while it is prepared. [typed] is the hostname as far as the user
 * typed it: here and in no saved state, so a rotation keeps it and a closed sheet, a lock and the end of the process lose it.
 */
@Immutable
data class WriteSheet(val action: MachineActionKind, val plan: WritePlan? = null, val typed: String = "")

/**
 * A write on its way and after: [result] is null while it is sent, [follow] runs once the node accepted it. [hidden]:
 * the user closed the view of a write that goes on, or has not looked at its result since; or another screen or an earlier
 * run of the app sent the write, and this one only follows it.
 */
@Immutable
data class WriteProgress(
    val action: MachineActionKind,
    val result: WriteResult? = null,
    val follow: FollowState? = null,
    val hidden: Boolean = false,
)

@Immutable
data class MachineWritesState(
    val route: Route.Machine,
    /** Null until the stored cluster is read, and for a cluster that was removed. */
    val access: WriteAccess? = null,
    /** The last write to this machine from the action log, kept across process death; null if there was none. */
    val lastWrite: LastWrite? = null,
    /** The prompt for the write window is up. */
    val requestingWindow: Boolean = false,
    /** Why the last request did not open the window; null after a success or a dismissed prompt. */
    val windowNotice: WindowRequest? = null,
    val sheet: WriteSheet? = null,
    val progress: WriteProgress? = null,
    /**
     * The earlier write that holds this machine, whichever screen, registration or run of the app sent it: the domain sends
     * nothing while there is one (`MachineHolds`), and the screen only shows that.
     */
    val hold: WriteHold? = null,
    /** Whether a write holds this machine is not read yet, so the actions wait for it. */
    val checkingHold: Boolean = false,
) {
    /** A write goes on: it holds the machine, or it is still being checked before it does. */
    val goesOn: Boolean get() = hold != null || (progress != null && progress.result == null)

    /**
     * The write whose view can be opened. Not an earlier one while another holds the machine: "Show progress" beside the
     * words about that one would show the wrong write.
     */
    val viewable: WriteProgress?
        get() = progress?.takeIf { hold == null || it.result == null || it.follow?.attempt == hold.attempt }

    /** The machine's actions are disabled: a write's view is open, or a write goes on behind its closed view or elsewhere. */
    val busy: Boolean get() = checkingHold || goesOn || progress?.hidden == false

    /**
     * The write is still on its way, or the machine is still followed after it. Not after a refusal, a write that was
     * not sent, or a machine that is back or off: their result is final, and the Actions must not call it under way.
     */
    val underWay: Boolean get() = goesOn || (progress?.hidden == false && progress.follow?.done == false)
}

sealed interface WriteIntent {
    data object OpenWindow : WriteIntent

    data object CloseWindow : WriteIntent

    data object DismissNotice : WriteIntent

    data class Start(val action: MachineActionKind) : WriteIntent

    /** What the field of the sheet holds now. */
    data class Type(val text: String) : WriteIntent

    /** Made only by ui-kit's `WriteConfirmation`. */
    data class Confirm(val confirmation: Confirmation) : WriteIntent

    data object DismissSheet : WriteIntent

    /** Closes the view. A write that still holds the machine goes on behind it ([MachineWritesState.goesOn]). */
    data object DismissProgress : WriteIntent

    /** Opens the view of the write that goes on, or went on, behind it. */
    data object ShowProgress : WriteIntent
}

/**
 * The Actions of one machine (spec, "Writes"): the write window, the two writes, their confirmation sheets and the
 * progress after one. Every step is a use case; this only keeps what the screen shows.
 *
 * The request for a window runs in `WhileUnlocked`, so a lock closes its prompt. So does the sheet, from its plan to its
 * end: the lock closed the window it was opened in, and a question from before it must not wait with its button behind the
 * unlock. A window that ends by its time leaves the sheet to the user who is reading it. The send runs in the ViewModel's scope
 * and not in `WhileUnlocked`: `SendMachineWrite` finishes what it started however it is cancelled, and a lock voids a
 * ticket that was not sent yet. It always says how the write ended, so nothing here decides what was sent. The progress
 * polls inside `WhileUnlocked`, since it reads, and starts again from where it was after an unlock. A write that holds the
 * machine and that this screen did not send is followed the same way, behind a closed view ([adopt]). Nothing here repeats
 * a write.
 */
class MachineWritesViewModel(
    private val route: Route.Machine,
    private val useCases: MachineWritesUseCases,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(MachineWritesState(route, checkingHold = true))
    val state: StateFlow<MachineWritesState> = mutableState.asStateFlow()
    /** The machine as the screen shows it, from discovery. The plan asks the node whether it is this machine. */
    private val shown = WriteTarget(route.node, route.hostname, route.controlPlane)
    private var planJob: Job? = null
    private var followJob: Job? = null

    init {
        viewModelScope.launch { useCases.observeWriteAccess(route.cluster).collect { access -> mutableState.update { it.copy(access = access) } } }
        viewModelScope.launch {
            useCases.observeLastWrite(route.cluster, shown).collect { last -> mutableState.update { it.copy(lastWrite = last) } }
        }
        viewModelScope.launch {
            useCases.observeWriteHold(route.cluster, shown).collect { hold ->
                mutableState.update { it.copy(hold = hold, checkingHold = false) }
                adopt()
            }
        }
        // After an unlock the progress goes on from where the lock stopped it. Why a window did not open before the lock is
        // old by then: the screen that goes off can fail the prompt a moment before the lock closes it (P2-31).
        viewModelScope.launch {
            useCases.observeReloads().drop(1).collect {
                mutableState.update { it.copy(windowNotice = null) }
                follow()
            }
        }
    }

    fun onIntent(intent: WriteIntent) {
        when (intent) {
            WriteIntent.OpenWindow -> openWindow()
            WriteIntent.CloseWindow -> useCases.closeWriteWindow(route.cluster)
            WriteIntent.DismissNotice -> mutableState.update { it.copy(windowNotice = null) }
            is WriteIntent.Start -> start(intent.action)
            is WriteIntent.Type -> mutableState.update { it.copy(sheet = it.sheet?.copy(typed = intent.text)) }
            is WriteIntent.Confirm -> confirm(intent.confirmation)
            WriteIntent.DismissSheet -> {
                planJob?.cancel()
                mutableState.update { it.copy(sheet = null) }
            }
            WriteIntent.DismissProgress -> {
                // Only the view closes, however it was closed: a write that was sent is not undone, its rows are in the
                // log, and while it has no end no other may follow it (spec, "Confirm and send").
                val state = mutableState.value
                val mine = state.progress ?: return
                if (mine.result == null || (state.hold != null && mine.follow?.attempt == state.hold.attempt)) {
                    mutableState.update { it.copy(progress = it.progress?.copy(hidden = true)) }
                } else {
                    followJob?.cancel()
                    mutableState.update { it.copy(progress = null) }
                    adopt()
                }
            }
            WriteIntent.ShowProgress -> {
                if (mutableState.value.viewable == null) return
                mutableState.update { it.copy(progress = it.progress?.copy(hidden = false)) }
                if (followJob?.isActive != true) follow()
            }
        }
    }

    private fun openWindow() {
        if (mutableState.value.requestingWindow) return
        mutableState.update { it.copy(requestingWindow = true, windowNotice = null) }
        viewModelScope.launch {
            // Work of the unlocked app: a lock closes the prompt at once, as it closes the unlock prompt (P2-31).
            useCases.whileUnlocked {
                val answer = useCases.requestWriteWindow(route.cluster)
                val notice = answer.takeUnless { it is WindowRequest.Opened || it == WindowRequest.Cancelled }
                mutableState.update { it.copy(windowNotice = notice) }
            }
            mutableState.update { it.copy(requestingWindow = false) }
        }
    }

    private fun start(action: MachineActionKind) {
        if (mutableState.value.busy) return
        planJob?.cancel()
        // What is left of an earlier write is a result nobody opened; it no longer holds the actions.
        followJob?.cancel()
        mutableState.update { it.copy(sheet = WriteSheet(action), progress = null) }
        planJob = viewModelScope.launch {
            useCases.whileUnlocked {
                val plan = useCases.planMachineWrite(route.cluster, shown, action)
                mutableState.update { state -> state.copy(sheet = state.sheet?.takeIf { it.action == action }?.copy(plan = plan)) }
                awaitCancellation()
            }
            // Only a lock comes here: a sheet closed, confirmed or followed by another one cancels this job.
            mutableState.update { it.copy(sheet = null) }
        }
    }

    private fun confirm(confirmation: Confirmation) {
        val sheet = mutableState.value.sheet ?: return
        // The machine as its node described itself when the sheet was planned: its hostname is the one confirmed.
        val target = (sheet.plan as? WritePlan.Ready)?.target ?: return
        val action = when (sheet.action) {
            MachineActionKind.REBOOT -> MachineAction.Reboot
            MachineActionKind.SHUTDOWN -> MachineAction.Shutdown
        }
        planJob?.cancel()
        followJob?.cancel()
        val progress = WriteProgress(sheet.action)
        mutableState.update { it.copy(sheet = null, progress = progress) }
        viewModelScope.launch {
            val result = useCases.sendMachineWrite(route.cluster, target, action, confirmation)
            val follow = when (result) {
                is WriteResult.Accepted -> useCases.followMachineWrite.start(route.cluster, target.node, sheet.action)
                // Too: the user sees what the node does, which is the only way to find out.
                is WriteResult.Unknown -> useCases.followMachineWrite.start(sheet.action)
                is WriteResult.Refused, is WriteResult.NotSent -> null
            }
            mutableState.update { it.copy(progress = it.progress?.copy(result = result, follow = follow)) }
            follow()
            // Its view closed meanwhile, and nothing came of it: what holds the machine is another write.
            adopt()
        }
    }

    /**
     * Follows the accepted write that holds this machine when this screen does not yet: another screen sent it, perhaps
     * through another registration, or the app before it was closed. So the hold ends once the machine is seen back, and
     * the Actions offer the view of it. Its view stays closed until the user opens it.
     */
    private fun adopt() {
        val state = mutableState.value
        val hold = state.hold?.takeIf { it.accepted } ?: return
        val mine = state.progress
        if (mine != null && (!mine.hidden || mine.result == null || mine.follow?.attempt == hold.attempt)) return
        val progress = WriteProgress(hold.action, WriteResult.Accepted(""), useCases.followMachineWrite.start(hold), hidden = true)
        mutableState.update { it.copy(progress = progress) }
        follow()
    }

    /**
     * Polls the machine after an accepted write until it is back or off; again from the last state after an unlock. An
     * open view polls on when the follow runs late; behind a closed one it ends there, and the actions are free.
     */
    private fun follow() {
        val progress = mutableState.value.progress ?: return
        val from = progress.follow?.takeUnless { it.done || (progress.hidden && it.late) } ?: return
        followJob?.cancel()
        followJob = viewModelScope.launch {
            useCases.whileUnlocked {
                useCases.followMachineWrite(route.cluster, route.node, from)
                    .onEach { next -> mutableState.update { state -> state.copy(progress = state.progress?.copy(follow = next)) } }
                    .firstOrNull { it.late && mutableState.value.progress?.hidden == true }
            }
        }
    }
}
