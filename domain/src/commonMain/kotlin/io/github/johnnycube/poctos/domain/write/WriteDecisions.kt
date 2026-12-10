package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.WriteTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * The product decisions of the writes, each in one place (spec, "Writes"). One window per cluster (Q64) is the shape of
 * [WriteWindow]; no force, staged upgrade or power cycle (Q68) is that `MachineAction` has no such field; refusing a write
 * that etcd's quorum or the only control plane node would not survive (Q67) is `EtcdRisk.refused`.
 */
object WriteDecisions {
    /** Decided by the owner on 8 December 2026. */
    val WINDOW_DURATION: Duration = 10.minutes

    /**
     * Decided by the owner on 8 December 2026 (Q65): a reboot is held for a second; a shutdown, which the app cannot
     * undo, needs the hostname typed, in full with its domain, as the list shows it.
     */
    fun friction(kind: MachineActionKind, target: WriteTarget): WriteFriction = when (kind) {
        MachineActionKind.REBOOT -> WriteFriction.Hold
        MachineActionKind.SHUTDOWN -> WriteFriction.TypedHostname(target.hostname)
    }

    /**
     * The friction of [kind] on [target] through [cluster], as the window and the plan decide it: the strictest of every
     * registration in [registrations] of the same server as [cluster] ([ConfirmedServer.sameServer]), so a second
     * registration of a cluster cannot be a weaker way to write (owner decision Q96, 9 December 2026; spec, "Writes").
     *
     * Every cluster counts as production today, and the friction depends on the action alone, so each registration of a
     * server asks the same: the rule changes nothing until a registration can differ. [ofServer] takes each one's friction,
     * so such a change goes through here.
     */
    fun friction(kind: MachineActionKind, target: WriteTarget, cluster: TalosCluster, registrations: List<TalosCluster>): WriteFriction =
        // What one registration asks: the action's own friction, the same for every cluster today.
        ofServer(cluster, registrations) { friction(kind, target) }

    /** The strictest friction [frictionOf] gives any registration in [registrations] of the same server as [cluster]. */
    internal fun ofServer(cluster: TalosCluster, registrations: List<TalosCluster>, frictionOf: (TalosCluster) -> WriteFriction): WriteFriction =
        strictest((registrations.filter { ConfirmedServer.sameServer(cluster, it) } + cluster).map(frictionOf))

    /** The strictest of [frictions]: a typed hostname over a hold. */
    internal fun strictest(frictions: List<WriteFriction>): WriteFriction = frictions.maxBy { friction ->
        when (friction) {
            WriteFriction.Hold -> 1
            is WriteFriction.TypedHostname -> 2
        }
    }
}

/** What the user must do before a write is sent. */
sealed interface WriteFriction {
    /** Hold the confirming button for a second. */
    data object Hold : WriteFriction

    /** Type [hostname], exactly. */
    data class TypedHostname(val hostname: String) : WriteFriction
}

/**
 * Marks the constructors of every [Confirmation]: only the design system's confirmation sheet makes one, from the
 * button the user held or the name the user typed (pock8s backlog M4-7, here P2-30). A feature passes a confirmation
 * on and never makes one; one that built a held confirmation itself would skip the hold.
 *
 * The marker is internal: no source outside `domain` can name it, so `@OptIn` of it does not compile there, and the
 * build raises a suppressed visibility error to an error. Only a compiler flag opts in: `ui-kit`'s build file, for its
 * main code, and the root build file, for every test compilation. `checkCompileClasspaths` refuses the flag in any other
 * main compilation, `WriteGateArchitectureTest` keeps it to those two build-file lines and refuses a suppression of the
 * opt-in error, which the compiler would accept, and the `checkConfirmationFence` canary compiles the forgeries in a
 * feature module and their twins in `ui-kit`.
 */
@RequiresOptIn(
    level = RequiresOptIn.Level.ERROR,
    message = "Makes a confirmation. Only ui-kit's confirmation sheet does: a feature passes on the one the sheet made.",
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CONSTRUCTOR)
internal annotation class ConfirmationMaker

/**
 * What the user did in the confirmation sheet: one confirmation, good for one write. Only ui-kit's confirmation makes
 * these, from the button the user held or the name the user typed; a feature passes them on. The compiler keeps the
 * makers to `ui-kit` ([ConfirmationMaker] on every constructor; the class is sealed and each kind final, none a data
 * class, whose `copy` would skip the constructor), and `WriteGateArchitectureTest` keeps them to its one sheet.
 * `SendMachineWrite` spends a confirmation the first time it takes it, so the same one never sends a second write.
 * [acknowledgedUnknown] is the attempt of a previous write with an unknown outcome that the sheet named; a write after
 * one is sent only with it.
 */
sealed class Confirmation(val acknowledgedUnknown: String?) {
    private val spent = MutableStateFlow(false)

    class Held @ConfirmationMaker constructor(acknowledgedUnknown: String? = null) : Confirmation(acknowledgedUnknown) {
        override fun toString(): String = "Held"
    }

    class Typed @ConfirmationMaker constructor(val text: String, acknowledgedUnknown: String? = null) : Confirmation(acknowledgedUnknown) {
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
