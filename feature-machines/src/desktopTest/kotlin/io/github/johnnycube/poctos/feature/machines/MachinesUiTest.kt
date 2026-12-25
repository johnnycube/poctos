package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.UnmetCondition
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.assertWhole
import io.github.johnnycube.poctos.ui.testing.assertWholeContaining
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MachinesUiTest {
    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)

    /**
     * On an expanded window the machine reads in two columns, as pock8s's detail: what the machine is (status, version,
     * memory and load) beside what runs on it (services, etcd). A phone stacks them in one. The actions end where the
     * content ends, not at the far edge of a wider window.
     */
    @Test
    fun onAnExpandedWindowTheMachineHasTwoColumns() {
        val expanded = ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.DARK)
        ScreenshotMatrix.render(expanded, content = { MachineScreen(MachineSamples.controlPlane, {}) }) {
            val status = onNodeWithTag(MachineTags.STATUS).getUnclippedBoundsInRoot()
            val resources = onNodeWithTag(MachineTags.RESOURCES).getUnclippedBoundsInRoot()
            val services = onNodeWithTag(MachineTags.SERVICES).getUnclippedBoundsInRoot()
            val etcd = onNodeWithTag(MachineTags.ETCD).getUnclippedBoundsInRoot()
            val refresh = onNodeWithTag(MachineTags.REFRESH).getUnclippedBoundsInRoot()
            assertTrue(services.left >= status.right, "the services stand beside the status")
            assertEquals(status.top, services.top, "both columns start at the same height")
            assertTrue(etcd.left >= resources.right && etcd.top > services.top, "etcd follows the services in their column")
            assertTrue(refresh.right <= services.right, "refresh ends at ${refresh.right}, the content at ${services.right}")
        }
        ScreenshotMatrix.render(compact, height = 1500, content = { MachineScreen(MachineSamples.controlPlane, {}) }) {
            val status = onNodeWithTag(MachineTags.STATUS).getUnclippedBoundsInRoot()
            val services = onNodeWithTag(MachineTags.SERVICES).getUnclippedBoundsInRoot()
            assertTrue(services.top >= status.bottom && services.left == status.left, "a phone has one column")
        }
    }

    /** The two columns need room: in the pane beside the member list on a medium window the machine keeps one. */
    @Test
    fun aNarrowPaneKeepsOneColumn() {
        val medium = ScreenshotVariant(ScreenshotSize.MEDIUM, ScreenshotTheme.DARK)
        ScreenshotMatrix.render(medium, width = 400, height = 1500, content = { MachineScreen(MachineSamples.controlPlane, {}) }) {
            val status = onNodeWithTag(MachineTags.STATUS).getUnclippedBoundsInRoot()
            val services = onNodeWithTag(MachineTags.SERVICES).getUnclippedBoundsInRoot()
            assertTrue(services.top >= status.bottom, "the services below the status")
        }
    }

    /** Twice the font size at medium width: one column again, every name whole. */
    @Test
    fun atTwiceTheFontSizeAtMediumWidthTheMachineShowsWholeNames() {
        val medium = ScreenshotVariant(ScreenshotSize.MEDIUM, ScreenshotTheme.DARK)
        val state = MachineSamples.controlPlane
        val services = (state.detail!!.services as Outcome.Success).value.map { it.id }
        val members = (state.detail.etcd!!.members as Outcome.Success).value.map { it.hostname }
        ScreenshotMatrix.render(medium, height = 2400, fontScale = 2f, content = { MachineScreen(state, {}) }) {
            val status = onNodeWithTag(MachineTags.STATUS).getUnclippedBoundsInRoot()
            assertTrue(onNodeWithTag(MachineTags.SERVICES).getUnclippedBoundsInRoot().top >= status.bottom, "one column")
            assertWhole(state.route.hostname, "control plane · ${state.route.node}")
            assertWhole(*services.toTypedArray())
            assertWhole(*members.toTypedArray())
        }
    }

    /**
     * At twice the font size on a 320 dp phone, every name and address is whole, wrapped where it must: cut to one line,
     * the three control planes all read "talo…".
     */
    @Test
    fun atTwiceTheFontSizeTheMemberListShowsWholeNames() {
        val rows = MachineSamples.members.rows.map { it.member }
        ScreenshotMatrix.render(compact, height = 2400, width = 320, fontScale = 2f, content = {
            MembersScreen(MachineSamples.members, {})
        }) {
            assertWhole(*rows.map { it.hostname }.toTypedArray())
            assertWhole(*rows.map { listOf(it.node, it.operatingSystem).filter(String::isNotBlank).joinToString(" · ") }.toTypedArray())
            assertWhole("nodeReady: kubelet is not healthy")
        }
    }

    /**
     * A failure that stands for the whole screen is never cut; what a server adds to one in a row folds to two lines
     * and offers "Show all", as the row has room for little.
     */
    @Test
    fun atTwiceTheFontSizeFailuresAreWholeOrOfferTheRest() {
        ScreenshotMatrix.render(compact, height = 2400, width = 320, fontScale = 2f, content = {
            MembersScreen(MachineSamples.membersLocalNetwork, {})
        }) {
            assertWholeContaining("local network access")
        }
        ScreenshotMatrix.render(compact, height = 2400, width = 320, fontScale = 2f, content = {
            MembersScreen(MachineSamples.membersLongFailure, {})
        }) {
            val more = onAllNodesWithText("Show all", useUnmergedTree = true).fetchSemanticsNodes()
            assertTrue(more.isNotEmpty(), "a long failure offers the rest")
        }
    }

    /**
     * A failed refresh keeps the last answers below its failure. At twice the font size on a 320 dp phone the failure
     * alone is taller than the screen: it scrolls with the parts, whole, and the services can still be reached.
     */
    @Test
    fun aRefreshFailureScrollsWithThePartsAndIsWhole() {
        assertTrue(MachineSamples.LONG_SERVER_MESSAGE.length in 280..300, "about the gateway's cap of 300")
        val phone = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)
        ScreenshotMatrix.render(phone, width = 320, fontScale = 2f, content = { MachineScreen(MachineSamples.refreshFailed, {}) }) {
            assertWholeContaining(MachineSamples.REFRESH_FAILURE_END)
            onNodeWithTag(MachineTags.SERVICES).performScrollTo().assertIsDisplayed()
        }
    }

    /** In two columns a failed refresh stands at the top of the first; the second still starts at the top. */
    @Test
    fun inTwoColumnsARefreshFailureLeadsTheFirstColumn() {
        val expanded = ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.DARK)
        ScreenshotMatrix.render(expanded, fontScale = 2f, width = 1400, content = { MachineScreen(MachineSamples.refreshFailed, {}) }) {
            assertWholeContaining(MachineSamples.REFRESH_FAILURE_END)
            val services = onNodeWithTag(MachineTags.SERVICES)
            services.assertIsDisplayed()
            val status = onNodeWithTag(MachineTags.STATUS).performScrollTo().assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue(services.getUnclippedBoundsInRoot().left >= status.right, "two columns")
        }
    }

    /** The short forms on the screen in words, beside what is drawn. */
    @Test
    fun aMachineIsSaidInWords() {
        val state = MachineSamples.controlPlane
        val detail = state.detail!!
        val memory = (detail.memory as Outcome.Success).value
        val etcd = (detail.etcd!!.status as Outcome.Success).value
        val load = (detail.load as Outcome.Success).value
        fun words(bytes: Long) = Format.bytes(bytes).replace("GiB", "gibibytes").replace("MiB", "mebibytes").replace("KiB", "kibibytes")
        ScreenshotMatrix.render(compact, height = 4000, content = {
            Column {
                AutoRefreshPaused()
                MachineScreen(state, {})
            }
        }) {
            for (said in listOf(
                "control plane, ${state.route.node}",
                "${words(memory.usedBytes)} of ${words(memory.totalBytes)} used (${Format.percent(memory.usedFraction)})",
                "Load ${Format.load(load.load1)}, ${Format.load(load.load5)}, ${Format.load(load.load15)}",
                "Database ${words(etcd.dbSizeBytes)}, ${words(etcd.dbSizeInUseBytes)} in use",
                "Every 30 seconds is paused until a refresh gets an answer.",
            )) {
                onNodeWithContentDescription(said).assertExists()
            }
            onNodeWithText("control plane · ${state.route.node}").assertExists()
        }
    }

    /** What keeps a machine from being ready, and what etcd complains of, are the machine's words and can be long. */
    @Test
    fun aLongConditionAndALongEtcdErrorOfferTheRest() {
        val state = MachineSamples.controlPlane
        val detail = state.detail!!
        val long = "the kubelet did not answer its health check and will be asked again; ".repeat(6)
        val status = (detail.status as Outcome.Success).value.copy(
            ready = false,
            unmetConditions = listOf(UnmetCondition("nodeReady", long)),
        )
        val etcd = detail.etcd!!
        val alarmed = (etcd.status as Outcome.Success).value.copy(errors = listOf(long, "again: $long"))
        val troubled = state.copy(
            detail = detail.copy(status = Outcome.Success(status), etcd = etcd.copy(status = Outcome.Success(alarmed))),
        )
        ScreenshotMatrix.render(compact, height = 6000, width = 320, fontScale = 2f, content = { MachineScreen(troubled, {}) }) {
            for (said in listOf("Show all of the condition nodeReady", "Show all of etcd error 1", "Show all of etcd error 2")) {
                onNodeWithContentDescription(said).assertHasClickAction()
            }
        }
    }

    @Test
    fun atTwiceTheFontSizeTheMachineShowsWholeNames() {
        val state = MachineSamples.controlPlane
        val detail = state.detail!!
        val version = (detail.version as Outcome.Success).value
        val services = (detail.services as Outcome.Success).value.map { it.id }
        val members = (detail.etcd!!.members as Outcome.Success).value.map { it.hostname }
        ScreenshotMatrix.render(compact, height = 4000, width = 320, fontScale = 2f, content = { MachineScreen(state, {}) }) {
            assertWhole(state.route.hostname, "control plane · ${state.route.node}")
            assertWhole("${version.arch} · ${version.platform} · ${version.sha.take(7)}")
            assertWhole(*services.toTypedArray())
            assertWhole(*members.toTypedArray())
        }
    }

    @Test
    fun tappingAMachineOpensItAndRefreshAsksAgain() {
        val intents = mutableListOf<MembersIntent>()
        ScreenshotMatrix.render(compact, content = { MembersScreen(MachineSamples.members, intents::add) }) {
            onNodeWithTag(MembersTags.member("talos-worker-2")).performScrollTo().performClick()
            onNodeWithTag(MembersTags.REFRESH).performClick()
        }
        assertEquals(listOf(MembersIntent.Open(MachineSamples.members.rows[4].member), MembersIntent.Refresh), intents)
    }

    @Test
    fun aNodeFailureIsOnItsRowAndTheOthersStillShowTheirStatus() {
        ScreenshotMatrix.render(compact, content = { MembersScreen(MachineSamples.members, {}) }) {
            // One stop for a screen reader, its status with it.
            onNodeWithContentDescription("Cannot be reached or verified", substring = true).assertExists()
            onNodeWithContentDescription("Asking", substring = true).assertExists()
            // The row's own reason, besides the health's finding that names the machine.
            onNode(hasContentDescription("nodeReady", substring = true) and !hasTestTag(NoticeTags.finding(0))).assertExists()
        }
    }

    /** A service row follows its log, the kernel row the kernel log; the row of the log open beside is selected. */
    @Test
    fun aServiceRowAndTheKernelRowOpenTheirLogs() {
        val intents = mutableListOf<MachineIntent>()
        val state = MachineSamples.troubledWorker.copy(openLog = LogSource.Service("kubelet"))
        ScreenshotMatrix.render(compact, height = 2000, content = { MachineScreen(state, intents::add) }) {
            onNodeWithTag(MachineTags.service("apid")).onChildren().filterToOne(hasClickAction()).performScrollTo().performClick()
            onNodeWithTag(MachineTags.KERNEL_LOG).performScrollTo().performClick()
            onNodeWithTag(MachineTags.service("kubelet")).onChildren().filterToOne(hasClickAction()).assert(hasStateDescription("Open"))
            onNodeWithTag(MachineTags.KERNEL_LOG).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        }
        val expected = listOf(MachineIntent.OpenLog(LogSource.Service("apid")), MachineIntent.OpenLog(LogSource.Kernel))
        assertEquals<List<MachineIntent>>(expected, intents)
    }

    @Test
    fun theOpenMachineSaysSoAndIsNoToggle() {
        ScreenshotMatrix.render(compact, content = { MembersScreen(MachineSamples.membersSelected, {}) }) {
            onNodeWithTag(MembersTags.member("talos-worker-2")).performScrollTo()
                .assert(hasStateDescription("Open")).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
        }
    }

    @Test
    fun theLocalNetworkFailureOffersToGrantAccess() {
        val intents = mutableListOf<MembersIntent>()
        ScreenshotMatrix.render(compact, content = { MembersScreen(MachineSamples.membersLocalNetwork, intents::add) }) {
            onNodeWithText("Grant access").performClick()
        }
        assertEquals(listOf<MembersIntent>(MembersIntent.Resolve), intents)
    }

    @Test
    fun anUnhealthyServiceComesFirstAndARefusedPartSaysSo() {
        ScreenshotMatrix.render(compact, height = 1300, content = { MachineScreen(MachineSamples.troubledWorker, {}) }) {
            val kubelet = onNodeWithTag(MachineTags.service("kubelet")).getUnclippedBoundsInRoot().top
            val apid = onNodeWithTag(MachineTags.service("apid")).getUnclippedBoundsInRoot().top
            assertTrue(kubelet < apid, "the unhealthy kubelet comes before the healthy apid")
            onNodeWithText("connection refused", substring = true).assertExists()
            onNodeWithText("not authorized", substring = true).assertExists()
            onNodeWithTag(MachineTags.ETCD).assertDoesNotExist()
        }
    }

    @Test
    fun aControlPlaneShowsEtcdWithItsLeader() {
        ScreenshotMatrix.render(compact, height = 1500, content = { MachineScreen(MachineSamples.controlPlane, {}) }) {
            onNodeWithTag(MachineTags.ETCD).performScrollTo().assertExists()
            onNodeWithText("This member follows 1a2b3c00").assertExists()
            onNodeWithText("this node").assertExists()
        }
    }

    @Test
    fun aHostnameThatFitsSharesTheLineWithTheActions() {
        ScreenshotMatrix.render(compact, content = { MachineScreen(MachineSamples.controlPlane, {}) }) {
            val title = onNodeWithTag(MachineTags.TITLE).getUnclippedBoundsInRoot()
            val refresh = onNodeWithTag(MachineTags.REFRESH).getUnclippedBoundsInRoot()
            assertTrue(title.top < refresh.bottom && title.bottom > refresh.top, "the title is on the line of the actions")
            assertTrue(title.right < refresh.left, "the title ends before the actions")
        }
    }

    /** A long hostname is not shortened to fit beside the actions: it gets the lines below them, at the full width. */
    @Test
    fun aLongHostnameIsShownWholeBelowTheActions() {
        var oneLine = 0.dp
        ScreenshotMatrix.render(compact, content = { MachineScreen(MachineSamples.controlPlane, {}) }) {
            oneLine = onNodeWithTag(MachineTags.TITLE).getUnclippedBoundsInRoot().let { it.bottom - it.top }
        }
        ScreenshotMatrix.render(compact, content = { MachineScreen(MachineSamples.longHostname, {}) }) {
            val title = onNodeWithTag(MachineTags.TITLE).getUnclippedBoundsInRoot()
            val refresh = onNodeWithTag(MachineTags.REFRESH).getUnclippedBoundsInRoot()
            assertTrue(title.top >= refresh.bottom, "the title starts below the actions")
            assertTrue(title.right > refresh.left, "the title uses the width under the actions")
            assertTrue(title.bottom - title.top > oneLine, "the title wraps instead of being cut")
        }
    }

    /**
     * Drawn below the actions or beside them, the title is read first: by position alone the actions would come before a
     * title that is drawn below them. The order is the one Compose's traversal sort gives, see [readingOrder].
     */
    @Test
    fun theTitleIsReadBeforeTheActions() {
        for (sample in listOf(MachineSamples.controlPlane, MachineSamples.longHostname)) {
            ScreenshotMatrix.render(compact, content = { MachineScreen(sample, {}) }) {
                val order = readingOrder(onRoot(useUnmergedTree = true).fetchSemanticsNode()).map { it.id }
                fun place(what: String, node: SemanticsNodeInteraction): Int =
                    order.indexOf(node.fetchSemanticsNode().id).also { assertTrue(it >= 0, "$what is read at all") }
                val title = place("the title", onNodeWithTag(MachineTags.TITLE, useUnmergedTree = true))
                val autoRefresh = place(
                    "the auto refresh choice",
                    onNodeWithContentDescription("every 30 seconds while this screen is open", substring = true, useUnmergedTree = true),
                )
                val refresh = place("refresh", onNodeWithTag(MachineTags.REFRESH, useUnmergedTree = true))
                val address = place("the address", onNodeWithText(sample.route.node, substring = true, useUnmergedTree = true))
                assertEquals(
                    listOf(title, autoRefresh, refresh, address).sorted(),
                    listOf(title, autoRefresh, refresh, address),
                    "${sample.route.hostname}: title, auto refresh, refresh, address are read in this order",
                )
            }
        }
    }

    /**
     * The auto refresh choice is the ViewModel's, kept in its saved state, so a lock that removes the screen keeps it
     * (AutoRefreshLockUiTest): the toggle shows the choice and asks to change it, on both screens.
     */
    @Test
    fun theAutoRefreshToggleShowsTheChoiceAndAsksToChangeIt() = runDesktopComposeUiTest(width = 400, height = 860) {
        val intents = mutableListOf<Any>()
        var machine by mutableStateOf(false)
        setContent {
            PoctosTheme {
                if (machine) {
                    MachineScreen(MachineSamples.controlPlane.copy(autoRefresh = true), { intents += it })
                } else {
                    MembersScreen(MachineSamples.members.copy(autoRefresh = true), { intents += it })
                }
            }
        }
        onNodeWithContentDescription("every 30 seconds while this screen is open", substring = true).assertIsSelected().performClick()
        machine = true
        onNodeWithContentDescription("every 30 seconds while this screen is open", substring = true).assertIsSelected().performClick()
        assertEquals(listOf(MembersIntent.AutoRefresh(false), MachineIntent.AutoRefresh(false)), intents)
    }

    /**
     * Turned on and off, "Every 30 s" takes the same room, so neither the title nor Refresh moves, and keeps its target of
     * 48 dp; also at twice the font size on a 320 dp phone.
     */
    @Test
    fun theAutoRefreshToggleMovesNothingInTheTitle() {
        for ((width, fontScale) in listOf(400 to 1f, 320 to 2f)) {
            val places = listOf(false, true).map { on ->
                val state = MachineSamples.members.copy(autoRefresh = on)
                var found = emptyList<DpRect>()
                ScreenshotMatrix.render(compact, width = width, fontScale = fontScale, content = { MembersScreen(state, {}) }) {
                    val toggle = onNodeWithTag(MembersTags.AUTO_REFRESH)
                    if (on) toggle.assertIsSelected() else toggle.assertIsNotSelected()
                    toggle.assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
                    assertEquals(Role.Checkbox, toggle.fetchSemanticsNode().config[SemanticsProperties.Role])
                    found =
                        listOf(toggle, onNodeWithTag(MembersTags.REFRESH), onNodeWithText("Machines")).map { it.getUnclippedBoundsInRoot() }
                }
                found
            }
            assertEquals(places[0], places[1], "$width dp at $fontScale")
        }
    }

    /** What is not well with a service is said in the app's word, not only drawn as its glyph; "Running" is enough for the others. */
    @Test
    fun aServiceThatIsNotHealthySaysSo() {
        val state = MachineSamples.troubledWorker
        ScreenshotMatrix.render(
            ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK),
            height = 2600,
            content = { MachineScreen(state, {}) },
        ) {
            fun said(service: String) = onNodeWithTag(MachineTags.serviceLog(service)).fetchSemanticsNode().config
                .getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            assertEquals(listOf("Failed"), said("kubelet"))
            assertEquals(emptyList(), said("apid"))
        }
    }
}

/**
 * The nodes of a screen in the order a screen reader moves through them: Compose's own sort of the semantics tree, by
 * traversal groups, position and traversal index, called the way its Android accessibility delegate calls it. The sort
 * is internal to Compose, so it is reached by name; after a Compose update that moves it this fails, and the order has
 * to be proven again. It runs on the desktop here: what TalkBack then says on a device is not part of this.
 */
private fun readingOrder(root: SemanticsNode): List<SemanticsNode> {
    val sort = Class.forName("androidx.compose.ui.semantics.SemanticsSortKt").declaredMethods
        .single { it.name.substringBefore('$') == "subtreeSortedByGeometryGrouping" }
        .apply { isAccessible = true }
    val everyNode: (SemanticsNode) -> Boolean = { true }
    // isScreenReaderFocusable of the delegate: a node that merges its descendants, or a leaf with something to say.
    val focusable: (SemanticsNode) -> Boolean = { node ->
        val config = node.config
        val speaks = config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() != null ||
            config.getOrNull(SemanticsProperties.Text)?.firstOrNull() != null ||
            config.getOrNull(SemanticsProperties.StateDescription) != null ||
            config.getOrNull(SemanticsProperties.ToggleableState) != null ||
            config.getOrNull(SemanticsProperties.Selected) != null
        config.isMergingSemanticsOfDescendants || (speaks && node.children.isEmpty())
    }
    @Suppress("UNCHECKED_CAST")
    return sort.invoke(null, root, everyNode, focusable, listOf(root)) as List<SemanticsNode>
}
