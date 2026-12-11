package io.github.johnnycube.poctos.feature.clusters

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ImportIssue
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosconfigPreview
import io.github.johnnycube.poctos.domain.model.VaultRef
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeTalosconfigReader
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.SequentialIds
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.cluster.ImportClusters
import io.github.johnnycube.poctos.domain.usecase.cluster.ObserveVaultState
import io.github.johnnycube.poctos.domain.usecase.cluster.PreviewTalosconfig
import io.github.johnnycube.poctos.domain.usecase.lock.LockApp
import io.github.johnnycube.poctos.domain.usecase.lock.WhileUnlocked
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AddClusterViewModelTest {
    private val reader = FakeTalosconfigReader()
    private val clusters = FakeClusterRepository()
    private val vault = FakeCredentialVault()
    private val sessions = FakeClusterSessions()
    private val navigator = RecordingNavigator()
    private val text = SecretValue("context: lab\ncontexts: {}")

    private val lab = Fixtures.context("lab")
    private val admin = Fixtures.context("admin", roles = Fixtures.roles(TalosRole.ADMIN))
    private val broken = Fixtures.context("broken", issues = listOf(ImportIssue.KEY_MISMATCH))

    private fun TestScope.viewModel() = AddClusterViewModel(
        PreviewTalosconfig(reader, clusters),
        ImportClusters(clusters, vault, SequentialIds("id-"), TestTime()),
        ObserveVaultState(vault),
        WhileUnlocked(sessions),
        navigator,
        CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
    )

    private suspend fun lock() = LockApp(sessions, vault, TestWriteAuthority().window)()

    @Test
    fun aTalosconfigLeadsToItsContextsWithTheCurrentOneChosen() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview("admin", listOf(lab, admin, broken)))
        val add = viewModel()
        add.onIntent(AddClusterIntent.Loaded(text))
        val state = add.state.value
        assertEquals(AddClusterStep.CONTEXTS, state.step)
        assertEquals(setOf("admin"), state.selected)
        assertEquals(text, reader.reads.single().text)
        assertTrue(add.consumesBack)
    }

    @Test
    fun withoutAnImportableCurrentContextTheOnlyImportableOneIsChosen() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview("broken", listOf(lab, broken)))
        val add = viewModel()
        add.onIntent(AddClusterIntent.Loaded(text))
        assertEquals(setOf("lab"), add.state.value.selected)
    }

    @Test
    fun aContextWithABlockingIssueCannotBeChosen() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview(null, listOf(lab, admin, broken)))
        val add = viewModel()
        add.onIntent(AddClusterIntent.Loaded(text))
        assertEquals(emptySet(), add.state.value.selected)
        assertFalse(add.state.value.canContinue)
        add.onIntent(AddClusterIntent.Toggle("broken"))
        assertEquals(emptySet(), add.state.value.selected)
        add.onIntent(AddClusterIntent.Toggle("lab"))
        add.onIntent(AddClusterIntent.Toggle("admin"))
        add.onIntent(AddClusterIntent.Toggle("lab"))
        assertEquals(setOf("admin"), add.state.value.selected)
    }

    /** P2-11: an Omni-only talosconfig reaches the contexts step, with its reason and nothing to choose or review. */
    @Test
    fun anOmniOnlyTalosconfigShowsItsReasonWithNothingToChoose() = runTest {
        val omni = Fixtures.omniContext()
        reader.result = Outcome.Success(TalosconfigPreview(omni.name, listOf(omni)))
        val add = viewModel()
        add.onIntent(AddClusterIntent.Loaded(text))
        val state = add.state.value
        assertEquals(AddClusterStep.CONTEXTS, state.step)
        assertEquals(listOf(ImportIssue.SIGNS_IN_THROUGH_OMNI), state.contexts.single().issues)
        assertEquals(emptySet(), state.selected)
        assertFalse(state.canContinue)
        add.onIntent(AddClusterIntent.Toggle(omni.name))
        add.onIntent(AddClusterIntent.Continue)
        assertEquals(emptySet(), add.state.value.selected)
        assertEquals(AddClusterStep.CONTEXTS, add.state.value.step)
        assertEquals(null, add.state.value.failure, "a refused context is not a failure of the file")
    }

    /** The other contexts of an Omni file are chosen as usual: the current one is Omni's, so the only importable one. */
    @Test
    fun besideAnOmniContextTheOtherOnesAreChosenAsUsual() = runTest {
        val omni = Fixtures.omniContext()
        reader.result = Outcome.Success(TalosconfigPreview(omni.name, listOf(omni, lab)))
        val add = viewModel()
        add.onIntent(AddClusterIntent.Loaded(text))
        assertEquals(setOf("lab"), add.state.value.selected)
        add.onIntent(AddClusterIntent.Continue)
        assertEquals(AddClusterStep.REVIEW, add.state.value.step)
        assertEquals(listOf("lab"), add.state.value.chosen.map { it.name })
    }

    @Test
    fun anUnreadableTalosconfigSaysWhyAndStaysOnTheFirstStep() = runTest {
        reader.result = Outcome.Failure(TalosFailure.InvalidTalosconfig("not YAML"))
        val add = viewModel()
        add.onIntent(AddClusterIntent.Loaded(text))
        assertEquals(AddClusterStep.SOURCE, add.state.value.step)
        assertEquals(TalosFailure.InvalidTalosconfig("not YAML"), add.state.value.failure)
        add.onIntent(AddClusterIntent.LoadFailed)
        assertIs<TalosFailure.InvalidTalosconfig>(add.state.value.failure)
    }

    @Test
    fun anEmptyClipboardIsSaidAndNothingIsRead() = runTest {
        val add = viewModel()
        add.onIntent(AddClusterIntent.Loaded(null, fromClipboard = true))
        assertTrue(add.state.value.clipboardEmpty)
        add.onIntent(AddClusterIntent.Loaded(SecretValue(""), fromClipboard = true))
        assertTrue(reader.reads.isEmpty())
        add.onIntent(AddClusterIntent.Loaded(null))
        assertFalse(add.state.value.clipboardEmpty, "a cancelled file picker is no clipboard problem")
    }

    @Test
    fun reviewThenImportStoresTheKeyInTheVaultAndOpensTheCluster() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview("lab", listOf(lab, admin)))
        val add = viewModel()
        add.onIntent(AddClusterIntent.Loaded(text))
        add.onIntent(AddClusterIntent.Continue)
        assertEquals(AddClusterStep.REVIEW, add.state.value.step)
        add.onIntent(AddClusterIntent.Import)

        assertEquals(listOf("lab"), clusters.all.map { it.name })
        val identity = vault.entries.getValue(VaultRef.forCluster(ClusterId("id-1"))) as VaultSecret.TalosIdentity
        assertEquals("KEY PEM", identity.privateKeyPem.reveal())
        assertEquals(listOf("navigate ${Route.Members(ClusterId("id-1"))}"), navigator.moves)
        assertEquals(AddClusterState(), add.state.value, "the keys are dropped after the import")
    }

    @Test
    fun severalClustersGoHome() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview("lab", listOf(lab, admin)))
        val add = viewModel()
        add.onIntent(AddClusterIntent.Loaded(text))
        add.onIntent(AddClusterIntent.Toggle("admin"))
        add.onIntent(AddClusterIntent.Continue)
        add.onIntent(AddClusterIntent.Import)
        assertEquals(2, clusters.all.size)
        assertEquals(listOf("navigate ${Route.Home}"), navigator.moves)
    }

    @Test
    fun aVaultFailureKeepsTheReviewAndSaysWhy() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview("lab", listOf(lab)))
        vault.failingPuts += VaultRef.forCluster(ClusterId("id-1"))
        val add = viewModel()
        add.onIntent(AddClusterIntent.Loaded(text))
        add.onIntent(AddClusterIntent.Continue)
        add.onIntent(AddClusterIntent.Import)
        assertEquals(AddClusterStep.REVIEW, add.state.value.step)
        assertEquals(TalosFailure.Unexpected("put failed"), add.state.value.failure)
        assertFalse(add.state.value.importing)
        assertTrue(clusters.all.isEmpty())
    }

    /** The ViewModel outlives the screen; a lock must not leave the private keys of the preview in memory. */
    @Test
    fun aLockForgetsThePreview() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview("lab", listOf(lab)))
        val add = viewModel()
        add.onIntent(AddClusterIntent.Loaded(text))
        add.onIntent(AddClusterIntent.Continue)
        vault.lock()
        assertEquals(AddClusterState(), add.state.value)
    }

    /**
     * The file picker can answer after the app locked behind it (60 s in the background). A talosconfig that arrives
     * then is not read: its key would wait in memory behind the lock screen. After the unlock the user picks it again.
     */
    @Test
    fun aTalosconfigThatArrivesAfterTheLockIsNotRead() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview("lab", listOf(lab)))
        val add = viewModel()
        lock()
        add.onIntent(AddClusterIntent.Loaded(text))
        assertEquals(AddClusterState(), add.state.value)
        assertTrue(reader.reads.isEmpty())
    }

    @Test
    fun leavingTheImportForgetsThePreview() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview("lab", listOf(lab)))
        val add = viewModel()
        add.onIntent(AddClusterIntent.Loaded(text))
        navigator.back()
        assertEquals(AddClusterState(), add.state.value)
    }

    @Test
    fun stepBackGoesOneStepAndThenStartsOver() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview("lab", listOf(lab)))
        val add = viewModel()
        add.onIntent(AddClusterIntent.Loaded(text))
        add.onIntent(AddClusterIntent.Continue)
        add.onIntent(AddClusterIntent.StepBack)
        assertEquals(AddClusterStep.CONTEXTS, add.state.value.step)
        add.onIntent(AddClusterIntent.StepBack)
        assertEquals(AddClusterState(), add.state.value)
        assertFalse(add.consumesBack)
    }
}
