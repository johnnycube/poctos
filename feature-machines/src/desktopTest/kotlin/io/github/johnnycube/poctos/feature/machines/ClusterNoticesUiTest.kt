package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.CertificateKind
import io.github.johnnycube.poctos.domain.model.KubernetesApi
import io.github.johnnycube.poctos.domain.model.KubernetesServer
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.Pock8sState
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.status.ClusterHealthReport
import io.github.johnnycube.poctos.domain.status.HealthFinding
import io.github.johnnycube.poctos.domain.status.NoLeaderWatch
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.ui.testing.RecreationTester
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.assertWhole
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the member list says about the cluster as a whole, as a user and a screen reader meet it. */
@OptIn(ExperimentalTestApi::class)
class ClusterNoticesUiTest {
    /** A line about one machine leads to it, by touch and by key; one about the cluster is no button. */
    @Test
    fun aFindingOfOneMachineOpensIt() = runDesktopComposeUiTest(width = 400, height = 1400) {
        val opened = mutableListOf<MembersIntent>()
        setContent { PoctosTheme { MembersScreen(MachineSamples.members, opened::add) } }
        val findings = MachineSamples.members.health!!.findings
        val index = findings.indexOfFirst { it.machine == "talos-worker-2" }
        onNodeWithTag(NoticeTags.finding(index)).assertHasClickAction().assertHeightIsAtLeast(48.dp).performClick()
        onNodeWithTag(NoticeTags.finding(index)).requestFocus().performKeyInput { pressKey(Key.Enter) }
        val member = MachineSamples.members.rows.single { it.member.hostname == "talos-worker-2" }.member
        assertEquals(List<MembersIntent>(2) { MembersIntent.Open(member) }, opened)
    }

    /** Which of two machines of one name it means cannot be told. */
    @Test
    fun aFindingThatNamesNoSingleMachineIsNoButton() = runDesktopComposeUiTest(width = 400, height = 1400) {
        val report = ClusterHealthReport(
            findings = listOf(
                HealthFinding.EtcdQuorumLost(answered = 3),
                HealthFinding.EtcdMemberNotSeen("talos-cp-9"),
                HealthFinding.MachineUnreachable("twin", TalosFailure.Timeout),
            ),
            asking = 0,
            ready = 1,
            machines = 2,
            etcdHealthy = 1,
            etcdVoting = 3,
        )
        assertEquals(listOf(null, null, "twin"), report.findings.map { it.machine })
        val twins = MachineSamples.members.rows.take(2).map { it.copy(member = it.member.copy(hostname = "twin")) }
        setContent { PoctosTheme { HealthBlock(report, MembersState(rows = twins)) { _, _ -> } } }
        report.findings.indices.forEach { onNodeWithTag(NoticeTags.finding(it)).assertHasNoClickAction() }
    }

    @Test
    fun theNoticesSayTheirDatesAndTheVersions() = runDesktopComposeUiTest(width = 400, height = 1600) {
        setContent { PoctosTheme { MembersScreen(MachineSamples.membersNotices, {}) } }
        onNodeWithTag(NoticeTags.certificate(CertificateKind.CLIENT)).assert(stateIs("Warning"))
        onNodeWithTag(NoticeTags.certificate(CertificateKind.CA)).assert(stateIs("Failed"))
        onNodeWithText("2026-12-20", substring = true).assertExists()
        onNodeWithText("CA of this cluster expired on 2026-12-01", substring = true).assertExists()
        onNodeWithText("v1.14.6 on 1, v1.14.7 on 4", substring = true).assertExists()
    }

    /** Both can be long at once, with a very large font on a narrow phone: each button says whose rest it shows. */
    @Test
    fun theRestOfEachCertificateNoticeIsNamed() = ScreenshotMatrix.render(
        ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK),
        height = 6000,
        width = 200,
        fontScale = 2f,
        content = { MembersScreen(MachineSamples.membersNotices, {}) },
    ) {
        onNodeWithContentDescription("Show all of the notice on the client certificate").assertHasClickAction()
        onNodeWithContentDescription("Show all of the notice on the CA").assertHasClickAction()
    }

    @Test
    fun theHealthNamesEachFindingAndCounts() = runDesktopComposeUiTest(width = 400, height = 1600) {
        setContent { PoctosTheme { MembersScreen(MachineSamples.members, {}) } }
        onNodeWithText("talos-cp-3 does not answer.", substring = true).assertExists()
        onNodeWithText("talos-worker-2: nodeReady: kubelet is not healthy", substring = true).assertExists()
        onNodeWithText("2 of 5 machines ready", substring = true).assertExists()
    }

    /** With a control plane node out of reach, a lost quorum is what the reachable members show, said so. */
    @Test
    fun aLostQuorumWithANodeOutOfReachSaysWhatThePhoneCanSee() = runDesktopComposeUiTest(width = 400, height = 1600) {
        val members = MachineSamples.members
        val etcd = members.etcd.mapValues { (_, answer) ->
            (answer as? Outcome.Success)?.let { Outcome.Success(Fixtures.etcdNoLeader(it.value.memberId)) } ?: answer
        }
        setContent { PoctosTheme { MembersScreen(members.copy(etcd = etcd, noLeader = NoLeaderWatch(lasting = true)), {}) } }
        onNodeWithText("The etcd members the phone can reach have no leader", substring = true).assertExists()
        onNodeWithText("and 1 of the control plane nodes did not answer", substring = true).assertExists()
    }

    @Test
    fun aHealthyClusterSaysSoInOneLine() = runDesktopComposeUiTest(width = 400, height = 1200) {
        setContent { PoctosTheme { MembersScreen(MachineSamples.membersHealthy, {}) } }
        onNodeWithText("Every machine ready and etcd healthy", substring = true).assertExists()
        onNodeWithText("etcd 3 of 3 healthy", substring = true).assertExists()
    }

    /** A heading, the address in one stop that says what it is, and a button that asks for exactly one thing. */
    @Test
    fun theWayToPock8sIsAHeadingAnAddressAndAButton() = runDesktopComposeUiTest(width = 400, height = 1600) {
        val intents = mutableListOf<MembersIntent>()
        setContent { PoctosTheme { MembersScreen(MachineSamples.membersBridge, { intents += it }) } }
        onNodeWithText("Kubernetes API").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        onNodeWithTag(BridgeTags.ADDRESS).assertTextEquals("Cluster endpoint", "https://k8s.homelab.example:6443")
        onNodeWithTag(BridgeTags.OPEN).assertTextEquals("Open in pock8s").assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).performClick()
        assertEquals(listOf<MembersIntent>(MembersIntent.OpenInPock8s), intents)
    }

    @Test
    fun theWayToPock8sSaysWhatItCannotDo() = runDesktopComposeUiTest(width = 400, height = 1600) {
        var bridge by mutableStateOf(MachineSamples.bridge)
        setContent { PoctosTheme { MembersScreen(MachineSamples.membersBridge.copy(bridge = bridge), {}) } }
        val action = onNodeWithTag(BridgeTags.OPEN)

        bridge = MachineSamples.bridge.copy(api = KubernetesApi.ApiServer(KubernetesServer.of("10.20.0.11", 6443)!!))
        onNodeWithTag(BridgeTags.ADDRESS)
            .assertTextEquals("An API server of the cluster; its endpoint is not known", "https://10.20.0.11:6443")
        action.assertTextEquals("Open in pock8s")

        bridge = MachineSamples.bridge.copy(api = KubernetesApi.Unknown)
        onNodeWithTag(BridgeTags.ADDRESS).assertTextEquals("Kubernetes address unknown")
        action.assertTextEquals("Open pock8s")

        bridge = MachineSamples.bridge.copy(app = Pock8sState.WITHOUT_ENTRY)
        onNodeWithText("cannot be told which cluster to open", substring = true).assertExists()
        action.assertTextEquals("Open pock8s")

        bridge = MachineSamples.bridge.copy(app = Pock8sState.FOREIGN_SIGNER)
        onNodeWithText("The installed pock8s is not signed by its developer.").assertExists()
        action.assertDoesNotExist()

        bridge = MachineSamples.bridge.copy(app = Pock8sState.NOT_INSTALLED)
        onNodeWithText("pock8s, the Kubernetes app of the same developer, is not installed.").assertExists()
        action.assertDoesNotExist()
        onNodeWithTag(BridgeTags.ADDRESS).assertTextContains("https://k8s.homelab.example:6443")
    }

    /** Nothing leaves the app that the screen did not show: the longest address is whole on a small phone at twice the font size. */
    @Test
    fun theLongestAddressIsWholeAtTwiceTheFontSize() {
        val label = "a".repeat(63)
        val longest = KubernetesServer.of("$label.$label.$label.${"a".repeat(50)}", 6443)!!
        val members = MachineSamples.membersBridge.copy(bridge = MachineSamples.bridge.copy(api = KubernetesApi.ClusterEndpoint(longest)))
        val phone = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)
        ScreenshotMatrix.render(phone, height = 2600, width = 320, fontScale = 2f, content = { MembersScreen(members, {}) }) {
            assertWhole(longest.url)
        }
    }

    /**
     * While the address is asked the block already stands, as high as it will be, and its action waits. An answer
     * without an address keeps that height too: the line of the address stays, empty.
     */
    @Test
    fun whileTheAddressIsAskedTheBlockKeepsItsPlace() = runDesktopComposeUiTest(width = 400, height = 1600) {
        val intents = mutableListOf<MembersIntent>()
        var bridge by mutableStateOf(MachineSamples.bridge.copy(api = null))
        setContent { PoctosTheme { MembersScreen(MachineSamples.membersBridge.copy(bridge = bridge), { intents += it }) } }
        val asking = onNodeWithTag(BridgeTags.BRIDGE).getUnclippedBoundsInRoot()
        onNodeWithTag(BridgeTags.ADDRESS).assertContentDescriptionEquals("Looking for the Kubernetes address")
        onNodeWithTag(BridgeTags.OPEN).assertTextEquals("Open in pock8s").assertIsNotEnabled().performClick()
        assertEquals(emptyList(), intents)
        bridge = MachineSamples.bridge
        assertEquals(asking, onNodeWithTag(BridgeTags.BRIDGE).getUnclippedBoundsInRoot(), "nothing moves when the address comes")
        onNodeWithTag(BridgeTags.OPEN).assertIsEnabled()

        bridge = MachineSamples.bridge.copy(api = null)
        onNodeWithTag(BridgeTags.OPEN).assertIsNotEnabled()
        bridge = MachineSamples.bridge.copy(api = KubernetesApi.Unknown)
        onNodeWithTag(BridgeTags.ADDRESS).assertTextEquals("Kubernetes address unknown")
        onNodeWithTag(BridgeTags.OPEN).assertTextEquals("Open pock8s").assertIsEnabled()
        assertEquals(asking, onNodeWithTag(BridgeTags.BRIDGE).getUnclippedBoundsInRoot(), "nothing moves when no address comes")
    }

    /** What the tap found is announced. On a visit or a refresh the same line is read in its turn, as the others. */
    @Test
    fun theStateSentenceIsAnnouncedOnlyAfterATap() = runDesktopComposeUiTest(width = 400, height = 1600) {
        val found = MachineSamples.membersBridge.copy(bridge = MachineSamples.bridge.copy(app = Pock8sState.FOREIGN_SIGNER))
        var members by mutableStateOf(found)
        setContent { PoctosTheme { MembersScreen(members, {}) } }
        val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        onNodeWithTag(BridgeTags.STATE).assert(polite.not())
        members = MachineSamples.membersBridge
        waitForIdle()
        onNodeWithTag(BridgeTags.OPEN).performClick()
        members = found
        waitForIdle()
        onNodeWithTag(BridgeTags.STATE).assert(polite)
    }

    /** A list without machines says why, and nothing about another app; until the cluster is asked there is no row either. */
    @Test
    fun noMachinesAndNoAnswerShowNoWayToPock8s() = runDesktopComposeUiTest(width = 400, height = 1600) {
        var state by mutableStateOf(MachineSamples.membersEmpty.copy(bridge = MachineSamples.bridge))
        setContent { PoctosTheme { MembersScreen(state, {}) } }
        onNodeWithTag(BridgeTags.BRIDGE).assertDoesNotExist()
        state = MachineSamples.membersHealthy
        onNodeWithTag(BridgeTags.BRIDGE).assertDoesNotExist()
        state = MachineSamples.membersBridge
        onNodeWithTag(BridgeTags.BRIDGE).assertExists()
    }

    @Test
    fun theCertificateNoticeStaysBelowAFailedList() = runDesktopComposeUiTest(width = 400, height = 900) {
        setContent { PoctosTheme { MembersScreen(MachineSamples.membersCertificateExpired, {}) } }
        onNodeWithTag(NoticeTags.certificate(CertificateKind.CLIENT)).performScrollTo().assert(stateIs("Failed"))
    }

    /** Three findings show; **Show all** shows the rest and stays open through a rotation. */
    @Test
    fun moreThanThreeFindingsFoldAndShowAllSurvivesARecreation() = runDesktopComposeUiTest(width = 400, height = 1600) {
        val down = TalosFailure.Unreachable("no route to host")
        val rows = MachineSamples.members.rows.mapIndexed { index, row ->
            if (index ==
                0
            ) {
                row
            } else {
                row.copy(status = NodeStatus.Failed(down))
            }
        }
        val state = MachineSamples.members.copy(rows = rows)
        val recreation = RecreationTester(this)
        recreation.setContent { PoctosTheme { MembersScreen(state, {}) } }
        onNodeWithTag(NoticeTags.finding(3)).assertDoesNotExist()
        // The button says what it shows, and whether that is open.
        fun offers(action: SemanticsPropertyKey<*>) =
            action in onNodeWithTag(NoticeTags.SHOW_ALL_FINDINGS).performScrollTo().fetchSemanticsNode().config
        onNodeWithTag(NoticeTags.SHOW_ALL_FINDINGS).assertContentDescriptionContains("findings", substring = true)
        assertEquals(true to false, offers(SemanticsActions.Expand) to offers(SemanticsActions.Collapse))
        onNodeWithTag(NoticeTags.SHOW_ALL_FINDINGS).performScrollTo().performClick()
        onNodeWithTag(NoticeTags.SHOW_ALL_FINDINGS).assertContentDescriptionContains("findings", substring = true)
        assertEquals(false to true, offers(SemanticsActions.Expand) to offers(SemanticsActions.Collapse))
        onNodeWithTag(NoticeTags.finding(3)).assertExists()
        recreation.recreate()
        onNodeWithTag(NoticeTags.finding(3)).assertExists()
    }

    private fun stateIs(word: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, word)

    /** A lazy list ends the app on a key it has twice, and discovery's ids are whatever a node says. */
    @Test
    fun idsThatAreTheListsOwnKeysOrTwiceThereEndNothing() = runDesktopComposeUiTest(width = 400, height = 3000) {
        val ids = listOf("header", "notices", "failure", "empty", "twice", "twice", "", "")
        val row = MachineSamples.members.rows.first()
        val rows = ids.mapIndexed { index, id -> row.copy(member = row.member.copy(id = id, hostname = "cp-$index")) }
        val state = MachineSamples.membersNotices.copy(rows = rows, failure = TalosFailure.Timeout)
        setContent { PoctosTheme { MembersScreen(state, {}) } }
        ids.indices.forEach { onNodeWithTag(MembersTags.member("cp-$it")).performScrollTo() }
    }

    /** Also where nothing else stands above the machines, and where the list failed: the entry may be why. */
    @Test
    fun anEntryThatCannotBeAskedIsNamedWithoutAnyOtherNotice() = runDesktopComposeUiTest(width = 400, height = 1400) {
        var failure by mutableStateOf<TalosFailure?>(null)
        setContent {
            PoctosTheme {
                MembersScreen(MembersState(loading = false, failure = failure, unusableEntries = listOf("10.0.0.2,10.0.0.3")), {})
            }
        }
        for (shown in listOf(null, TalosFailure.Timeout, TalosFailure.PermissionDenied("not authorized"))) {
            runOnIdle { failure = shown }
            waitForIdle()
            onNodeWithTag(NoticeTags.UNUSABLE_ENTRIES).assertExists("$shown")
            onNodeWithText("10.0.0.2,10.0.0.3", substring = true).assertExists()
        }
    }
}
