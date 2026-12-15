package io.github.johnnycube.poctos.feature.clusters

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ImportIssue
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.RoleAdvice
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosconfigPreview
import io.github.johnnycube.poctos.domain.model.VaultRef
import io.github.johnnycube.poctos.domain.model.VaultSecret
import io.github.johnnycube.poctos.domain.model.VaultState
import io.github.johnnycube.poctos.domain.port.CredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeTalosconfigReader
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.SequentialIds
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.cluster.ClusterStore
import io.github.johnnycube.poctos.domain.usecase.cluster.ImportClusters
import io.github.johnnycube.poctos.domain.usecase.cluster.ObserveVaultState
import io.github.johnnycube.poctos.domain.usecase.cluster.PreviewTalosconfig
import io.github.johnnycube.poctos.domain.usecase.lock.LockApp
import io.github.johnnycube.poctos.domain.usecase.lock.WhileUnlocked
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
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

    private val pickers = FakePickers()

    private fun TestScope.viewModel(vault: CredentialVault = this@AddClusterViewModelTest.vault) = AddClusterViewModel(
        PreviewTalosconfig(reader, clusters),
        ImportClusters(ClusterStore(clusters, vault), SequentialIds("id-"), TestTime()),
        ObserveVaultState(vault),
        WhileUnlocked(sessions),
        navigator,
        pickers,
        scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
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
        add.onIntent(AddClusterIntent.Loaded(null, source = ImportSource.CLIPBOARD))
        assertTrue(add.state.value.clipboardEmpty)
        add.onIntent(AddClusterIntent.Loaded(SecretValue(""), source = ImportSource.CLIPBOARD))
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

    /** A vault whose put of the cluster [waitsAt] waits for [go], before it writes ([first]) or after. */
    private class SlowVault(private val vault: FakeCredentialVault, private val waitsAt: String, private val first: Boolean) :
        CredentialVault by vault {
        val go = CompletableDeferred<Unit>()

        override suspend fun put(ref: VaultRef, secret: VaultSecret): Outcome<Unit> {
            val waits = "/$waitsAt/" in ref.value
            if (waits && first) go.await()
            return vault.put(ref, secret).also { if (waits && !first) go.await() }
        }
    }

    private fun TestScope.importing(vault: CredentialVault, vararg names: String): AddClusterViewModel {
        reader.result = Outcome.Success(TalosconfigPreview(null, names.map { Fixtures.context(it) }))
        val add = viewModel(vault)
        add.onIntent(AddClusterIntent.Loaded(text))
        names.forEach { if (it !in add.state.value.selected) add.onIntent(AddClusterIntent.Toggle(it)) }
        add.onIntent(AddClusterIntent.Continue)
        add.onIntent(AddClusterIntent.Import)
        assertTrue(add.state.value.importing)
        return add
    }

    /** P2-24: the second of three is being stored when the lock comes; it is stored whole, and the third never starts. */
    @Test
    fun anImportThatALockCutShortSaysWhatItStored() = runTest {
        val slow = SlowVault(vault, "id-2", first = false)
        val add = importing(slow, "lab", "edge", "attic")
        lock()
        slow.go.complete(Unit)
        assertEquals(AddClusterState(importCut = ImportCut(listOf("lab", "edge"), listOf("attic"))), add.state.value)
        assertEquals(listOf("edge", "lab"), clusters.all.map { it.name })
        assertTrue(navigator.stack.value.routes.last() == Route.AddCluster, "nothing navigates")
        vault.unlock()
        assertEquals(ImportCut(listOf("lab", "edge"), listOf("attic")), add.state.value.importCut, "there after the unlock")
        vault.lock()
        assertEquals(AddClusterState(), add.state.value, "it was there to read: the next lock takes it away")
    }

    /** The vault locks before the put gets its turn and answers "locked": the same cut, not a failure to show. */
    @Test
    fun aPutTheLockOvertookIsNotStored() = runTest {
        val slow = SlowVault(vault, "id-2", first = true)
        val add = importing(slow, "lab", "edge")
        lock()
        slow.go.complete(Unit)
        vault.unlock()
        assertEquals(AddClusterState(importCut = ImportCut(listOf("lab"), listOf("edge"))), add.state.value)
        assertEquals(1, vault.entries.size)
    }

    /** The last context is still being stored after the unlock: the notice comes then, but not over a talosconfig opened since. */
    @Test
    fun aLateNoticeLeavesATalosconfigOpenedSinceAlone() = runTest {
        for (opened in listOf(false, true)) {
            vault.unlock()
            sessions.resume()
            val go = CompletableDeferred<Unit>()
            val late = object : CredentialVault by vault {
                override suspend fun put(ref: VaultRef, secret: VaultSecret): Outcome<Unit> = vault.put(ref, secret).also { go.await() }
            }
            val add = importing(late, "lab")
            lock()
            vault.unlock()
            sessions.resume()
            assertEquals(null, add.state.value.importCut)
            if (opened) add.onIntent(AddClusterIntent.Loaded(text))
            val before = add.state.value
            go.complete(Unit)
            val expected = if (opened) before else AddClusterState(importCut = ImportCut(listOf("lab"), emptyList()))
            assertEquals(expected, add.state.value)
            // It was there to read, so the next lock takes it away, though no unlock came after it.
            vault.lock()
            assertEquals(AddClusterState(), add.state.value)
        }
    }

    /** The vault can answer "locked" before this ViewModel hears of the lock: that lock must not wipe what it caused. */
    @Test
    fun theAnswerOfALockThatWasNotHeardYetStays() = runTest {
        val heard = MutableStateFlow<VaultState>(VaultState.Unlocked)
        val early = object : CredentialVault by vault {
            override val state = heard

            override suspend fun put(ref: VaultRef, secret: VaultSecret): Outcome<Unit> =
                if ("id-2" in ref.value) Outcome.Failure(TalosFailure.VaultLocked) else vault.put(ref, secret)
        }
        reader.result = Outcome.Success(TalosconfigPreview(null, listOf(Fixtures.context("lab"), Fixtures.context("edge"))))
        val add = viewModel(early)
        add.onIntent(AddClusterIntent.Loaded(text))
        listOf("lab", "edge").forEach { add.onIntent(AddClusterIntent.Toggle(it)) }
        add.onIntent(AddClusterIntent.Continue)
        add.onIntent(AddClusterIntent.Import)
        val cut = ImportCut(listOf("lab"), listOf("edge"))
        assertEquals(cut, add.state.value.importCut)
        heard.value = VaultState.Locked
        assertEquals(cut, add.state.value.importCut)
        heard.value = VaultState.Unlocked
        assertEquals(cut, add.state.value.importCut)
        heard.value = VaultState.Locked
        assertEquals(null, add.state.value.importCut)
    }

    @Test
    fun theNoticeGoesWithTheNextSourceAndWithLeaving() = runTest {
        suspend fun cut(): AddClusterViewModel {
            vault.unlock()
            val slow = SlowVault(vault, "id-1", first = false)
            val add = importing(slow, "lab")
            lock()
            slow.go.complete(Unit)
            vault.unlock()
            sessions.resume()
            assertEquals(ImportCut(listOf("lab"), emptyList()), add.state.value.importCut)
            return add
        }
        cut().let { add ->
            add.onIntent(AddClusterIntent.Loaded(null, ImportSource.CLIPBOARD))
            assertEquals(null, add.state.value.importCut)
        }
        cut().let { add ->
            add.onIntent(AddClusterIntent.OpenFile)
            assertEquals(null, add.state.value.importCut)
        }
        cut().let { add ->
            navigator.navigate(Route.Home)
            assertEquals(AddClusterState(), add.state.value)
        }
    }

    /** Leaving is the user's own end of the import: a context still being stored then brings no notice back. */
    @Test
    fun anImportTheUserLeftSaysNothing() = runTest {
        val slow = SlowVault(vault, "id-1", first = false)
        val add = importing(slow, "lab", "edge")
        navigator.navigate(Route.Home)
        slow.go.complete(Unit)
        assertEquals(AddClusterState(), add.state.value)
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

    /** P2-4's acceptance: the same talosconfig gives the same contexts whether it came from a file, a paste or a QR code. */
    @Test
    fun theSameTalosconfigGivesTheSameContextsFromEverySource() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview("lab", listOf(lab, admin, broken)))
        val states = ImportSource.entries.associateWith { source ->
            val add = viewModel()
            add.onIntent(AddClusterIntent.Loaded(text, source))
            add.state.value
        }
        assertEquals(List(3) { text }, reader.reads.map { it.text }, "one reader for every source")
        val file = states.getValue(ImportSource.FILE)
        assertEquals(AddClusterStep.CONTEXTS, file.step)
        assertEquals(file, states.getValue(ImportSource.CLIPBOARD))
        assertEquals(file, states.getValue(ImportSource.QR).copy(scanned = false))
        assertTrue(states.getValue(ImportSource.QR).scanned, "only a scan asks to close the QR code")
        assertFalse(file.scanned)
    }

    /** Q141: an admin key from a QR code is imported like one from a file, after the same visible warning. */
    @Test
    fun aScannedAdminKeyGetsTheRoleWarningOfAFileAndImports() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview("admin", listOf(admin)))
        val add = viewModel()
        add.onIntent(AddClusterIntent.Loaded(text, ImportSource.QR))
        add.onIntent(AddClusterIntent.Continue)
        assertEquals(AddClusterStep.REVIEW, add.state.value.step)
        assertEquals(RoleAdvice.ADMIN, add.state.value.chosen.single().roles.advice)
        assertTrue(add.state.value.scanned)
        add.onIntent(AddClusterIntent.Import)
        assertEquals(listOf("admin"), clusters.all.map { it.name })
        assertEquals(AddClusterState(), add.state.value)
    }

    /** The first refusal: Android asks again next time. The second: it no longer asks, so the notice offers settings. */
    @Test
    fun aCameraRefusedTwiceLeadsToTheSettings() = runTest {
        val add = viewModel()
        add.onIntent(AddClusterIntent.ScanRefused(ScanNotice.CAMERA_DENIED))
        assertEquals(ScanNotice.CAMERA_DENIED, add.state.value.scanNotice)
        assertEquals(AddClusterStep.SOURCE, add.state.value.step)
        add.onIntent(AddClusterIntent.ScanRefused(ScanNotice.CAMERA_SETTINGS))
        assertEquals(ScanNotice.CAMERA_SETTINGS, add.state.value.scanNotice)
        add.onIntent(AddClusterIntent.CameraAllowed)
        assertNull(add.state.value.scanNotice, "allowed in the settings: the notice has done its job")
        assertTrue(reader.reads.isEmpty())
    }

    @Test
    fun cameraAllowedLeavesAReasonAboutTheCodeInPlace() = runTest {
        val add = viewModel()
        add.onIntent(AddClusterIntent.ScanRefused(ScanNotice.TOO_LARGE))
        add.onIntent(AddClusterIntent.CameraAllowed)
        assertEquals(ScanNotice.TOO_LARGE, add.state.value.scanNotice)
    }

    @Test
    fun aDeviceWithoutACameraSaysSo() = runTest {
        val add = viewModel()
        add.onIntent(AddClusterIntent.ScanRefused(ScanNotice.NO_CAMERA))
        assertEquals(ScanNotice.NO_CAMERA, add.state.value.scanNotice)
        assertNull(add.state.value.failure)
    }

    /** A code of a series (or one beyond a single code's capacity) is refused before anything reads it (Q140). */
    @Test
    fun aTooLargeQrCodeIsRefusedWithItsReason() = runTest {
        val add = viewModel()
        add.onIntent(AddClusterIntent.ScanRefused(ScanNotice.TOO_LARGE))
        assertEquals(ScanNotice.TOO_LARGE, add.state.value.scanNotice)
        assertEquals(AddClusterStep.SOURCE, add.state.value.step)
        assertTrue(reader.reads.isEmpty())
    }

    /** The reader's message may quote the text; for a QR code the screen says only that it holds no talosconfig. */
    @Test
    fun aScannedTextThatIsNoTalosconfigGetsTheScanReasonAndNoQuote() = runTest {
        reader.result = Outcome.Failure(TalosFailure.InvalidTalosconfig("expected a mapping: 'WIFI:S:home;P:secret;'"))
        val add = viewModel()
        add.onIntent(AddClusterIntent.Loaded(SecretValue("WIFI:S:home;P:secret;"), ImportSource.QR))
        val state = add.state.value
        assertEquals(ScanNotice.NOT_A_TALOSCONFIG, state.scanNotice)
        assertNull(state.failure)
        assertFalse("secret" in state.toString())
        assertEquals(AddClusterStep.SOURCE, state.step)
    }

    @Test
    fun aFileThatIsNoTalosconfigKeepsTheReadersReason() = runTest {
        reader.result = Outcome.Failure(TalosFailure.InvalidTalosconfig("not YAML"))
        val add = viewModel()
        add.onIntent(AddClusterIntent.Loaded(text, ImportSource.FILE))
        assertEquals(TalosFailure.InvalidTalosconfig("not YAML"), add.state.value.failure)
        assertNull(add.state.value.scanNotice)
    }

    @Test
    fun anotherSourceOrAClosedScannerClearsTheScanNotice() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview("lab", listOf(lab)))
        val add = viewModel()
        add.onIntent(AddClusterIntent.ScanRefused(ScanNotice.NOT_A_TALOSCONFIG))
        add.onIntent(AddClusterIntent.Loaded(null, ImportSource.QR))
        assertNull(add.state.value.scanNotice)
        assertFalse(add.state.value.clipboardEmpty, "a closed scanner is no clipboard problem")
        add.onIntent(AddClusterIntent.ScanRefused(ScanNotice.CAMERA_DENIED))
        add.onIntent(AddClusterIntent.Loaded(text, ImportSource.FILE))
        assertEquals(AddClusterStep.CONTEXTS, add.state.value.step)
        assertNull(add.state.value.scanNotice)
        assertFalse(add.state.value.scanned)
    }

    /** A code decoded in the instant of a lock is dropped: nothing is parsed behind the lock screen. */
    @Test
    fun aScanThatArrivesAfterTheLockIsNotRead() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview("lab", listOf(lab)))
        val add = viewModel()
        lock()
        add.onIntent(AddClusterIntent.Loaded(text, ImportSource.QR))
        assertEquals(AddClusterState(), add.state.value)
        assertTrue(reader.reads.isEmpty())
    }

    @Test
    fun aLockForgetsTheScannedContexts() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview("lab", listOf(lab)))
        val add = viewModel()
        add.onIntent(AddClusterIntent.Loaded(text, ImportSource.QR))
        assertTrue(add.state.value.scanned)
        vault.lock()
        assertEquals(AddClusterState(), add.state.value)
    }

    @Test
    fun theReminderToCloseTheCodeStaysThroughTheReviewAndGoesWithStartOver() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview("lab", listOf(lab)))
        val add = viewModel()
        add.onIntent(AddClusterIntent.Loaded(text, ImportSource.QR))
        add.onIntent(AddClusterIntent.Continue)
        add.onIntent(AddClusterIntent.StepBack)
        assertEquals(AddClusterStep.CONTEXTS, add.state.value.step)
        assertTrue(add.state.value.scanned)
        add.onIntent(AddClusterIntent.StartOver)
        assertEquals(AddClusterState(), add.state.value)
    }

    /** A double tap on "Open file", or "Open file" and "Scan a QR code" at once, opens one picker (pock8s S5b review). */
    @Test
    fun aDoubleTapOpensOnePicker() = runTest {
        val add = viewModel()
        add.onIntent(AddClusterIntent.OpenFile)
        add.onIntent(AddClusterIntent.OpenFile)
        add.onIntent(AddClusterIntent.ScanQr)
        assertEquals(1, pickers.picks)
        assertEquals(0, pickers.scans)
        pickers.answer(SourceResult.Nothing)
        add.onIntent(AddClusterIntent.ScanQr)
        assertEquals(1, pickers.scans)
    }

    /** The provider delivers after the unlock: "Reading" shows and the sources wait, then the contexts follow. */
    @Test
    fun aPickedFileShowsReadingAndThenItsContexts() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview("lab", listOf(lab)))
        val add = viewModel()
        add.onIntent(AddClusterIntent.OpenFile)
        pickers.announce()
        assertTrue(add.state.value.reading)
        assertTrue(add.state.value.readingFile)
        pickers.answer(SourceResult.Text(text))
        assertEquals(AddClusterStep.CONTEXTS, add.state.value.step)
        assertFalse(add.state.value.readingFile)
        assertEquals(text, reader.reads.single().text)
    }

    /**
     * The pickers' own gate let a text through to a locked app (the breach the review planted): the second gate, this
     * ViewModel's [WhileUnlocked], still reads nothing and shows nothing.
     */
    @Test
    fun aPickThatAnswersWhileLockedReachesNothing() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview("lab", listOf(lab)))
        val add = viewModel()
        add.onIntent(AddClusterIntent.OpenFile)
        lock()
        pickers.answer(SourceResult.Text(text))
        assertTrue(reader.reads.isEmpty(), "the talosconfig was read behind the lock")
        assertEquals(AddClusterState(), add.state.value)
    }

    /**
     * The same second gate for every answer that is no text: one that arrives while locked writes nothing into the state,
     * not a failure, a notice or the end of "Reading" (the breach the review planted removed this ViewModel's
     * [WhileUnlocked] around the answer; the text kept its own gate in the load, the other answers had none).
     */
    @Test
    fun anAnswerThatIsNoTextReachesNothingWhileLocked() = runTest {
        listOf(
            ImportSource.FILE to SourceResult.Unreadable,
            ImportSource.FILE to SourceResult.TimedOut,
            ImportSource.FILE to SourceResult.Busy,
            ImportSource.FILE to SourceResult.Nothing,
            ImportSource.QR to SourceResult.Refused(ScanNotice.CAMERA_DENIED),
            ImportSource.QR to SourceResult.Refused(ScanNotice.TOO_LARGE),
        ).forEach { (source, answer) ->
            sessions.resume()
            vault.unlock()
            val add = viewModel()
            add.onIntent(if (source == ImportSource.FILE) AddClusterIntent.OpenFile else AddClusterIntent.ScanQr)
            lock()
            pickers.answer(answer)
            assertEquals(AddClusterState(), add.state.value, "$answer reached the locked import")
        }
    }

    /** Earlier picks whose providers never answered hold every read: the import says so, not that the file is broken. */
    @Test
    fun aPickWhileEarlierReadsHangIsSaidAsSuch() = runTest {
        val add = viewModel()
        add.onIntent(AddClusterIntent.OpenFile)
        pickers.answer(SourceResult.Busy)
        assertEquals(FileNotice.BUSY, add.state.value.fileNotice)
        assertNull(add.state.value.failure)
        assertFalse(add.state.value.reading)
    }

    /** A lock while the provider delivers: the pickers drop the read, and after the unlock the import says so. */
    @Test
    fun aReadTheLockCutOffIsSaidAfterTheUnlock() = runTest {
        val add = viewModel()
        add.onIntent(AddClusterIntent.OpenFile)
        pickers.announce()
        lock()
        pickers.answer(SourceResult.Dropped)
        assertEquals(AddClusterState(fileNotice = FileNotice.INTERRUPTED), add.state.value)
        assertTrue(reader.reads.isEmpty())
    }

    /** A lock while the picker shows cuts no read off: the file is read after the unlock, so nothing is said. */
    @Test
    fun aLockWhileThePickerShowsSaysNothing() = runTest {
        val add = viewModel()
        add.onIntent(AddClusterIntent.OpenFile)
        vault.lock()
        assertEquals(AddClusterState(), add.state.value)
    }

    @Test
    fun aProviderThatDoesNotDeliverInTimeIsSaid() = runTest {
        val add = viewModel()
        add.onIntent(AddClusterIntent.OpenFile)
        pickers.announce()
        pickers.answer(SourceResult.TimedOut)
        assertEquals(FileNotice.TIMED_OUT, add.state.value.fileNotice)
        assertFalse(add.state.value.reading)
        add.onIntent(AddClusterIntent.OpenFile)
        assertNull(add.state.value.fileNotice, "the next pick starts clean")
    }

    /** The import left while the picker or the scanner was open: the pick ends, and its answer reads nothing. */
    @Test
    fun leavingTheImportEndsAPickThatWaits() = runTest {
        reader.result = Outcome.Success(TalosconfigPreview("lab", listOf(lab)))
        val add = viewModel()
        add.onIntent(AddClusterIntent.OpenFile)
        navigator.back()
        assertTrue(pickers.ended, "the pick still waits for a screen that is gone")
        pickers.answer(SourceResult.Text(text))
        assertTrue(reader.reads.isEmpty())
    }

    @Test
    fun aScanAnswersThroughTheScanNotice() = runTest {
        val add = viewModel()
        add.onIntent(AddClusterIntent.ScanQr)
        pickers.answer(SourceResult.Refused(ScanNotice.CAMERA_SETTINGS))
        assertEquals(ScanNotice.CAMERA_SETTINGS, add.state.value.scanNotice)
        pickers.cameraAllowed = true
        add.onIntent(AddClusterIntent.OpenCameraSettings)
        assertNull(add.state.value.scanNotice)
    }

    /** The platform's sources, answered by the test. */
    private class FakePickers : TalosconfigPickers {
        var picks = 0
        var scans = 0
        var ended = false
        var cameraAllowed = false
        private var reading: () -> Unit = {}
        private var pending = CompletableDeferred<SourceResult>()

        fun announce() = reading()

        fun answer(result: SourceResult) {
            pending.complete(result)
            pending = CompletableDeferred()
        }

        override suspend fun pickFile(reading: () -> Unit): SourceResult {
            picks++
            this.reading = reading
            return awaitAnswer()
        }

        override suspend fun scanQr(): SourceResult {
            scans++
            return awaitAnswer()
        }

        override suspend fun openCameraSettings(): Boolean = cameraAllowed

        private suspend fun awaitAnswer(): SourceResult = try {
            pending.await()
        } finally {
            ended = true
        }
    }
}
