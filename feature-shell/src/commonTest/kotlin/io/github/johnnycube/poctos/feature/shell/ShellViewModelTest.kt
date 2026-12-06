package io.github.johnnycube.poctos.feature.shell

import androidx.lifecycle.SavedStateHandle
import io.github.johnnycube.poctos.domain.model.RoleAdvice
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.usecase.cluster.ObserveClusters
import io.github.johnnycube.poctos.domain.usecase.cluster.RemoveCluster
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.context.NodeBadge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class ShellViewModelTest {
    private val lab = Fixtures.cluster(id = "lab", name = "homelab")
    private val edge = Fixtures.cluster(id = "edge", name = "edge", roles = Fixtures.roles(TalosRole.ADMIN))
    private val clusters = FakeClusterRepository(listOf(lab, edge))
    private val vault = FakeCredentialVault()
    private val sessions = FakeClusterSessions()
    private val time = TestTime(Instant.parse("2026-12-05T10:00:00Z"))

    private fun TestScope.viewModel(saved: SavedStateHandle = SavedStateHandle()) = ShellViewModel(
        saved,
        ShellUseCases(ObserveClusters(clusters), RemoveCluster(clusters, vault, sessions)),
        time,
        CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
    )

    @Test
    fun homeListsTheClustersWithWhatTheirIdentityMayDo() = runTest {
        val shell = viewModel()
        val state = shell.state.value
        assertTrue(state.ready)
        assertEquals(listOf("edge", "homelab"), state.clusters.map { it.badge.name })
        assertEquals(listOf(RoleAdvice.ADMIN, RoleAdvice.READ_ONLY), state.clusters.map { it.badge.advice })
        assertEquals(listOf("os:reader"), state.clusters[1].badge.roles)
        assertFalse(state.clusters[1].certificateExpired)
        assertNull(state.bar.cluster)
        assertFalse(state.consumesBack)
    }

    @Test
    fun anExpiredCertificateIsFlagged() = runTest {
        val shell = viewModel()
        time.jumpWallClock(Instant.parse("2028-01-01T00:00:00Z"))
        clusters.save(lab.copy(name = "homelab-2"))
        assertTrue(shell.state.value.clusters.first { it.badge.id == lab.id }.certificateExpired)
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
        assertEquals(listOf(edge.id), clusters.all.map { it.id })
        assertTrue(lab.vaultRef in vault.deleted)
        assertEquals(DrillStack(Route.Home), shell.state.value.stack)
    }

    @Test
    fun theStackAndAnOpenQuestionSurviveProcessDeath() = runTest {
        val saved = SavedStateHandle()
        val first = viewModel(saved)
        first.onIntent(ShellIntent.OpenCluster(lab.id))
        first.navigator.drill(Route.Machine(lab.id, "192.168.10.11", "talos-cp-1", controlPlane = true))
        first.onIntent(ShellIntent.RequestRemoval(edge.id))

        val restored = viewModel(SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) }))
        assertEquals(first.state.value.stack, restored.state.value.stack)
        assertEquals(edge.id, restored.state.value.confirmRemoval?.badge?.id)
    }

    @Test
    fun aSavedStackThatNoLongerParsesStartsAtHome() = runTest {
        val shell = viewModel(SavedStateHandle(mapOf("shell.stack" to """{"root":{"type":"pods"}}""")))
        assertEquals(DrillStack(Route.Home), shell.state.value.stack)
        assertNull(shell.state.value.bar.cluster)
    }
}
