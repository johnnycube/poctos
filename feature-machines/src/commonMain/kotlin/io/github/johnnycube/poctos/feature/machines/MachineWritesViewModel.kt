package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.johnnycube.poctos.domain.model.LastWrite
import io.github.johnnycube.poctos.domain.model.MachineAction
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.WriteResult
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.usecase.lock.WhileUnlocked
import io.github.johnnycube.poctos.domain.usecase.machine.ObserveReloads
import io.github.johnnycube.poctos.domain.usecase.write.CheckUpgradeImage
import io.github.johnnycube.poctos.domain.usecase.write.CloseWriteWindow
import io.github.johnnycube.poctos.domain.usecase.write.FollowMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.FollowState
import io.github.johnnycube.poctos.domain.usecase.write.ImageNote
import io.github.johnnycube.poctos.domain.usecase.write.ObserveLastWrite
import io.github.johnnycube.poctos.domain.usecase.write.ObserveWriteAccess
import io.github.johnnycube.poctos.domain.usecase.write.PlanMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.RequestWriteWindow
import io.github.johnnycube.poctos.domain.usecase.write.SendMachineWrite
import io.github.johnnycube.poctos.domain.usecase.write.WindowRequest
import io.github.johnnycube.poctos.domain.usecase.write.WriteAccess
import io.github.johnnycube.poctos.domain.usecase.write.WritePlan
import io.github.johnnycube.poctos.domain.write.Confirmation
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The use cases of a machine's writes. One holder, so the composition root passes them at once. */
class MachineWritesUseCases(
    val observeWriteAccess: ObserveWriteAccess,
    val requestWriteWindow: RequestWriteWindow,
    val closeWriteWindow: CloseWriteWindow,
    val observeLastWrite: ObserveLastWrite,
    val planMachineWrite: PlanMachineWrite,
    val checkUpgradeImage: CheckUpgradeImage,
    val sendMachineWrite: SendMachineWrite,
    val followMachineWrite: FollowMachineWrite,
    val observeReloads: ObserveReloads,
    val whileUnlocked: WhileUnlocked,
)

/** The confirmation sheet of one write. [plan] is null while it is prepared. */
@Immutable
data class WriteSheet(
    val action: MachineActionKind,
    val plan: WritePlan? = null,
    /** The installer image of an upgrade, as typed or pasted; never filled in by poctos. */
    val image: String = "",
    val imageNotes: List<ImageNote> = emptyList(),
) {
    /** Whether everything the sheet needs is there; the friction is checked by the confirmation itself. */
    val complete: Boolean get() = plan is WritePlan.Ready && (action != MachineActionKind.UPGRADE || SendMachineWrite.isImage(image.trim()))
}

/** A write on its way and after: [result] is null while it is sent, [follow] runs once the node accepted it. */
@Immutable
data class WriteProgress(
    val action: MachineActionKind,
    val image: String? = null,
    val result: WriteResult? = null,
    val follow: FollowState? = null,
) {
    /** After an upgrade, the release the image named; null when its tag says none. */
    val expectedRelease: String? get() = image?.let(CheckUpgradeImage::releaseOf)

    /** After an upgrade that is back: whether it runs the release of the image. Null while unknown. */
    val upgraded: Boolean?
        get() {
            val expected = expectedRelease ?: return null
            val running = (follow?.version as? Outcome.Success)?.value?.tag ?: return null
            return CheckUpgradeImage.sameRelease(running, expected)
        }
}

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
) {
    /** A write to this machine is under way or followed: its actions are disabled until the progress view closes. */
    val busy: Boolean get() = progress != null
}

sealed interface WriteIntent {
    data object OpenWindow : WriteIntent

    data object CloseWindow : WriteIntent

    data object DismissNotice : WriteIntent

    data class Start(val action: MachineActionKind) : WriteIntent

    data class Image(val text: String) : WriteIntent

    /** Made only by ui-kit's `WriteConfirmation`. */
    data class Confirm(val confirmation: Confirmation) : WriteIntent

    data object DismissSheet : WriteIntent

    data object DismissProgress : WriteIntent
}

/**
 * The Actions of one machine (spec, "Writes"): the write window, the three writes, their confirmation sheets and the
 * progress after one. Every step is a use case; this only keeps what the screen shows.
 *
 * The send runs in the ViewModel's scope and not in `WhileUnlocked`: `SendMachineWrite` finishes what it started
 * however it is cancelled, and a lock voids a ticket that was not sent yet. The progress polls inside `WhileUnlocked`,
 * since it reads, and starts again from where it was after an unlock. Nothing here repeats a write.
 */
class MachineWritesViewModel(
    private val route: Route.Machine,
    private val useCases: MachineWritesUseCases,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(MachineWritesState(route))
    val state: StateFlow<MachineWritesState> = mutableState.asStateFlow()
    /** The machine as the screen shows it, from discovery. The plan asks the node whether it is this machine. */
    private val shown = WriteTarget(route.node, route.hostname, route.controlPlane)
    private var planJob: Job? = null
    private var followJob: Job? = null

    init {
        viewModelScope.launch { useCases.observeWriteAccess(route.cluster).collect { access -> mutableState.update { it.copy(access = access) } } }
        viewModelScope.launch {
            useCases.observeLastWrite(route.cluster, route.node).collect { last -> mutableState.update { it.copy(lastWrite = last) } }
        }
        // After an unlock the progress goes on from where the lock stopped it.
        viewModelScope.launch { useCases.observeReloads().drop(1).collect { follow() } }
    }

    fun onIntent(intent: WriteIntent) {
        when (intent) {
            WriteIntent.OpenWindow -> openWindow()
            WriteIntent.CloseWindow -> useCases.closeWriteWindow(route.cluster)
            WriteIntent.DismissNotice -> mutableState.update { it.copy(windowNotice = null) }
            is WriteIntent.Start -> start(intent.action)
            is WriteIntent.Image -> mutableState.update { state ->
                val sheet = state.sheet ?: return@update state
                val running = ((sheet.plan as? WritePlan.Ready)?.currentVersion as? Outcome.Success)?.value?.tag
                state.copy(sheet = sheet.copy(image = intent.text, imageNotes = useCases.checkUpgradeImage(intent.text, running)))
            }
            is WriteIntent.Confirm -> confirm(intent.confirmation)
            WriteIntent.DismissSheet -> {
                planJob?.cancel()
                mutableState.update { it.copy(sheet = null) }
            }
            WriteIntent.DismissProgress -> {
                // Only the view closes: a write that was sent is not undone, and its rows are in the log.
                followJob?.cancel()
                mutableState.update { it.copy(progress = null) }
            }
        }
    }

    private fun openWindow() {
        if (mutableState.value.requestingWindow) return
        mutableState.update { it.copy(requestingWindow = true, windowNotice = null) }
        viewModelScope.launch {
            val answer = useCases.requestWriteWindow(route.cluster)
            val notice = answer.takeUnless { it is WindowRequest.Opened || it == WindowRequest.Cancelled }
            mutableState.update { it.copy(requestingWindow = false, windowNotice = notice) }
        }
    }

    private fun start(action: MachineActionKind) {
        if (mutableState.value.busy) return
        planJob?.cancel()
        mutableState.update { it.copy(sheet = WriteSheet(action)) }
        planJob = viewModelScope.launch {
            useCases.whileUnlocked {
                val plan = useCases.planMachineWrite(route.cluster, shown, action)
                mutableState.update { state -> state.copy(sheet = state.sheet?.takeIf { it.action == action }?.copy(plan = plan)) }
            }
        }
    }

    private fun confirm(confirmation: Confirmation) {
        val sheet = mutableState.value.sheet ?: return
        if (!sheet.complete) return
        // The machine as its node described itself when the sheet was planned: its hostname is the one confirmed.
        val target = (sheet.plan as? WritePlan.Ready)?.target ?: return
        val image = sheet.image.trim()
        val action = when (sheet.action) {
            MachineActionKind.REBOOT -> MachineAction.Reboot
            MachineActionKind.SHUTDOWN -> MachineAction.Shutdown
            MachineActionKind.UPGRADE -> MachineAction.Upgrade(image)
        }
        planJob?.cancel()
        followJob?.cancel()
        val progress = WriteProgress(sheet.action, image.takeIf { action is MachineAction.Upgrade })
        mutableState.update { it.copy(sheet = null, progress = progress) }
        viewModelScope.launch {
            val result = useCases.sendMachineWrite(route.cluster, target, action, confirmation)
            // After an unknown outcome too: the user sees what the node does, which is the only way to find out.
            val sent = result is WriteResult.Accepted || result is WriteResult.Unknown
            val follow = if (sent) useCases.followMachineWrite.start(sheet.action) else null
            mutableState.update { it.copy(progress = progress.copy(result = result, follow = follow)) }
            follow()
        }
    }

    /** Polls the machine after an accepted write until it is back or off; again from the last state after an unlock. */
    private fun follow() {
        val from = mutableState.value.progress?.follow?.takeUnless { it.done } ?: return
        followJob?.cancel()
        followJob = viewModelScope.launch {
            useCases.whileUnlocked {
                useCases.followMachineWrite(route.cluster, route.node, from).collect { next ->
                    mutableState.update { state -> state.copy(progress = state.progress?.copy(follow = next)) }
                }
            }
        }
    }
}
