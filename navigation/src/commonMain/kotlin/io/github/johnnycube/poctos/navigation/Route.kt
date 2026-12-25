package io.github.johnnycube.poctos.navigation

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.LogSource
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Every place of the app. Routes are saved across process death, so they carry ids and names only, never anything a
 * cluster answered beyond what is needed to ask again, and never a credential. The serial names are fixed and short:
 * changing one changes saved state.
 */
@Serializable
sealed interface Route {
    /** The list of clusters. */
    @Serializable
    @SerialName("home")
    data object Home : Route

    /** Import a talosconfig: pick or paste, choose contexts, review. */
    @Serializable
    @SerialName("add")
    data object AddCluster : Route

    /** The app's own settings. Reached from Home. */
    @Serializable
    @SerialName("settings")
    data object Settings : Route

    /** What poctos is, who makes it and where to find it, with the way to [Licences]. Reached from Home. */
    @Serializable
    @SerialName("about")
    data object About : Route

    /** The licences of what is in the app: fonts, glyph sets, libraries. Reached from [About]. */
    @Serializable
    @SerialName("licences")
    data object Licences : Route

    /** The full texts of one entry of [Licences]. [entry] is the id of the index (`bouncycastle`), nothing else. */
    @Serializable
    @SerialName("licence")
    data class LicenceText(val entry: String) : Route

    /** The machines of one cluster. */
    @Serializable
    @SerialName("members")
    data class Members(@Serializable(with = ClusterIdSerializer::class) override val cluster: ClusterId) : ClusterRoute

    /**
     * One machine. [node] is what the `node` metadata names (its first address); [hostname] and [controlPlane] come from
     * the member list, so the screen has a title and knows whether to ask about etcd before its first answer.
     */
    @Serializable
    @SerialName("machine")
    data class Machine(
        @Serializable(with = ClusterIdSerializer::class) override val cluster: ClusterId,
        val node: String,
        val hostname: String,
        val controlPlane: Boolean,
    ) : ClusterRoute

    /**
     * One log of a machine, followed: a system service's log, [service] by its id, or the kernel log for null. It
     * carries the machine's route, so the machine can be shown beside its log and the chrome names the node. Never
     * a line of the log: routes are saved, and a log may hold a secret.
     */
    @Serializable
    @SerialName("logs")
    data class Logs(
        @Serializable(with = ClusterIdSerializer::class) override val cluster: ClusterId,
        val node: String,
        val hostname: String,
        val controlPlane: Boolean,
        val service: String? = null,
    ) : MachineChild {
        val source: LogSource get() = service?.let(LogSource::Service) ?: LogSource.Kernel

        override val machine: Machine get() = Machine(cluster, node, hostname, controlPlane)

        companion object {
            fun of(machine: Machine, source: LogSource): Logs = Logs(
                machine.cluster,
                machine.node,
                machine.hostname,
                machine.controlPlane,
                (source as? LogSource.Service)?.id,
            )
        }
    }

    /**
     * One area of a machine with a screen of its own (since 0.4): its disks, its network or its mounts. Like a log it
     * carries the machine's route, so the machine is shown beside it and the chrome names the node; nothing the node
     * answered.
     */
    @Serializable
    @SerialName("area")
    data class Area(
        @Serializable(with = ClusterIdSerializer::class) override val cluster: ClusterId,
        val node: String,
        val hostname: String,
        val controlPlane: Boolean,
        val area: MachineArea,
    ) : MachineChild {
        override val machine: Machine get() = Machine(cluster, node, hostname, controlPlane)

        companion object {
            fun of(machine: Machine, area: MachineArea): Area =
                Area(machine.cluster, machine.node, machine.hostname, machine.controlPlane, area)
        }
    }
}

/** The areas of a machine that open on their own, each as `talosctl get` shows it. The serial names are saved. */
@Serializable
enum class MachineArea {
    @SerialName("disks")
    DISKS,

    @SerialName("mounts")
    MOUNTS,

    @SerialName("network")
    NETWORK,
}

/**
 * A route opened from one machine: a log or an area. It drills from the machine, another one of the same machine
 * replaces it, and on a wide window it is shown beside the machine.
 */
sealed interface MachineChild : ClusterRoute {
    val machine: Route.Machine
}

/** A route inside one cluster. Removing the cluster drops every such route. */
sealed interface ClusterRoute : Route {
    val cluster: ClusterId
}

/** The domain stays free of serialization, so its id types are mapped here. */
object ClusterIdSerializer : KSerializer<ClusterId> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("poctos.ClusterId", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: ClusterId) = encoder.encodeString(value.value)

    override fun deserialize(decoder: Decoder): ClusterId = ClusterId(decoder.decodeString())
}
