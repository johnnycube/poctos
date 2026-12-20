package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.WriteTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * The product decisions of the writes, each in one place (spec, "Writes"). One window per cluster is the shape of
 * [WriteWindow]; no force, staged upgrade or power cycle is that `MachineAction` has no such field; refusing a write
 * that etcd's quorum or the only control plane node would not survive is `EtcdRisk.refused`.
 */
object WriteDecisions {
    /** How long a window stays open (spec, "The write window"). */
    val WINDOW_DURATION: Duration = 10.minutes

    /**
     * Every write needs the hostname typed, in full with its domain, as the list shows it. Until 0.5.1 a reboot was
     * confirmed by holding its button.
     */
    fun friction(kind: MachineActionKind, target: WriteTarget): WriteFriction = when (kind) {
        MachineActionKind.REBOOT, MachineActionKind.SHUTDOWN -> WriteFriction.TypedHostname(target.hostname)
    }

    /**
     * The friction of [kind] on [target] through [cluster], as the window and the plan decide it: the strictest of every
     * registration in [registrations] of the same server as [cluster] ([ConfirmedServer.sameServer]), so a second
     * registration of a cluster cannot be a weaker way to write (spec, "Writes").
     *
     * Every cluster counts as production today, and every write asks for the typed hostname, so each registration of a
     * server asks the same: the rule changes nothing until a registration can differ. [ofServer] takes each one's friction,
     * so such a change goes through here.
     */
    fun friction(kind: MachineActionKind, target: WriteTarget, cluster: TalosCluster, registrations: List<TalosCluster>): WriteFriction =
        // What one registration asks: the action's own friction, the same for every cluster today.
        ofServer(cluster, registrations) { friction(kind, target) }

    /** The strictest friction [frictionOf] gives any registration in [registrations] of the same server as [cluster]. */
    internal fun ofServer(
        cluster: TalosCluster,
        registrations: List<TalosCluster>,
        frictionOf: (TalosCluster) -> WriteFriction,
    ): WriteFriction =
        strictest((registrations.filter { ConfirmedServer.sameServer(cluster, it) } + cluster).map(frictionOf))

    /** The strictest of [frictions]. There is one kind today; another one needs its rank here. */
    internal fun strictest(frictions: List<WriteFriction>): WriteFriction = frictions.maxBy { friction ->
        when (friction) {
            is WriteFriction.TypedHostname -> 1
        }
    }
}

/** What the user must do before a write is sent. */
sealed interface WriteFriction {
    /** Type [hostname], exactly. */
    data class TypedHostname(val hostname: String) : WriteFriction
}

/**
 * One write as the confirmation sheet showed it: through which registration, to which machine, and what it does. The
 * confirmation carries it, and the window compares it with the write it is asked to let out.
 */
data class ShownWrite(val cluster: ClusterId, val target: WriteTarget, val action: MachineActionKind)

/**
 * Marks the constructors of every [Confirmation], and what fills the text it is made from ([TypedText.type]): only the
 * design system's confirmation sheet makes one, from the name the user typed. A feature passes a confirmation on and never
 * makes one, nor fills in the name; one that did would skip the typing.
 *
 * The compiler judges modules: the domain can name the marker and `ui-kit` has the flag, so what stands in those two is kept to the
 * one button and the one field by `WriteGateArchitectureTest`, which pins every use and every opt-in in all main code.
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
    message = "Makes a confirmation, or the typed text of one. Only ui-kit's confirmation sheet does: a feature passes on what it made.",
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CONSTRUCTOR, AnnotationTarget.FUNCTION)
internal annotation class ConfirmationMaker

/**
 * What the user did in the confirmation sheet: one confirmation, good for one write. Only ui-kit's confirmation makes
 * these, from the name the user typed; a feature passes them on. The compiler keeps the
 * makers to `ui-kit` and the domain ([ConfirmationMaker] on every constructor; the class is sealed and each kind final, none a
 * data class, whose `copy` would skip the constructor), and `WriteGateArchitectureTest` pins the one place, the sheet's button.
 * `SendMachineWrite` spends a confirmation the first time it takes it, so the same one never sends a second write.
 * [shown] is the write the sheet showed, and the only one this confirms: not another action on the same machine, not the same
 * action on another one, nor through another registration.
 * [acknowledgedUnknown] is the attempt of a previous write with an unknown outcome that the sheet named; a write after
 * one is sent only with it.
 */
sealed class Confirmation(val shown: ShownWrite, val acknowledgedUnknown: String?) {
    private val spent = MutableStateFlow(false)

    class Typed @ConfirmationMaker constructor(
        val text: String,
        shown: ShownWrite,
        acknowledgedUnknown: String? = null,
    ) : Confirmation(shown, acknowledgedUnknown) {
        override fun toString(): String = "Typed"
    }

    /**
     * Whether this confirms [write] and answers its [friction], nothing weaker. The write is the one the sheet showed, in every
     * part. A typed hostname matches exactly: no trimming, no case folding. A blank hostname is answered by nothing: typing
     * nothing confirms nothing.
     */
    fun confirms(write: ShownWrite, friction: WriteFriction): Boolean = shown == write && when (friction) {
        is WriteFriction.TypedHostname -> this is Typed && friction.hostname.isNotBlank() && text == friction.hostname
    }

    /** True the first time only. */
    internal fun spend(): Boolean = spent.compareAndSet(expect = false, update = true)
}

/**
 * What the user typed into the confirmation sheet so far. The screen that opens a sheet makes an empty one and keeps it with
 * the sheet, so a rotation does not lose the text and the end of the sheet or of the process does; it is in no saved state.
 *
 * Only the sheet's own field fills it: [type] needs [ConfirmationMaker], as a [Confirmation] does, so no screen can have the
 * name of the machine typed already, and `WriteGateArchitectureTest` pins the one call in all main code. The text belongs
 * to the one sheet it was typed in, by the very [ShownWrite] of its plan: another sheet, also one for the same write, starts
 * empty, whoever holds on to this.
 */
class TypedText {
    private class Kept(val sheet: ShownWrite, val text: String)

    private val kept = MutableStateFlow<Kept?>(null)

    /** The text typed in [sheet], empty for any other. */
    fun of(sheet: ShownWrite): String = kept.value?.takeIf { it.sheet === sheet }?.text.orEmpty()

    /** The field of [sheet] holds [text] now. */
    @ConfirmationMaker
    fun type(sheet: ShownWrite, text: String) {
        kept.value = Kept(sheet, text)
    }

    override fun toString(): String = "TypedText"
}
