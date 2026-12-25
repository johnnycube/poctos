package io.github.johnnycube.poctos.feature.shell

import androidx.lifecycle.SavedStateHandle
import io.github.johnnycube.poctos.domain.model.CertificateKind
import io.github.johnnycube.poctos.domain.model.CertificateNotice
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.RoleAdvice
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeCertificateDates
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeLocalDatabase
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.cluster.AcknowledgeClusterListLoss
import io.github.johnnycube.poctos.domain.usecase.cluster.AddDemoCluster
import io.github.johnnycube.poctos.domain.usecase.cluster.CheckCertificates
import io.github.johnnycube.poctos.domain.usecase.cluster.ObserveClusterListLoss
import io.github.johnnycube.poctos.domain.usecase.cluster.ObserveClusters
import io.github.johnnycube.poctos.domain.usecase.cluster.RemoveCluster
import io.github.johnnycube.poctos.domain.usecase.write.ObserveWriteWindows
import io.github.johnnycube.poctos.domain.write.OpenWriteWindow
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import io.github.johnnycube.poctos.domain.write.WriteWindow
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.MachineArea
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.context.NodeBadge
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class ShellViewModelTest {
    private val lab = Fixtures.cluster(id = "lab", name = "homelab")
    private val garage = Fixtures.cluster(id = "garage", name = "garage", roles = Fixtures.roles(TalosRole.ADMIN))
    private val clusters = FakeClusterRepository(listOf(lab, garage))
    private val vault = FakeCredentialVault()
    private val sessions = FakeClusterSessions()
    private val time = TestTime(Instant.parse("2026-12-05T10:00:00Z"))
    private val caDates = FakeCertificateDates()

    private var database = FakeLocalDatabase()
    private val reauth = FakeReauth()
    private var authority: TestWriteAuthority? = null

    private fun TestScope.viewModel(saved: SavedStateHandle = SavedStateHandle()) = ShellViewModel(
        saved,
        ShellUseCases(
            ObserveClusters(clusters),
            RemoveCluster(clusters, vault, sessions, window()),
            CheckCertificates(caDates, time),
            ObserveWriteWindows(window()),
            ObserveClusterListLoss(database),
            AcknowledgeClusterListLoss(database),
            addDemo(),
        ),
        UnconfinedTestDispatcher(testScheduler),
        CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
    )

    /** Makes storing the demo wait or fail. */
    private var saving: suspend () -> Unit = {}

    private fun addDemo() = AddDemoCluster(
        object : ClusterRepository by clusters {
            override suspend fun save(cluster: TalosCluster) {
                saving()
                clusters.save(cluster)
            }
        },
        { Fixtures.cluster(id = ClusterId.DEMO.value, name = "demo").copy(addedAt = it) },
        time,
    )

    /** Only a person adds it: an empty app stays empty until they ask. */
    @Test
    fun theDemoIsAddedWhenAskedForAndOpens() = runTest {
        clusters.remove(lab.id)
        clusters.remove(garage.id)
        val shell = viewModel()
        advanceUntilIdle()
        assertTrue(clusters.all.isEmpty())
        assertTrue(shell.state.value.offersDemo)
        shell.onIntent(ShellIntent.TryDemo)
        assertEquals(listOf(ClusterId.DEMO), clusters.all.map { it.id })
        val state = shell.state.value
        assertEquals(Route.Members(ClusterId.DEMO), state.stack.top)
        assertEquals(true, state.bar.cluster?.demo)
        assertFalse(state.offersDemo, "it is there, so it is not offered")
        shell.onIntent(ShellIntent.RequestRemoval(ClusterId.DEMO))
        shell.onIntent(ShellIntent.ConfirmRemoval)
        assertTrue(shell.state.value.offersDemo)
        assertEquals(Route.Home, shell.state.value.stack.top)
    }

    /** By the id alone: a cluster of one's own that is called demo is no demo. */
    @Test
    fun onlyTheDemosBadgeSaysDemo() = runTest {
        clusters.save(Fixtures.cluster(id = "mine", name = "demo", endpoints = listOf("cp-1.demo.invalid")))
        val shell = viewModel()
        assertTrue(shell.state.value.clusters.none { it.badge.demo })
        assertTrue(shell.state.value.offersDemo)
    }

    @Test
    fun aDemoThatCouldNotBeStoredIsSaidUntilSomethingElseIsDone() = runTest {
        val shell = viewModel()
        shell.onIntent(ShellIntent.AddCluster)
        saving = { error("disk full") }
        shell.onIntent(ShellIntent.TryDemo)
        assertTrue(shell.state.value.demoFailed)
        assertEquals(Route.AddCluster, shell.state.value.stack.top)
        shell.onIntent(ShellIntent.GoHome)
        assertFalse(shell.state.value.demoFailed)
        saving = {}
        shell.onIntent(ShellIntent.TryDemo)
        assertFalse(shell.state.value.demoFailed)
        assertEquals(Route.Members(ClusterId.DEMO), shell.state.value.stack.top)
    }

    @Test
    fun aSecondTapWhileTheDemoIsStoredAsksForNothingNew() = runTest {
        val stored = CompletableDeferred<Unit>()
        var saves = 0
        saving = {
            saves++
            stored.await()
        }
        val shell = viewModel()
        repeat(3) { shell.onIntent(ShellIntent.TryDemo) }
        stored.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, saves)
        assertEquals(Route.Members(ClusterId.DEMO), shell.state.value.stack.top)
    }

    @Test
    fun homeListsTheClustersWithWhatTheirIdentityMayDo() = runTest {
        val shell = viewModel()
        val state = shell.state.value
        assertTrue(state.ready)
        assertEquals(listOf("garage", "homelab"), state.clusters.map { it.badge.name })
        assertEquals(listOf(RoleAdvice.ADMIN, RoleAdvice.READ_ONLY), state.clusters.map { it.badge.advice })
        assertEquals(listOf("os:reader"), state.clusters[1].badge.roles)
        assertEquals(emptyList(), state.clusters[1].certificateNotices)
        assertNull(state.bar.cluster)
        assertFalse(state.consumesBack)
    }

    /**
     * An endpoint stored as a URL is shown as the address poctos dials, `https://cp-1.lab` as `cp-1.lab:443`, so a
     * cluster stored when poctos dialled it at 50000 shows the change; the others as stored.
     */
    @Test
    fun homeShowsTheAddressDialledForAnEndpointWrittenAsAUrl() = runTest {
        clusters.save(
            Fixtures.cluster(id = "urls", name = "urls", endpoints = listOf("https://cp-1.lab", "https://[fd00::1]:50000/", "10.0.0.3")),
        )
        val row = viewModel().state.value.clusters.single { it.badge.name == "urls" }
        assertEquals(listOf("cp-1.lab:443", "[fd00::1]:50000", "10.0.0.3"), row.endpoints)
    }

    /** A cluster stored with an endpoint that is no address, before the import refused it, keeps its row and shows it as stored. */
    @Test
    fun homeKeepsAClusterWhoseEndpointIsNoAddress() = runTest {
        clusters.save(Fixtures.cluster(id = "old", name = "old", endpoints = listOf("cp..lab", "https://::::", "10.1")))
        val row = viewModel().state.value.clusters.single { it.badge.name == "old" }
        assertEquals(listOf("cp..lab", "https://::::", "10.1"), row.endpoints)
    }

    /** The notices are worked out apart from the rows; until then a row has none, not "none to say". */
    @Test
    fun aRowHasNoNoticesUntilTheyAreKnown() = runTest {
        val computation = StandardTestDispatcher(testScheduler)
        val shell = ShellViewModel(
            SavedStateHandle(),
            ShellUseCases(
                ObserveClusters(clusters),
                RemoveCluster(clusters, vault, sessions, window()),
                CheckCertificates(caDates, time),
                ObserveWriteWindows(window()),
                ObserveClusterListLoss(database),
                AcknowledgeClusterListLoss(database),
                addDemo(),
            ),
            computation,
            CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
        )
        assertEquals(listOf(null, null), shell.state.value.clusters.map { it.certificateNotices })
        advanceUntilIdle()
        assertEquals(listOf(emptyList<CertificateNotice>(), emptyList()), shell.state.value.clusters.map { it.certificateNotices })
    }

    @Test
    fun anExpiredCertificateIsFlagged() = runTest {
        val shell = viewModel()
        time.jumpWallClock(Instant.parse("2028-01-01T00:00:00Z"))
        clusters.save(lab.copy(name = "homelab-2"))
        assertEquals(
            listOf(CertificateNotice(CertificateKind.CLIENT, lab.identity.notAfter!!, expired = true)),
            shell.state.value.clusters.first { it.badge.id == lab.id }.certificateNotices,
        )
    }

    /** With a fixed clock: nothing before the warning period, a warning inside it, for the CA 90 days ahead. */
    @Test
    fun aCertificateOrCaThatExpiresSoonIsAWarning() = runTest {
        val caNotAfter = Instant.parse("2026-12-30T00:00:00Z")
        caDates.byPem = mapOf(lab.caPem to caNotAfter)
        time.jumpWallClock(Instant.parse("2026-09-30T00:00:00Z"))
        val shell = viewModel()
        assertEquals(emptyList(), shell.state.value.clusters.first { it.badge.id == lab.id }.certificateNotices)
        time.jumpWallClock(Instant.parse("2026-10-01T00:00:00Z"))
        clusters.save(lab.copy(name = "homelab-2"))
        assertEquals(
            listOf(CertificateNotice(CertificateKind.CA, caNotAfter, expired = false)),
            shell.state.value.clusters.first { it.badge.id == lab.id }.certificateNotices,
        )
    }

    @Test
    fun openingAClusterShowsItInTheChromeAndAMachineAddsTheNode() = runTest {
        val shell = viewModel()
        shell.onIntent(ShellIntent.OpenCluster(lab.id))
        assertEquals(DrillStack(Route.Members(lab.id)), shell.state.value.stack)
        assertEquals("homelab", shell.state.value.bar.cluster?.name)
        assertNull(shell.state.value.bar.node)

        shell.navigator.drill(Route.Machine(lab.id, "192.168.10.11", "talos-cp-1", controlPlane = true))
        assertEquals(NodeBadge("192.168.10.11", "talos-cp-1", controlPlane = true), shell.state.value.bar.node)

        shell.navigator.replaceTop(Route.Machine(lab.id, "192.168.10.21", "talos-worker-1", controlPlane = false))
        assertEquals(2, shell.state.value.stack.size)
        assertEquals("talos-worker-1", shell.state.value.bar.node?.hostname)

        // A log of the machine keeps its node in the chrome, and so does an area.
        shell.navigator.drill(Route.Logs(lab.id, "192.168.10.21", "talos-worker-1", controlPlane = false, service = "kubelet"))
        assertEquals(NodeBadge("192.168.10.21", "talos-worker-1", controlPlane = false), shell.state.value.bar.node)
        shell.navigator.replaceTop(Route.Area(lab.id, "192.168.10.21", "talos-worker-1", controlPlane = false, MachineArea.MOUNTS))
        assertEquals(NodeBadge("192.168.10.21", "talos-worker-1", controlPlane = false), shell.state.value.bar.node)
    }

    @Test
    fun backPopsThenGoesHomeThenLetsTheAppClose() = runTest {
        val shell = viewModel()
        shell.onIntent(ShellIntent.OpenCluster(lab.id))
        shell.navigator.drill(Route.Machine(lab.id, "n", "h", controlPlane = false))
        assertTrue(shell.back())
        assertEquals(Route.Members(lab.id), shell.state.value.stack.top)
        assertTrue(shell.back())
        assertEquals(Route.Home, shell.state.value.stack.top)
        assertFalse(shell.back())
    }

    @Test
    fun addClusterIsOneLevelAboveWhereTheUserWas() = runTest {
        val shell = viewModel()
        shell.onIntent(ShellIntent.AddCluster)
        shell.onIntent(ShellIntent.AddCluster)
        assertEquals(DrillStack(Route.Home).push(Route.AddCluster), shell.state.value.stack)
        shell.onIntent(ShellIntent.Back)
        assertEquals(DrillStack(Route.Home), shell.state.value.stack)
    }

    @Test
    fun removingAClusterAsksFirstThenDropsItAndEveryRouteInIt() = runTest {
        val shell = viewModel()
        shell.onIntent(ShellIntent.OpenCluster(lab.id))
        shell.onIntent(ShellIntent.RequestRemoval(lab.id))
        assertEquals(lab.id, shell.state.value.confirmRemoval?.badge?.id)
        assertTrue(shell.back(), "back closes the question")
        assertNull(shell.state.value.confirmRemoval)
        assertEquals(1, clusters.all.count { it.id == lab.id })

        shell.onIntent(ShellIntent.RequestRemoval(lab.id))
        shell.onIntent(ShellIntent.ConfirmRemoval)
        assertEquals(listOf(garage.id), clusters.all.map { it.id })
        assertTrue(lab.vaultRef in vault.deleted)
        assertEquals(DrillStack(Route.Home), shell.state.value.stack)
    }

    /** **Reset vault** on the lock screen removes the clusters without the shell: none of their screens is there after it. */
    @Test
    fun noScreenOfAClusterRemovedElsewhereStaysOpen() = runTest {
        val shell = viewModel()
        shell.onIntent(ShellIntent.OpenCluster(lab.id))
        clusters.remove(garage.id)
        assertEquals(Route.Members(lab.id), shell.state.value.stack.top, "another cluster's end leaves it open")
        clusters.remove(lab.id)
        assertEquals(DrillStack(Route.Home), shell.state.value.stack)
    }

    /** The same when the process died between the reset and the next start. */
    @Test
    fun aSavedStackOfAClusterThatIsGoneStartsAtHome() = runTest {
        val saved = SavedStateHandle()
        viewModel(saved).onIntent(ShellIntent.OpenCluster(lab.id))
        // As the process left it: the shell of that process no longer follows what is removed.
        val kept = saved.copied()
        assertEquals(Route.Members(lab.id), viewModel(kept.copied()).state.value.stack.top)
        clusters.remove(lab.id)
        assertEquals(DrillStack(Route.Home), viewModel(kept).state.value.stack)
    }

    private fun SavedStateHandle.copied() = SavedStateHandle(keys().associateWith { get<Any?>(it) })

    @Test
    fun manageShowsRemovalUntilDoneOrBack() = runTest {
        val shell = viewModel()
        assertFalse(shell.state.value.managing)
        shell.onIntent(ShellIntent.StartManaging)
        assertTrue(shell.state.value.managing)
        assertTrue(shell.state.value.consumesBack, "Back leaves Manage before the app closes")
        shell.onIntent(ShellIntent.StopManaging)
        assertFalse(shell.state.value.managing)

        shell.onIntent(ShellIntent.StartManaging)
        assertTrue(shell.back(), "back leaves Manage")
        assertFalse(shell.state.value.managing)
        assertEquals(DrillStack(Route.Home), shell.state.value.stack)
        assertFalse(shell.back(), "then the app may close")
    }

    @Test
    fun backClosesTheQuestionFirstThenLeavesManage() = runTest {
        val shell = viewModel()
        shell.onIntent(ShellIntent.StartManaging)
        shell.onIntent(ShellIntent.RequestRemoval(lab.id))
        shell.onIntent(ShellIntent.Back)
        assertNull(shell.state.value.confirmRemoval)
        assertTrue(shell.state.value.managing)
        shell.onIntent(ShellIntent.Back)
        assertFalse(shell.state.value.managing)
    }

    @Test
    fun manageStaysOnWhileClustersAreRemovedAndEndsWithTheLast() = runTest {
        val shell = viewModel()
        shell.onIntent(ShellIntent.StartManaging)
        shell.onIntent(ShellIntent.RequestRemoval(lab.id))
        shell.onIntent(ShellIntent.ConfirmRemoval)
        assertEquals(listOf("garage"), shell.state.value.clusters.map { it.badge.name })
        assertTrue(shell.state.value.managing, "the next cluster can be removed without starting again")

        shell.onIntent(ShellIntent.RequestRemoval(garage.id))
        shell.onIntent(ShellIntent.ConfirmRemoval)
        assertTrue(shell.state.value.clusters.isEmpty())
        assertFalse(shell.state.value.managing, "nothing is left to manage")
        assertFalse(shell.state.value.consumesBack)

        clusters.save(lab)
        assertFalse(shell.state.value.managing, "a cluster imported later shows on the normal Home")
    }

    /**
     * A vault reset removes every cluster outside the shell (PoctosApp's onResetVault). The flag must not outlive the
     * rows, or the next import would land on a Home that is still managing.
     */
    @Test
    fun manageEndsWhenTheClustersGoAnotherWay() = runTest {
        val shell = viewModel()
        shell.onIntent(ShellIntent.StartManaging)
        clusters.all.forEach { clusters.remove(it.id) }
        assertFalse(shell.state.value.managing)
        clusters.save(lab)
        assertFalse(shell.state.value.managing, "an import after the reset shows the normal Home")
    }

    @Test
    fun leavingHomeEndsManage() = runTest {
        listOf(ShellIntent.OpenCluster(lab.id), ShellIntent.AddCluster, ShellIntent.GoHome).forEach { leave ->
            val shell = viewModel()
            shell.onIntent(ShellIntent.StartManaging)
            shell.onIntent(leave)
            shell.back()
            assertEquals(Route.Home, shell.state.value.stack.top)
            assertFalse(shell.state.value.managing, "after $leave Home shows its normal rows")
        }
    }

    @Test
    fun manageSurvivesProcessDeath() = runTest {
        val saved = SavedStateHandle()
        viewModel(saved).onIntent(ShellIntent.StartManaging)
        val restored = viewModel(SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) }))
        assertTrue(restored.state.value.managing)
    }

    @Test
    fun theStackAndAnOpenQuestionSurviveProcessDeath() = runTest {
        val saved = SavedStateHandle()
        val first = viewModel(saved)
        first.onIntent(ShellIntent.OpenCluster(lab.id))
        first.navigator.drill(Route.Machine(lab.id, "192.168.10.11", "talos-cp-1", controlPlane = true))
        first.onIntent(ShellIntent.RequestRemoval(garage.id))

        val restored = viewModel(SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) }))
        assertEquals(first.state.value.stack, restored.state.value.stack)
        assertEquals(garage.id, restored.state.value.confirmRemoval?.badge?.id)
    }

    @Test
    fun aSavedStackThatNoLongerParsesStartsAtHome() = runTest {
        val shell = viewModel(SavedStateHandle(mapOf("shell.stack" to """{"root":{"type":"pods"}}""")))
        assertEquals(DrillStack(Route.Home), shell.state.value.stack)
        assertNull(shell.state.value.bar.cluster)
    }

    @Test
    fun settingsOpenOnceOnTopOfHomeAndEndManage() = runTest {
        val shell = viewModel()
        shell.onIntent(ShellIntent.StartManaging)
        shell.onIntent(ShellIntent.OpenSettings)
        shell.onIntent(ShellIntent.OpenSettings)
        assertEquals(DrillStack(Route.Home, listOf(Route.Settings)), shell.state.value.stack)
        assertFalse(shell.state.value.managing)
        assertTrue(shell.back())
        assertEquals(Route.Home, shell.state.value.stack.top)
    }

    @Test
    fun aboutOpensOnTopOfHomeEndsManageAndSurvivesProcessDeath() = runTest {
        val saved = SavedStateHandle()
        val shell = viewModel(saved)
        shell.onIntent(ShellIntent.StartManaging)
        shell.onIntent(ShellIntent.OpenAbout)
        shell.onIntent(ShellIntent.OpenAbout)
        assertEquals(DrillStack(Route.Home, listOf(Route.About)), shell.state.value.stack)
        assertFalse(shell.state.value.managing)
        assertTrue(shell.state.value.consumesBack)
        shell.navigator.drill(Route.Licences)
        shell.navigator.drill(Route.LicenceText("wire"))

        val restored = viewModel(SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) }))
        assertEquals(DrillStack(Route.Home, listOf(Route.About, Route.Licences, Route.LicenceText("wire"))), restored.state.value.stack)
        assertTrue(restored.back())
        assertTrue(restored.back())
        assertTrue(restored.back())
        assertEquals(Route.Home, restored.state.value.stack.top)
        assertFalse(restored.back())
    }

    private fun TestScope.authority(): TestWriteAuthority =
        authority ?: TestWriteAuthority(testScheduler.timeSource, verifier = reauth, clusters = clusters).also { authority = it }

    private fun TestScope.window(): WriteWindow = authority().window

    /** The chip of a cluster with an open write window counts its time down, on Home, in the rail and in the bar. */
    @Test
    fun anOpenWriteWindowCountsDownOnItsCluster() = runTest {
        val shell = viewModel()
        assertNull(shell.state.value.rail.clusters.first { it.id == garage.id }.writeWindowLeft)
        val proof = (reauth.authenticate(ReauthPurpose.OpenWriteWindow(garage.id)) as Outcome.Success).value
        authority().openWriteWindow(garage.id, proof)
        shell.onIntent(ShellIntent.OpenCluster(garage.id))
        assertEquals(10.minutes, shell.state.value.bar.cluster?.writeWindowLeft)
        assertEquals(10.minutes, shell.state.value.clusters.first { it.badge.id == garage.id }.badge.writeWindowLeft)
        assertNull(shell.state.value.clusters.first { it.badge.id == lab.id }.badge.writeWindowLeft)
        testScheduler.advanceTimeBy(61.seconds)
        testScheduler.runCurrent()
        assertEquals(10.minutes - 61.seconds, shell.state.value.rail.clusters.first { it.id == garage.id }.writeWindowLeft)
        testScheduler.advanceTimeBy(9.minutes)
        testScheduler.runCurrent()
        assertNull(shell.state.value.bar.cluster?.writeWindowLeft)
    }

    @Test
    fun aLostListIsSaidUntilOk() = runTest {
        database = FakeLocalDatabase(listLost = true)
        val viewModel = viewModel()
        advanceUntilIdle()
        assertTrue(viewModel.state.value.listLost)
        viewModel.onIntent(ShellIntent.AcknowledgeListLoss)
        advanceUntilIdle()
        assertFalse(viewModel.state.value.listLost)
        assertFalse(database.listLost.value)
    }
}
