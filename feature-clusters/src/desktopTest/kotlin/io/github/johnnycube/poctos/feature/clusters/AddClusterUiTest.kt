package io.github.johnnycube.poctos.feature.clusters

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import io.github.johnnycube.poctos.domain.model.ImportIssue
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosRoles
import io.github.johnnycube.poctos.domain.model.TalosconfigPreview
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeTalosconfigReader
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.SequentialIds
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.usecase.cluster.ClusterStore
import io.github.johnnycube.poctos.domain.usecase.cluster.ImportClusters
import io.github.johnnycube.poctos.domain.usecase.cluster.ObserveVaultState
import io.github.johnnycube.poctos.domain.usecase.cluster.PreviewTalosconfig
import io.github.johnnycube.poctos.domain.usecase.lock.WhileUnlocked
import io.github.johnnycube.poctos.ui.testing.RecreationTester
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.assertWhole
import io.github.johnnycube.poctos.ui.testing.assertWholeContaining
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlinx.coroutines.Dispatchers
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AddClusterUiTest {
    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)

    /**
     * The fingerprint is one text, so selecting and copying it gives exactly the fingerprint, with single spaces between
     * the groups and no line breaks, at every width and font size where it breaks into halves, quarters or pairs.
     */
    @Test
    fun theFingerprintCopiesAsOneString() {
        val fingerprint = AddClusterSamples.reviewReader.chosen.single().caFingerprint!!.display
        listOf(ScreenshotSize.COMPACT.width to 1f, 320 to 1f, 320 to 2f, ScreenshotSize.EXPANDED.width to 1f).forEach { (width, scale) ->
            ScreenshotMatrix.render(compact, height = 3000, width = width, fontScale = scale, content = {
                AddClusterScreen(AddClusterSamples.reviewReader, {}, {}, {})
            }) {
                onAllNodesWithText(fingerprint, useUnmergedTree = true).assertCountEquals(1)
            }
        }
    }

    /** At twice the font size on a 320 dp phone, every context name, endpoint and node is whole, wrapped where it must. */
    @Test
    fun atTwiceTheFontSizeEveryNameAndEndpointIsWhole() {
        val contexts = AddClusterSamples.contexts.contexts
        ScreenshotMatrix.render(compact, height = 4000, width = 320, fontScale = 2f, content = {
            AddClusterScreen(AddClusterSamples.contexts, {}, {}, {})
        }) {
            assertWhole(*contexts.map { it.name }.toTypedArray())
            assertWhole(*contexts.filter { it.endpoints.isNotEmpty() }.map { it.endpoints.joinToString(", ") }.toTypedArray())
        }
        val chosen = AddClusterSamples.reviewMixed.chosen
        ScreenshotMatrix.render(compact, height = 6000, width = 320, fontScale = 2f, content = {
            AddClusterScreen(AddClusterSamples.reviewMixed, {}, {}, {})
        }) {
            assertWhole(*chosen.flatMap { listOf(it.name) + it.endpoints + it.nodes }.distinct().toTypedArray())
        }
    }

    /** What is said against a file, and the name in a certificate, come from outside and can be long: the rest is in reach. */
    @Test
    fun aLongFailureOffersTheRestAndACertificatesNameIsWhole() {
        val long = "a mapping was expected here and something else was found; ".repeat(10)
        ScreenshotMatrix.render(compact, height = 3000, width = 320, fontScale = 2f, content = {
            AddClusterScreen(AddClusterState(failure = TalosFailure.InvalidTalosconfig(long)), {}, {}, {})
        }) {
            onNodeWithContentDescription("Show all of the failure").assertHasClickAction()
        }
        val name = "a-certificate-of-" + "somebody".repeat(20)
        val chosen = AddClusterSamples.reviewReader.chosen.single()
        val named = chosen.copy(certificate = chosen.certificate?.copy(commonName = name))
        ScreenshotMatrix.render(compact, height = 5000, width = 320, fontScale = 2f, content = {
            AddClusterScreen(AddClusterSamples.reviewReader.copy(contexts = listOf(named)), {}, {}, {})
        }) {
            assertWholeContaining(name)
        }
    }

    @Test
    fun fileAndPasteGoToThePlatform() {
        var files = 0
        var pastes = 0
        ScreenshotMatrix.render(compact, content = { AddClusterScreen(AddClusterSamples.source, {}, { files++ }, { pastes++ }) }) {
            onNodeWithTag(AddClusterTags.OPEN_FILE).performClick()
            onNodeWithTag(AddClusterTags.PASTE).performClick()
        }
        assertEquals(1 to 1, files to pastes)
    }

    /** Typed on a computer from what the phone shows: the option is never torn apart, and the two lines are one command to a shell. */
    @Test
    fun theReaderCommandBreaksWhereAShellAllowsIt() {
        ScreenshotMatrix.render(compact, height = 6000, width = 320, fontScale = 2f, content = {
            AddClusterScreen(AddClusterSamples.source, {}, {}, {})
        }) {
            onNodeWithText("talosctl config new poctos-talosconfig \\\n  --roles os:reader").assertExists()
            onNodeWithText("On your computer, with an admin talosconfig, create one with:", substring = true).assertExists()
            onNodeWithText("If talosctl asks for a node, add -n and the address of a control plane node.", substring = true).assertExists()
        }
    }

    @Test
    fun theQrCodeGoesToThePlatformAndSaysTheCameraIsForThisScanOnly() {
        var scans = 0
        ScreenshotMatrix.render(compact, content = { AddClusterScreen(AddClusterSamples.source, {}, {}, {}, onScanQr = { scans++ }) }) {
            onNodeWithTag(AddClusterTags.SCAN).performScrollTo().performClick()
            onNodeWithText("The camera is used only for this scan.").assertExists()
            onAllNodesWithTag(AddClusterTags.SCAN_NOTICE).assertCountEquals(0)
            onAllNodesWithTag(AddClusterTags.CAMERA_SETTINGS).assertCountEquals(0)
        }
        assertEquals(1, scans)
    }

    /** For people without a cluster at hand; not while a file is read, and not while the demo is there. */
    @Test
    fun theFirstStepEndsWithTheDemo() {
        var tries = 0
        ScreenshotMatrix.render(compact, content = {
            AddClusterScreen(AddClusterSamples.source, {}, {}, {}, demo = DemoOffer { tries++ })
        }) {
            onNodeWithText("No cluster at hand?").assertExists()
            onAllNodesWithTag(AddClusterTags.DEMO_FAILED).assertCountEquals(0)
            onNodeWithTag(AddClusterTags.DEMO).performScrollTo().performClick()
        }
        assertEquals(1, tries)
        ScreenshotMatrix.render(compact, content = {
            AddClusterScreen(AddClusterState(reading = true), {}, {}, {}, demo = DemoOffer(failed = true) { tries++ })
        }) {
            onNodeWithTag(AddClusterTags.DEMO).performScrollTo().assertIsNotEnabled()
            onNodeWithTag(AddClusterTags.DEMO_FAILED).assertExists()
        }
        ScreenshotMatrix.render(compact, content = { AddClusterScreen(AddClusterSamples.source, {}, {}, {}) }) {
            onAllNodesWithTag(AddClusterTags.DEMO).assertCountEquals(0)
        }
    }

    /** Only after Android stopped asking does the notice offer the settings; before, choosing the source asks again. */
    @Test
    fun openSettingsComesOnlyAfterTheCameraWasRefusedForGood() {
        var settings = 0
        val denied = AddClusterSamples.scanRefused(ScanNotice.CAMERA_DENIED)
        ScreenshotMatrix.render(compact, height = 1100, content = { AddClusterScreen(denied, {}, {}, {}) }) {
            onNodeWithText("Choose Scan a QR code again to be asked once more", substring = true).assertExists()
            onAllNodesWithTag(AddClusterTags.CAMERA_SETTINGS).assertCountEquals(0)
        }
        val forGood = AddClusterSamples.scanRefused(ScanNotice.CAMERA_SETTINGS)
        ScreenshotMatrix.render(
            compact,
            height = 1100,
            content = { AddClusterScreen(forGood, {}, {}, {}, onOpenCameraSettings = { settings++ }) },
        ) {
            onNodeWithText("Android no longer asks for camera access", substring = true).assertExists()
            onNodeWithTag(AddClusterTags.CAMERA_SETTINGS).performScrollTo().performClick()
        }
        assertEquals(1, settings)
    }

    /** A file or paste that failed says so under the file and paste buttons, not under the QR code's source. */
    @Test
    fun aFileFailureStandsByTheFileAndPasteButtons() {
        ScreenshotMatrix.render(compact, height = 1400, content = { AddClusterScreen(AddClusterSamples.sourceFailed, {}, {}, {}) }) {
            val paste = onNodeWithTag(AddClusterTags.PASTE).getUnclippedBoundsInRoot()
            val failure = onNodeWithText("expected a mapping at line 1", substring = true).getUnclippedBoundsInRoot()
            val scan = onNodeWithTag(AddClusterTags.SCAN).getUnclippedBoundsInRoot()
            assertTrue(paste.bottom < failure.top && failure.bottom < scan.top, "paste $paste, failure $failure, scan $scan")
        }
    }

    /** "Open settings" reads as part of its notice: the label starts where the notice's text starts. */
    @Test
    fun openSettingsStartsUnderTheNoticeText() {
        val forGood = AddClusterSamples.scanRefused(ScanNotice.CAMERA_SETTINGS)
        ScreenshotMatrix.render(compact, height = 1400, content = { AddClusterScreen(forGood, {}, {}, {}) }) {
            val notice = onNodeWithTag(AddClusterTags.SCAN_NOTICE).getUnclippedBoundsInRoot()
            val label = onNodeWithText("Open settings", useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue(abs((label.left - notice.left).value) < 0.5f, "notice $notice, label $label")
        }
    }

    @Test
    fun theReminderToCloseTheQrCodeShowsOnlyAfterAScan() {
        ScreenshotMatrix.render(compact, content = { AddClusterScreen(AddClusterSamples.contextsScanned, {}, {}, {}) }) {
            onNodeWithText("Scanned. Close the QR code now.").assertExists()
        }
        ScreenshotMatrix.render(compact, content = { AddClusterScreen(AddClusterSamples.contexts, {}, {}, {}) }) {
            onAllNodesWithTag(AddClusterTags.SCANNED).assertCountEquals(0)
        }
    }

    @Test
    fun aBlockedContextSaysWhyAndCannotBeChosen() {
        val intents = mutableListOf<AddClusterIntent>()
        ScreenshotMatrix.render(compact, content = { AddClusterScreen(AddClusterSamples.contexts, intents::add, {}, {}) }) {
            onNodeWithText("The private key does not belong to the certificate.").assertExists()
            onNodeWithTag(AddClusterTags.context("old-laptop")).performScrollTo().performClick()
            onNodeWithTag(AddClusterTags.context("garage-admin")).performScrollTo().performClick()
            onNodeWithTag(AddClusterTags.REVIEW).performScrollTo().performClick()
        }
        assertEquals(listOf(AddClusterIntent.Toggle("garage-admin"), AddClusterIntent.Continue), intents)
    }

    /**
     * An Omni context says why in one reason that asks for a talosconfig with a client certificate, never
     * the parts it lacks, and cannot be chosen; at twice the font size on a 320 dp phone its name and Omni's URL are whole.
     */
    @Test
    fun anOmniContextSaysWhyInOneReasonAndCannotBeChosen() {
        val reason = "This context signs in through Omni, with Omni's own keys instead of a client certificate. poctos connects to " +
            "the machines directly and needs a talosconfig with a client certificate. Ask the Omni admin for one, or use a " +
            "cluster you reach directly."
        val intents = mutableListOf<AddClusterIntent>()
        ScreenshotMatrix.render(compact, height = 1600, content = {
            AddClusterScreen(AddClusterSamples.contextsOmni, intents::add, {}, {})
        }) {
            onNodeWithText(reason).assertExists()
            onNodeWithText("The context has no CA.").assertDoesNotExist()
            onNodeWithText("break-glass", substring = true, ignoreCase = true).assertDoesNotExist()
            onNodeWithTag(AddClusterTags.context("example-omni-cluster")).performScrollTo().performClick()
        }
        assertEquals(emptyList(), intents)
        ScreenshotMatrix.render(compact, height = 4000, width = 320, fontScale = 2f, content = {
            AddClusterScreen(AddClusterSamples.contextsOmni, {}, {}, {})
        }) {
            onNodeWithText(reason).assertExists()
            assertWhole("example-omni-cluster", "https://example.omni.invalid")
        }
    }

    /** A context that only names a cluster for Omni to route to says that, not that it signs in through Omni. */
    @Test
    fun aContextRoutedThroughOmniSaysSoInOneReason() {
        val reason = "This context names an Omni cluster to route through. poctos connects to the machines directly, so it cannot " +
            "use this context. Ask for a talosconfig without Omni routing."
        val routed = Fixtures.omniContext(
            name = "routed",
            endpoints = listOf("omni.invalid:443"),
        ).copy(issues = listOf(ImportIssue.ROUTES_THROUGH_OMNI))
        val state = AddClusterSamples.contextsOmni.copy(contexts = listOf(routed) + AddClusterSamples.contextsOmni.contexts.drop(1))
        ScreenshotMatrix.render(compact, height = 1600, content = { AddClusterScreen(state, {}, {}, {}) }) {
            onNodeWithText(reason).assertExists()
            onNodeWithText("signs in through Omni", substring = true).assertDoesNotExist()
        }
    }

    /** Under each endpoint written as a URL, the address dialled, whole at any font size; under a plain endpoint, nothing. */
    @Test
    fun theReviewSaysWhereAnEndpointWrittenAsAUrlGoes() {
        ScreenshotMatrix.render(compact, height = 1600, content = { AddClusterScreen(AddClusterSamples.reviewUrlEndpoint, {}, {}, {}) }) {
            onNodeWithText(
                "poctos connects to talos.example.invalid:443: a URL without a port goes to 443, as with talosctl, not to apid's 50000.",
            ).assertExists()
            onNodeWithText("poctos connects to [2001:db8:20::11]:50000.").assertExists()
            onAllNodesWithTag(AddClusterTags.DIALLED, useUnmergedTree = true).assertCountEquals(2)
        }
        ScreenshotMatrix.render(compact, height = 6000, width = 320, fontScale = 2f, content = {
            AddClusterScreen(AddClusterSamples.reviewUrlEndpoint, {}, {}, {})
        }) {
            assertWhole(
                "poctos connects to talos.example.invalid:443: a URL without a port goes to 443, as with talosctl, not to apid's 50000.",
                "poctos connects to [2001:db8:20::11]:50000.",
            )
        }
    }

    /**
     * The review shows every endpoint and node whole, the longest a talosconfig can name included (a host of 253
     * characters, as a URL with a port), at twice the font size on a 320 dp phone and at the normal size on a tablet:
     * no line limit, no ellipsis, no cut (an ellipsis would hide part of what the user is to check).
     */
    @Test
    fun theReviewShowsTheLongestEndpointWholeAtEverySize() {
        val host = listOf(63, 63, 63, 61).mapIndexed { i, length -> ('a' + i).toString().repeat(length) }.joinToString(".")
        assertEquals(253, host.length)
        val endpoint = "https://$host:50000"
        val longest = Fixtures.context("far", endpoints = listOf(endpoint, "192.168.10.11")).copy(nodes = listOf(host, "192.168.10.12"))
        val state = AddClusterState(step = AddClusterStep.REVIEW, contexts = listOf(longest), selected = setOf("far"))
        listOf(Triple(320, 2f, 8000), Triple(ScreenshotSize.COMPACT.width, 1f, 3000), Triple(ScreenshotSize.EXPANDED.width, 1f, 3000))
            .forEach { (width, scale, height) ->
                ScreenshotMatrix.render(compact, height = height, width = width, fontScale = scale, content = {
                    AddClusterScreen(state, {}, {}, {})
                }) {
                    assertWhole(endpoint, "192.168.10.11", host, "192.168.10.12")
                    assertWholeContaining("$host:50000.")
                }
            }
    }

    /**
     * "Reading" while the provider delivers; a read that did not arrive, one that a lock cut off and one that could not
     * start behind hanging reads are each said, without the file's name or content.
     */
    @Test
    fun aFileThatDidNotArriveIsSaidBesideOpenFile() {
        ScreenshotMatrix.render(compact, content = { AddClusterScreen(AddClusterState(fileNotice = FileNotice.TIMED_OUT), {}, {}, {}) }) {
            onNodeWithTag(AddClusterTags.FILE_NOTICE).assertExists()
            onNodeWithText("The file did not arrive within 30 seconds", substring = true).assertExists()
        }
        ScreenshotMatrix.render(compact, content = { AddClusterScreen(AddClusterState(fileNotice = FileNotice.INTERRUPTED), {}, {}, {}) }) {
            onNodeWithText("poctos locked while the file was read", substring = true).assertExists()
        }
        ScreenshotMatrix.render(compact, content = { AddClusterScreen(AddClusterState(fileNotice = FileNotice.BUSY), {}, {}, {}) }) {
            onNodeWithText("Two files opened earlier have not arrived yet", substring = true).assertExists()
            // Closing the window ends no wait: only the end of the process frees the reads.
            onNodeWithText(
                "Paste the talosconfig, or close poctos completely (swipe poctos away from the recent apps) and open it again.",
                substring = true,
            ).assertExists()
        }
        ScreenshotMatrix.render(compact, content = {
            AddClusterScreen(AddClusterState(reading = true, readingFile = true), {}, {}, {})
        }) {
            onNodeWithTag(AddClusterTags.OPEN_FILE).assertIsNotEnabled()
            onNodeWithTag(AddClusterTags.SCAN).assertIsNotEnabled()
        }
    }

    @Test
    fun theAdminWarningIsVisibleAndImportStaysPossible() {
        val intents = mutableListOf<AddClusterIntent>()
        ScreenshotMatrix.render(
            compact,
            height = 2000,
            content = { AddClusterScreen(AddClusterSamples.reviewMixed, intents::add, {}, {}) },
        ) {
            onNodeWithText("This certificate is an admin certificate", substring = true).assertExists()
            onNodeWithText("This certificate has no Talos role that can read machines, so every call will be refused.").assertExists()
            onNodeWithTag(AddClusterTags.IMPORT).performScrollTo().performClick()
        }
        assertEquals(listOf<AddClusterIntent>(AddClusterIntent.Import), intents)
    }

    /** Neither says "Recommended", neither speaks of poctos's reboot and shutdown, and the unknown role is named alone. */
    @Test
    fun aWriterOfTalos115AndAnUnknownRoleAreNoReadOnlyKeys() {
        ScreenshotMatrix.render(
            compact,
            height = 1500,
            content = { AddClusterScreen(AddClusterSamples.reviewRoles, {}, {}, {}) },
        ) {
            onNodeWithText("This certificate can do more than read (os:reader, os:content-library:writer).", substring = true)
                .assertExists()
            onNodeWithText("This certificate has a role poctos does not know (os:future:writer),", substring = true).assertExists()
            onNodeWithText("Recommended", substring = true).assertDoesNotExist()
            onNodeWithText("reboots or shuts down", substring = true).assertDoesNotExist()
        }
    }

    /** The role's name comes from the certificate and stands in the warning about it: it cannot turn the warning around. */
    @Test
    fun theNameOfAnUnknownRoleCannotRewriteItsWarning() {
        val hostile = Fixtures.context("hostile", roles = TalosRoles(setOf(TalosRole.READER), listOf("os:\u202Eylno-daer")))
        val state = AddClusterSamples.reviewRoles.copy(contexts = listOf(hostile), selected = setOf("hostile"))
        ScreenshotMatrix.render(compact, height = 1500, content = { AddClusterScreen(state, {}, {}, {}) }) {
            onNodeWithText("a role poctos does not know (os:‹U+202E›ylno-daer),", substring = true).assertExists()
            onNodeWithText("os:reader, os:‹U+202E›ylno-daer").assertExists()
            onNodeWithText("\u202E", substring = true).assertDoesNotExist()
        }
    }

    /** One sentence for each end, and the names under their word, as untrusted text. */
    @Test
    fun anImportALockCutShortSaysWhatWasStored() {
        ScreenshotMatrix.render(compact, height = 1600, content = { AddClusterScreen(AddClusterSamples.importCutSome, {}, {}, {}) }) {
            onNodeWithText(
                "stored only some of the clusters. For the others, import the talosconfig again",
                substring = true,
            ).assertExists()
            val stored = onNodeWithText("Stored", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val notStored = onNodeWithText("Not stored", useUnmergedTree = true).getUnclippedBoundsInRoot()
            listOf("homelab", "garage-admin").forEach {
                val name = onNodeWithText(it, useUnmergedTree = true).getUnclippedBoundsInRoot()
                assertTrue(name.top >= stored.bottom && name.bottom <= notStored.top, it)
            }
            assertTrue(onNodeWithText("basement", useUnmergedTree = true).getUnclippedBoundsInRoot().top >= notStored.bottom)
        }
        ScreenshotMatrix.render(compact, height = 1600, content = { AddClusterScreen(AddClusterSamples.importCutNone, {}, {}, {}) }) {
            onNodeWithText("before it stored a cluster", substring = true).assertExists()
            onNodeWithText("Stored").assertDoesNotExist()
        }
        ScreenshotMatrix.render(compact, height = 1600, content = { AddClusterScreen(AddClusterSamples.importCutAll, {}, {}, {}) }) {
            onNodeWithText("Everything you chose is stored.", substring = true).assertExists()
            onNodeWithText("Not stored").assertDoesNotExist()
        }
        ScreenshotMatrix.render(compact, height = 1600, content = { AddClusterScreen(AddClusterSamples.source, {}, {}, {}) }) {
            onAllNodesWithTag(AddClusterTags.IMPORT_CUT).assertCountEquals(0)
        }
    }

    /** A tick is said: the whole card is one checkbox with its state. */
    @Test
    fun aContextSaysWhetherItIsTicked() {
        ScreenshotMatrix.render(compact, content = { AddClusterScreen(AddClusterSamples.contexts, {}, {}, {}) }) {
            AddClusterSamples.contexts.contexts.filter { it.importable }.forEach {
                val ticked = it.name in AddClusterSamples.contexts.selected
                onNodeWithTag(AddClusterTags.context(it.name)).apply { if (ticked) assertIsOn() else assertIsOff() }
                // In words too: of one that is not ticked TalkBack says nothing by itself.
                onNodeWithTag(AddClusterTags.context(it.name))
                    .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, if (ticked) "Ticked" else "Not ticked"))
            }
        }
    }

    /** The fingerprint is what the review asks to compare: in sight when the step opens, also after a scroll in the last one. */
    @Test
    fun theReviewOpensWithTheFingerprintInSight() {
        var state by mutableStateOf(AddClusterSamples.reviewReader.copy(step = AddClusterStep.CONTEXTS))
        ScreenshotMatrix.render(compact, height = 500, content = { AddClusterScreen(state, {}, {}, {}) }) {
            onNodeWithTag(AddClusterTags.REVIEW).performScrollTo()
            state = AddClusterSamples.reviewReader
            waitForIdle()
            onNodeWithTag(AddClusterTags.BACK).assertIsDisplayed()
            val fingerprint = AddClusterSamples.reviewReader.chosen.first().caFingerprint!!.display
            onNodeWithText(fingerprint, useUnmergedTree = true).assertIsDisplayed()
        }
    }

    /** Talos reads " os:admin" as admin, so the review warns; poctos's writes stay out of the sentence, as of its reach. */
    @Test
    fun anAdminRoleBehindABlankWarnsAndPromisesNoWrite() {
        ScreenshotMatrix.render(compact, height = 2400, content = { AddClusterScreen(AddClusterSamples.reviewHandMade, {}, {}, {}) }) {
            onNodeWithText("This certificate is an admin certificate (‹U+0020›os:admin, ", substring = true).assertExists()
            onNodeWithText("poctos reboots and shuts down nothing with it", substring = true).assertExists()
            onNodeWithText("only inside a write window", substring = true).assertDoesNotExist()
            onAllNodesWithText("“custom, os:reader”, ‹U+2800›", substring = true).assertCountEquals(2)
            onAllNodesWithText("and 36 more", substring = true).assertCountEquals(2)
        }
    }

    /** A role that only writes: the review also says that poctos will show nothing with it. Not so with a reader. */
    @Test
    fun aRoleThatOnlyWritesSaysThatReadsAreRefused() {
        val refused = "Talos will also refuse what poctos reads"
        ScreenshotMatrix.render(compact, height = 2400, content = { AddClusterScreen(AddClusterSamples.reviewHandMade, {}, {}, {}) }) {
            onAllNodesWithText(refused, substring = true).assertCountEquals(1)
        }
        for (reading in listOf(AddClusterSamples.reviewRoles, AddClusterSamples.reviewMixed)) {
            ScreenshotMatrix.render(compact, height = 2400, content = { AddClusterScreen(reading, {}, {}, {}) }) {
                onNodeWithText(refused, substring = true).assertDoesNotExist()
            }
        }
    }

    /** The reason stands by the context, whose name cannot be chosen. */
    @Test
    fun aRoleWithALineBreakSaysWhyItIsRefused() {
        val intents = mutableListOf<AddClusterIntent>()
        val state = AddClusterSamples.contextsHandMade
        ScreenshotMatrix.render(compact, height = 1600, content = { AddClusterScreen(state, intents::add, {}, {}) }) {
            onNodeWithText(
                "A role in the client certificate has a line break or a null character in its name.",
                substring = true,
            ).assertExists()
            onNodeWithTag(AddClusterTags.context("line-break")).performScrollTo().performClick()
        }
        assertEquals(emptyList(), intents)
    }

    @Test
    fun importingDisablesTheButton() {
        ScreenshotMatrix.render(
            compact,
            content = { AddClusterScreen(AddClusterSamples.reviewReader.copy(importing = true), {}, {}, {}) },
        ) {
            onNodeWithTag(AddClusterTags.IMPORT).assertIsNotEnabled()
        }
    }

    /**
     * Rotation keeps the step, because the state lives in the ViewModel, and puts nothing of the talosconfig into the
     * saved state: RecreationTester fails on any value Android could not put in a Bundle, and the screen saves none.
     */
    @Test
    fun recreationKeepsTheReviewWithoutSavingTheTalosconfig() = runDesktopComposeUiTest(width = 400, height = 860) {
        val reader = FakeTalosconfigReader(Outcome.Success(TalosconfigPreview("homelab", AddClusterSamples.reviewReader.contexts)))
        val clusters = FakeClusterRepository()
        val vault = FakeCredentialVault()
        val viewModel = AddClusterViewModel(
            PreviewTalosconfig(reader, clusters),
            ImportClusters(ClusterStore(clusters, vault), SequentialIds("id-"), TestTime()),
            ObserveVaultState(vault),
            WhileUnlocked(FakeClusterSessions()),
            RecordingNavigator(),
            scope = kotlinx.coroutines.CoroutineScope(Dispatchers.Unconfined),
        )
        val recreation = RecreationTester(this)
        recreation.setContent {
            PoctosTheme {
                val state by viewModel.state.collectAsState()
                AddClusterScreen(state, viewModel::onIntent, {}, {})
            }
        }
        viewModel.onIntent(AddClusterIntent.Loaded(SecretValue(KEY_MARKER)))
        waitForIdle()
        onNodeWithTag(AddClusterTags.REVIEW).performClick()
        onNodeWithText("Review before import").assertExists()
        recreation.recreate()
        onNodeWithText("Review before import").assertExists()
        onNodeWithTag(AddClusterTags.IMPORT).assertExists()
    }

    /** Rotation keeps the scanned contexts and the reminder, and saves nothing of the talosconfig. */
    @Test
    fun recreationKeepsTheScannedContextsWithoutSavingTheTalosconfig() = runDesktopComposeUiTest(width = 400, height = 860) {
        val reader = FakeTalosconfigReader(Outcome.Success(TalosconfigPreview("homelab", AddClusterSamples.contextsScanned.contexts)))
        val clusters = FakeClusterRepository()
        val vault = FakeCredentialVault()
        val viewModel = AddClusterViewModel(
            PreviewTalosconfig(reader, clusters),
            ImportClusters(ClusterStore(clusters, vault), SequentialIds("id-"), TestTime()),
            ObserveVaultState(vault),
            WhileUnlocked(FakeClusterSessions()),
            RecordingNavigator(),
            scope = kotlinx.coroutines.CoroutineScope(Dispatchers.Unconfined),
        )
        val recreation = RecreationTester(this)
        recreation.setContent {
            PoctosTheme {
                val state by viewModel.state.collectAsState()
                AddClusterScreen(state, viewModel::onIntent, {}, {})
            }
        }
        viewModel.onIntent(AddClusterIntent.Loaded(SecretValue(KEY_MARKER), ImportSource.QR))
        waitForIdle()
        onNodeWithTag(AddClusterTags.SCANNED).assertExists()
        recreation.recreate()
        onNodeWithTag(AddClusterTags.SCANNED).assertExists()
        onNodeWithTag(AddClusterTags.REVIEW).assertExists()
    }

    private companion object {
        /** What a key starts with. Once in this file, so that the search for secrets takes nothing after it for one. */
        const val KEY_MARKER = "-----BEGIN ED25519 PRIVATE KEY-----"
    }
}
