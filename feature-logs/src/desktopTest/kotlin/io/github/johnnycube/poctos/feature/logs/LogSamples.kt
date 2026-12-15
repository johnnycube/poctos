package io.github.johnnycube.poctos.feature.logs

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.model.LogLine
import io.github.johnnycube.poctos.domain.model.LogMarker
import io.github.johnnycube.poctos.domain.model.LogPhase
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.navigation.Route

/** States of the log viewer for screenshots and UI tests, from the demo fixtures. */
object LogSamples {
    private val worker = Route.Machine(ClusterId("homelab"), "10.20.0.22", "talos-worker-2", controlPlane = false)
    val kubeletRoute = Route.Logs.of(worker, LogSource.Service("kubelet"))
    val kernelRoute = Route.Logs.of(worker, LogSource.Kernel)

    private fun rows(lines: List<String>, from: Long = 0): List<LogRow> =
        lines.mapIndexed { index, text -> LogRow.Line(from + index, LogLine(text)) }

    val kubelet = LogsState(
        route = kubeletRoute,
        phase = LogPhase.Following,
        rows = rows(Fixtures.serviceLog("kubelet")),
        bufferedLines = 40,
    )

    val kernel = LogsState(
        route = kernelRoute,
        phase = LogPhase.Following,
        rows = rows(Fixtures.kernelLog()),
        bufferedLines = Fixtures.kernelLog().size,
    )

    /** Paused by the user, three lines arrived since; the buffer let go of the oldest and a burst was skipped. */
    val paused: LogsState = run {
        val lines = Fixtures.serviceLog("etcd", lines = 30)
        val rows = rows(lines.take(20), from = 1_200) +
            LogRow.Marker(1_220, LogMarker.Skipped(12)) +
            rows(lines.drop(20), from = 1_221)
        LogsState(
            route = Route.Logs.of(worker, LogSource.Service("etcd")),
            phase = LogPhase.Following,
            rows = rows,
            bufferedLines = 30,
            dropped = 1_200,
            following = false,
            newLines = 3,
        )
    }

    val filtered = kubelet.copy(
        filter = "error updating",
        rows = kubelet.rows.filter { (it as LogRow.Line).line.text.contains("Error updating") },
    )

    val filteredEmpty = kubelet.copy(filter = "no such text", rows = emptyList())

    val waiting = LogsState(route = kubeletRoute)

    val quiet = LogsState(route = kubeletRoute, phase = LogPhase.Following)

    /** The stream ended; followed again later, with the marker where the gap is. */
    val ended = kernel.copy(phase = LogPhase.Ended)

    /** The node ended the stream before a single line. */
    val endedEmpty = LogsState(route = kernelRoute, phase = LogPhase.Ended)

    val followedAgain = kernel.copy(
        rows = kernel.rows + LogRow.Marker(9, LogMarker.FollowedAgain) +
            rows(listOf("kern:    info: [2026-12-08T09:30:12.000000000Z]: eth0: link up"), from = 10),
        bufferedLines = kernel.bufferedLines + 1,
    )

    val broke = kubelet.copy(phase = LogPhase.Failed(TalosFailure.Unreachable("stream reset")))

    val refused = LogsState(
        route = kubeletRoute,
        phase = LogPhase.Failed(TalosFailure.PermissionDenied("not authorized: os:operator role required")),
    )

    val localNetwork = LogsState(
        route = kubeletRoute,
        phase = LogPhase.Failed(TalosFailure.LocalNetworkDenied("10.20.0.22", LocalNetworkPermission.NOT_ASKED)),
    )

    val tlsVersion = LogsState(
        route = kubeletRoute,
        phase = LogPhase.Failed(TalosFailure.TlsVersionUnsupported(everyEndpoint = true, detail = "protocol_version")),
    )

    val lineOpen = kubelet.copy(
        selected = LogRow.Line(2, LogLine(Fixtures.serviceLog("kubelet")[2] + " " + "x".repeat(300), truncated = true)),
    )

    val copiedNewest = kubelet.copy(copied = Copied(3_000, 5_000))

    val copyRefused = kubelet.copy(copied = Copied(3_000, 5_000, refused = true))
}
