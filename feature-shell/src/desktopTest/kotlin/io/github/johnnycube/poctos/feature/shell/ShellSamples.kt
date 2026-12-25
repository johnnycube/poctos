package io.github.johnnycube.poctos.feature.shell

import io.github.johnnycube.poctos.domain.model.CertificateKind
import io.github.johnnycube.poctos.domain.model.CertificateNotice
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.RoleAdvice
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.context.ClusterBadge
import io.github.johnnycube.poctos.ui.context.ContextBarState
import io.github.johnnycube.poctos.ui.context.NodeBadge
import io.github.johnnycube.poctos.ui.context.RailState
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Shell states for the UI and screenshot tests: clusters as Home lists them. */
internal object ShellSamples {
    private val homelab = ClusterRow(
        ClusterBadge(ClusterId("homelab"), "homelab", RoleAdvice.READ_ONLY, listOf("os:reader")),
        endpoints = listOf("192.168.10.11", "192.168.10.12", "192.168.10.13"),
        nodes = listOf("192.168.10.11"),
        certificateNotAfter = Instant.parse("2027-12-01T09:00:00Z"),
    )
    private val garage = ClusterRow(
        ClusterBadge(ClusterId("garage"), "garage-admin", RoleAdvice.ADMIN, listOf("os:admin")),
        endpoints = listOf("garage.example.invalid:50000"),
        nodes = listOf("10.40.0.11"),
        certificateNotAfter = Instant.parse("2026-11-30T09:00:00Z"),
        certificateNotices = listOf(
            CertificateNotice(CertificateKind.CLIENT, Instant.parse("2026-11-30T09:00:00Z"), expired = true),
            CertificateNotice(CertificateKind.CA, Instant.parse("2027-01-02T09:00:00Z"), expired = false),
        ),
    )
    private val basement = ClusterRow(
        ClusterBadge(ClusterId("basement"), "basement", RoleAdvice.MORE_THAN_READ, listOf("os:operator")),
        endpoints = listOf("[fd00:10::11]:50000"),
        nodes = emptyList(),
        certificateNotAfter = Instant.parse("2026-12-20T09:00:00Z"),
        certificateNotices = listOf(CertificateNotice(CertificateKind.CLIENT, Instant.parse("2026-12-20T09:00:00Z"), expired = false)),
    )
    val rows = listOf(basement, garage, homelab)

    /** Endpoints written as URLs, shown as the addresses dialled, the port of each one added. */
    val behindProxy = ClusterRow(
        ClusterBadge(ClusterId("behind-proxy"), "behind-proxy", RoleAdvice.READ_ONLY, listOf("os:reader")),
        endpoints = listOf("talos-api.example.invalid:443", "talos-vip.example.invalid:443", "10.20.0.11"),
        nodes = listOf("10.20.0.11"),
        certificateNotAfter = Instant.parse("2027-12-01T09:00:00Z"),
    )

    /** The demo cluster, as `data-demo` stores it. */
    val demo = ClusterRow(
        ClusterBadge(ClusterId.DEMO, "demo", RoleAdvice.MORE_THAN_READ, listOf("os:operator"), demo = true),
        endpoints = listOf("cp-1.demo.invalid", "cp-2.demo.invalid"),
        nodes = listOf("192.0.2.11"),
        certificateNotAfter = null,
    )

    val home = ShellState(ready = true, clusters = rows, rail = RailState(rows.map { it.badge }))

    val empty = ShellState(ready = true)

    val members = home.copy(stack = DrillStack(Route.Members(homelab.badge.id)), bar = ContextBarState(homelab.badge))

    /** A machine of that cluster is open. */
    val machine = members.copy(
        stack = members.stack.push(Route.Machine(homelab.badge.id, "192.168.10.21", "talos-worker-2", controlPlane = false)),
        bar = ContextBarState(homelab.badge, NodeBadge("192.168.10.21", "talos-worker-2", controlPlane = false)),
    )

    /** Home with the demo beside clusters of one's own. */
    val homeWithDemo = (rows + demo).sortedBy { it.badge.name }
        .let { all -> home.copy(clusters = all, rail = RailState(all.map { it.badge })) }

    val demoMembers = homeWithDemo.copy(stack = DrillStack(Route.Members(ClusterId.DEMO)), bar = ContextBarState(demo.badge))

    val demoMachine = demoMembers.copy(
        stack = demoMembers.stack.push(Route.Machine(ClusterId.DEMO, "192.0.2.11", "demo-cp-1", controlPlane = true)),
        bar = ContextBarState(
            demo.badge.copy(writeWindowLeft = 9.minutes + 41.seconds),
            NodeBadge("192.0.2.11", "demo-cp-1", controlPlane = true),
        ),
    )

    val demoRemoval = homeWithDemo.copy(managing = true, confirmRemoval = demo)

    /** Home in its Manage mode: every row shows Remove. */
    val managing = home.copy(managing = true)

    /** The question is asked from the Manage mode, so Home behind it shows Remove. */
    val removal = managing.copy(confirmRemoval = homelab)
}
