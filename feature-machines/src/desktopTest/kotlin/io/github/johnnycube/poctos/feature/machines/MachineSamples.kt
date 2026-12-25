package io.github.johnnycube.poctos.feature.machines

import io.github.johnnycube.poctos.domain.model.CertificateKind
import io.github.johnnycube.poctos.domain.model.CertificateNotice
import io.github.johnnycube.poctos.domain.model.Disk
import io.github.johnnycube.poctos.domain.model.EtcdDetail
import io.github.johnnycube.poctos.domain.model.KubernetesApi
import io.github.johnnycube.poctos.domain.model.KubernetesServer
import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.model.MachineDetail
import io.github.johnnycube.poctos.domain.model.Mount
import io.github.johnnycube.poctos.domain.model.NetworkDetail
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.Pock8sState
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.status.TalosHealth
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeMachine
import io.github.johnnycube.poctos.domain.testing.TalosCall
import io.github.johnnycube.poctos.navigation.MachineArea
import io.github.johnnycube.poctos.navigation.Route
import kotlin.time.Instant

/** Screen states built from the clusters of the tests ([DemoTalos]), not from the demo cluster of the app. */
internal object MachineSamples {
    private val homelab = DemoTalos.homelabMachines()

    private fun row(machine: FakeMachine, status: NodeStatus? = null) =
        MemberRow(machine.member, status ?: NodeStatus.Known(TalosHealth.of(machine.status)))

    val members = MembersState(
        loading = false,
        rows = listOf(
            row(homelab[0]),
            row(homelab[1]),
            row(homelab[2], NodeStatus.Failed(TalosFailure.Unreachable("dial tcp 10.20.0.13:50000: connect: no route to host"))),
            row(homelab[3], NodeStatus.Loading),
            row(homelab[4]),
        ),
        // As the list asks: every control plane for its etcd status, the one out of reach failing as its row does.
        etcd = mapOf(
            homelab[0].member.node to Outcome.Success(homelab[0].etcdStatus!!),
            homelab[1].member.node to Outcome.Success(homelab[1].etcdStatus!!),
            homelab[2].member.node to Outcome.Failure(TalosFailure.Unreachable("dial tcp 10.20.0.13:50000: connect: no route to host")),
        ),
        etcdMembers = homelab[0].member to Outcome.Success(homelab[0].etcdMembers),
    )

    /**
     * What the list says above the machines: a client certificate inside the warning period, a CA that has expired,
     * and a worker still on the older release, as during an upgrade.
     */
    val membersNotices = members.copy(
        rows = members.rows.map { row ->
            if (row.member.hostname == "talos-worker-2") row.copy(member = row.member.copy(operatingSystem = "Talos (v1.14.6)")) else row
        },
        certificates = listOf(
            CertificateNotice(CertificateKind.CA, Instant.parse("2026-12-01T09:00:00Z"), expired = true),
            CertificateNotice(CertificateKind.CLIENT, Instant.parse("2026-12-20T09:00:00Z"), expired = false),
        ),
    )

    /** A cluster where every machine answered ready and etcd is healthy: the health says so in one line. */
    val membersHealthy = members.copy(
        rows = homelab.take(4).map { row(it) },
        etcd = homelab.take(3).associate { it.member.node to Outcome.Success(it.etcdStatus!!) },
    )

    /** The way to pock8s above a healthy cluster's machines. */
    val bridge = Pock8sBridge(Pock8sState.READY, KubernetesApi.ClusterEndpoint(KubernetesServer.of("k8s.homelab.example", 6443)!!))
    val membersBridge = membersHealthy.copy(bridge = bridge)

    /** Only the certificate notice below a list that failed, since an expired certificate is often why. */
    val membersCertificateExpired = MembersState(
        loading = false,
        failure = TalosFailure.Unauthenticated,
        certificates = listOf(CertificateNotice(CertificateKind.CLIENT, Instant.parse("2026-12-01T09:00:00Z"), expired = true)),
    )

    val membersSelected = members.copy(selectedNode = homelab[4].member.node)

    /** Sorted by status, as the ViewModel hands it over: the machines that need attention first. */
    val membersByStatus = MemberSort(MemberColumn.STATUS).let { members.copy(sort = it, rows = it.sorted(members.rows)) }

    /** More machines than a window holds, for scrolling. */
    val manyRows: List<MemberRow> = (1..40).map { n ->
        val machine = homelab[3]
        row(machine.copy(member = machine.member.copy(id = "worker-$n", hostname = "talos-worker-$n", addresses = listOf("10.20.1.$n"))))
    }
    val membersLoading = MembersState()
    val membersFailed = MembersState(loading = false, failure = TalosFailure.Unreachable("connection refused"))

    /** As long as the sentence gets: every node the talosconfig may name for the list, and the advice. */
    val membersNoNodeAnswered = MembersState(
        loading = false,
        failure = TalosFailure.NoNodeAnswered((11..15).map { "10.20.0.$it" }, TalosFailure.Unreachable("no route to host")),
    )

    /** The rows of the answer before, with one machine in trouble. */
    val membersRefreshFailed = members.copy(failure = TalosFailure.Unreachable("connection refused"), bridge = bridge)
    val membersTlsVersion = MembersState(
        loading = false,
        failure = TalosFailure.TlsVersionUnsupported(
            everyEndpoint = true,
            detail = "10.20.0.11:50000 does not speak TLS 1.3, the only version this client accepts",
        ),
    )

    /** The endpoint is a load balancer whose name apid's certificate lacks; the names come from the certificate. */
    val membersNameMismatch = MembersState(
        loading = false,
        failure = TalosFailure.ServerNameMismatch(
            host = "k8s-lb.example.invalid",
            certificateNames = listOf("talos-cp-1", "10.20.0.11", "fd00:20::11", "127.0.0.1", "::1"),
            everyEndpoint = true,
        ),
    )
    val membersLocalNetwork = MembersState(
        loading = false,
        failure = TalosFailure.LocalNetworkDenied("10.20.0.11", LocalNetworkPermission.NOT_ASKED),
    )
    val membersEmpty = MembersState(loading = false)

    /** The member list refused for the certificate's roles: not an error to retry away, said as such. */
    val membersDenied = MembersState(
        loading = false,
        failure = TalosFailure.PermissionDenied("rpc error: code = PermissionDenied desc = not authorized"),
    )

    /** The refused list with the certificate notice below it: an expired certificate is often why the roles refuse. */
    val membersDeniedWithNotices = membersDenied.copy(
        certificates = listOf(CertificateNotice(CertificateKind.CLIENT, Instant.parse("2026-12-01T09:00:00Z"), expired = true)),
    )

    private fun detail(machine: FakeMachine, controlPlane: Boolean): MachineDetail {
        fun <T> call(call: TalosCall, value: T): Outcome<T> = machine.failures[call]?.let { Outcome.Failure(it) } ?: Outcome.Success(value)
        return MachineDetail(
            version = call(TalosCall.VERSION, machine.version),
            status = call(TalosCall.MACHINE_STATUS, machine.status),
            services = call(TalosCall.SERVICES, machine.services),
            memory = call(TalosCall.MEMORY, machine.memory),
            load = call(TalosCall.LOAD, machine.load),
            etcd = if (controlPlane) {
                EtcdDetail(call(TalosCall.ETCD_MEMBERS, machine.etcdMembers), call(TalosCall.ETCD_STATUS, machine.etcdStatus!!))
            } else {
                null
            },
        )
    }

    private fun route(machine: FakeMachine) =
        Route.Machine(DemoTalos.homelab.id, machine.member.node, machine.member.hostname, machine.member.machineType.isControlPlane)

    val controlPlane = MachineState(route(homelab[1]), loading = false, detail = detail(homelab[1], controlPlane = true))

    /** A hostname as a cloud or a naming scheme makes them: longer than a phone is wide. */
    const val LONG_HOSTNAME = "talos-prod-eu-central-1-controlplane-03"
    val longHostname = controlPlane.copy(route = controlPlane.route.copy(hostname = LONG_HOSTNAME))

    /** No hyphen and no dot to break at: the line breaks where it is full. */
    val unbrokenHostname = controlPlane.copy(
        route = controlPlane.route.copy(hostname = "ip10020030040computeeucentral1internalexamplecloudnode"),
    )

    /** More than the title's ten lines hold on a phone: the name of a machine is whatever the machine says. */
    val endlessHostname = controlPlane.copy(route = controlPlane.route.copy(hostname = "node-" + "0123456789abcdef-".repeat(18)))

    /** A worker whose kubelet is unhealthy and whose memory call was refused: the rest still shows. */
    val troubledWorker = homelab[4].copy(failures = mapOf(TalosCall.MEMORY to TalosFailure.PermissionDenied("not authorized")))
        .let { MachineState(route(it), loading = false, detail = detail(it, controlPlane = false)) }

    /** The garage control plane with an etcd alarm, and a refused etcd member list. */
    val etcdTrouble = DemoTalos.garageMachines()[0].let { machine ->
        val failing = machine.copy(failures = mapOf(TalosCall.ETCD_MEMBERS to TalosFailure.PermissionDenied("not authorized")))
        MachineState(
            Route.Machine(DemoTalos.garage.id, machine.member.node, machine.member.hostname, controlPlane = true),
            loading = false,
            detail = detail(failing, controlPlane = true),
        )
    }

    /**
     * The last refresh failed with a TLS message of about the 300 characters the gateway lets through; the parts keep the
     * answers of the one before. Its end names what to fix, so it must be shown.
     */
    const val REFRESH_FAILURE_END = "not signed by the CA of this cluster's talosconfig"
    const val LONG_SERVER_MESSAGE: String = "rpc error: code = Unavailable desc = connection error: desc = \"transport: " +
        "authentication handshake failed: tls: failed to verify certificate: x509: certificate signed by unknown authority\" " +
        "at 10.20.0.12:50000; it expired on 2026-11-30 and was " + REFRESH_FAILURE_END
    val refreshFailed = controlPlane.copy(failure = TalosFailure.Server("Unavailable", LONG_SERVER_MESSAGE))

    /** A machine whose status call was refused with a message as long as the gateway lets through. */
    val membersLongFailure = members.copy(
        rows = members.rows.map { row ->
            val failure = TalosFailure.PermissionDenied(LONG_SERVER_MESSAGE)
            if (row.member.hostname == "talos-cp-3") row.copy(status = NodeStatus.Failed(failure)) else row
        },
    )

    /** Every part refused for the TLS version on every endpoint, with "Every 30 s" on: it says that it is paused. */
    val tlsVersionPaused = homelab[0].let { machine ->
        val failure = TalosFailure.TlsVersionUnsupported(everyEndpoint = true, "10.20.0.11:50000 does not speak TLS 1.3")
        val failing = machine.copy(failures = TalosCall.entries.associateWith { failure })
        MachineState(route(failing), loading = false, detail = detail(failing, controlPlane = true), autoRefresh = true)
    }

    private fun oddlyNamed(id: String, hostname: String) =
        FakeMachine(homelab[4].member.copy(id = id, hostname = hostname, addresses = emptyList()), status = homelab[3].status)

    /**
     * Discovery lists machines that no call can name, one without a hostname, beside two that answer; and the talosconfig was stored
     * with an endpoint in a short form and two nodes in one entry.
     */
    val membersUnaskable = MembersState(
        loading = false,
        rows = listOf(row(homelab[0]), row(homelab[3])) +
            listOf("", "knöten", "a,b").map { row(oddlyNamed("odd-$it", it), NodeStatus.Failed(TalosFailure.UnaskableNode)) },
        etcd = mapOf(homelab[0].member.node to Outcome.Success(homelab[0].etcdStatus!!)),
        etcdMembers = homelab[0].member to Outcome.Success(homelab[0].etcdMembers.take(1)),
        unusableEntries = listOf("10.20.256", "10.20.0.12,10.20.0.13"),
    )

    /** A machine without a hostname and an address: nothing can be asked of it. */
    val unaskable = oddlyNamed("odd", "").let { machine ->
        val failing = machine.copy(failures = TalosCall.entries.associateWith { TalosFailure.UnaskableNode })
        MachineState(route(failing), loading = false, detail = detail(failing, controlPlane = false))
    }

    /** A control plane node that is off: its calls end in both ways a connection does, each with its own detail. */
    val down = homelab[0].let { machine ->
        val failures = TalosCall.entries.withIndex().associate { (index, call) ->
            call to if (index % 2 == 0) TalosFailure.Timeout else TalosFailure.Unreachable("dial tcp 10.20.0.11:50000, try $index")
        }
        val failing = machine.copy(failures = failures)
        MachineState(route(failing), loading = false, detail = detail(failing, controlPlane = true))
    }

    /** The worker with its network open beside it: the row of the open area is selected, as a log's. */
    val troubledWorkerNetworkOpen = troubledWorker.copy(openArea = MachineArea.NETWORK)

    private val workerArea = { area: MachineArea -> Route.Area.of(troubledWorker.route, area) }
    val disks =
        AreaState(
            workerArea(MachineArea.DISKS),
            loading = false,
            content = AreaContent.Disks(Outcome.Success(Shown.of(homelab[4].disks, Disk::id))),
        )
    val network = AreaState(
        workerArea(MachineArea.NETWORK),
        loading = false,
        content = AreaContent.Network.of(NetworkDetail(Outcome.Success(homelab[4].links), Outcome.Success(homelab[4].addresses))),
    )
    val mounts =
        AreaState(
            workerArea(MachineArea.MOUNTS),
            loading = false,
            content = AreaContent.Mounts(Outcome.Success(Shown.of(homelab[4].mounts, Mount::id))),
        )

    /** The addresses refused for the certificate's roles: the links still show. */
    val networkAddressesRefused = network.copy(
        content = AreaContent.Network.of(
            NetworkDetail(Outcome.Success(homelab[4].links), Outcome.Failure(TalosFailure.PermissionDenied("not authorized"))),
        ),
    )

    /** An older Talos without mount statuses: said calmly, in the list's place. */
    val mountsUnknownType = mounts.copy(
        content = AreaContent.Mounts(Outcome.Failure(TalosFailure.UnknownResourceType("MountStatuses.block.talos.dev"))),
    )
    val disksNone = disks.copy(content = AreaContent.Disks(Outcome.Success(Shown.of(emptyList(), Disk::id))))

    /** A machine in maintenance mode: links, but no address on any of them yet. */
    val networkNoAddresses = network.copy(
        content = AreaContent.Network.of(NetworkDetail(Outcome.Success(homelab[4].links), Outcome.Success(emptyList()))),
    )
    val areaLoading = AreaState(workerArea(MachineArea.DISKS))

    val loading = MachineState(route(homelab[0]))
    val failed = MachineState(route(homelab[0]), loading = false, failure = TalosFailure.VaultLocked)
}
