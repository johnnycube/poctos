package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.WriteTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * The product decisions of the writes, each in one place (spec, "Writes"), so the owner's answer to an open question
 * changes one line. Question 1 (a window per cluster) is the shape of [WriteWindow]; question 3 (the typed image) lives
 * in `CheckUpgradeImage`; question 5 (no force, stage or power cycle) is that `MachineAction` has no such field.
 */
object WriteDecisions {
    /** Decided by the owner on 8 December 2026. */
    val WINDOW_DURATION: Duration = 10.minutes

    /**
     * Question 2, as recommended: a reboot is held for a second; a shutdown and an upgrade, which the app cannot undo,
     * need the hostname typed.
     */
    fun friction(kind: MachineActionKind, target: WriteTarget): WriteFriction = when (kind) {
        MachineActionKind.REBOOT -> WriteFriction.Hold
        MachineActionKind.SHUTDOWN, MachineActionKind.UPGRADE -> WriteFriction.TypedHostname(target.hostname)
    }

    /** Question 4, as recommended: a write that takes etcd below quorum, or the only control plane node, is warned about. */
    const val REFUSE_ETCD_RISK: Boolean = false
}

/** What the user must do before a write is sent. */
sealed interface WriteFriction {
    /** Hold the confirming button for a second. */
    data object Hold : WriteFriction

    /** Type [hostname], exactly. */
    data class TypedHostname(val hostname: String) : WriteFriction
}

/**
 * What the user did in the confirmation sheet: one confirmation, good for one write. Only ui-kit's confirmation makes
 * these (`WriteGateArchitectureTest`), from the button the user held or the name the user typed; a feature passes them
 * on. `SendMachineWrite` spends a confirmation the first time it takes it, so the same one never sends a second write.
 * [acknowledgedUnknown] is the attempt of a previous write with an unknown outcome that the sheet named; a write after
 * one is sent only with it.
 */
sealed class Confirmation(val acknowledgedUnknown: String?) {
    private val spent = MutableStateFlow(false)

    class Held(acknowledgedUnknown: String? = null) : Confirmation(acknowledgedUnknown) {
        override fun toString(): String = "Held"
    }

    class Typed(val text: String, acknowledgedUnknown: String? = null) : Confirmation(acknowledgedUnknown) {
        override fun toString(): String = "Typed"
    }

    /**
     * Whether this answers [friction], nothing weaker. A typed hostname matches exactly: no trimming, no case folding. A
     * blank hostname is answered by nothing: typing nothing confirms nothing.
     */
    fun answers(friction: WriteFriction): Boolean = when (friction) {
        WriteFriction.Hold -> this is Held
        is WriteFriction.TypedHostname -> this is Typed && friction.hostname.isNotBlank() && text == friction.hostname
    }

    /** True the first time only. */
    internal fun spend(): Boolean = spent.compareAndSet(expect = false, update = true)
}
