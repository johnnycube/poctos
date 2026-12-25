package io.github.johnnycube.poctos.feature.machines

import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeCertificateDates
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeListSortStore
import io.github.johnnycube.poctos.domain.testing.FakeLocalNetworkAccess
import io.github.johnnycube.poctos.domain.testing.FakePock8sApp
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.usecase.bridge.CheckPock8s
import io.github.johnnycube.poctos.domain.usecase.bridge.OpenInPock8s
import io.github.johnnycube.poctos.domain.usecase.cluster.CheckCertificates
import io.github.johnnycube.poctos.domain.usecase.cluster.LoadCertificateNotices
import io.github.johnnycube.poctos.domain.usecase.cluster.LoadUnusableEntries
import io.github.johnnycube.poctos.domain.usecase.cluster.RequestLocalNetworkAccess
import io.github.johnnycube.poctos.domain.usecase.list.LoadListSort
import io.github.johnnycube.poctos.domain.usecase.list.SaveListSort
import io.github.johnnycube.poctos.domain.usecase.lock.WhileUnlocked
import io.github.johnnycube.poctos.domain.usecase.machine.FindKubernetesApi
import io.github.johnnycube.poctos.domain.usecase.machine.LoadDisks
import io.github.johnnycube.poctos.domain.usecase.machine.LoadEtcdMembers
import io.github.johnnycube.poctos.domain.usecase.machine.LoadEtcdStatus
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMachine
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMachineStatus
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMembers
import io.github.johnnycube.poctos.domain.usecase.machine.LoadMounts
import io.github.johnnycube.poctos.domain.usecase.machine.LoadNetwork
import io.github.johnnycube.poctos.domain.usecase.machine.ObserveReloads
import kotlin.time.Instant

/** The clusters of the tests ([DemoTalos]) behind real use cases, with every fake reachable for scripting and checks. */
class Harness {
    val clusters = FakeClusterRepository(DemoTalos.clusters)

    /** Every session, also one opened again after a lock, answers as the clusters of the tests do. */
    val sessions = FakeClusterSessions(script = DemoTalos::script)
    val network = FakeLocalNetworkAccess()

    /** A day the demo certificates are far from their end; tests move it to see the notices. */
    val time = TestTime(Instant.parse("2026-12-05T10:00:00Z"))
    val caDates = FakeCertificateDates()

    /** The sort orders kept across restarts; outlives a ViewModel as the database outlives the process. */
    val sorts = FakeListSortStore()

    /** The pock8s on the device, with what it was told. */
    val pock8s = FakePock8sApp()
    val useCases = MachineUseCases(
        LoadMembers(sessions, clusters),
        LoadMachineStatus(sessions),
        LoadMachine(sessions),
        ObserveReloads(sessions),
        RequestLocalNetworkAccess(network, sessions),
        WhileUnlocked(sessions),
        LoadEtcdStatus(sessions),
        LoadEtcdMembers(sessions),
        LoadCertificateNotices(clusters, CheckCertificates(caDates, time)),
        LoadUnusableEntries(clusters),
        LoadDisks(sessions),
        LoadNetwork(sessions),
        LoadMounts(sessions),
        LoadListSort(sorts),
        SaveListSort(sorts),
        FindKubernetesApi(sessions),
        CheckPock8s(pock8s),
        OpenInPock8s(pock8s, sessions),
    )

    val homelab get() = sessions.session(DemoTalos.homelab.id)
}
