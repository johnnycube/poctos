package io.github.johnnycube.poctos.feature.machines

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import io.github.johnnycube.poctos.domain.model.CertificateKind
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.status.NoLeaderWatch
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.ui.testing.RecreationTester
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test

/** What the member list says about the cluster as a whole, as a user and a screen reader meet it. */
@OptIn(ExperimentalTestApi::class)
class ClusterNoticesUiTest {
    @Test
    fun theNoticesSayTheirDatesAndTheVersions() = runDesktopComposeUiTest(width = 400, height = 1600) {
        setContent { PoctosTheme { MembersScreen(MachineSamples.membersNotices, {}) } }
        onNodeWithTag(NoticeTags.certificate(CertificateKind.CLIENT)).assert(stateIs("Warning"))
        onNodeWithTag(NoticeTags.certificate(CertificateKind.CA)).assert(stateIs("Failed"))
        onNodeWithText("2026-12-20", substring = true).assertExists()
        onNodeWithText("CA of this cluster expired on 2026-12-01", substring = true).assertExists()
        onNodeWithText("v1.14.6 on 1, v1.14.7 on 4", substring = true).assertExists()
    }

    @Test
    fun theHealthNamesEachFindingAndCounts() = runDesktopComposeUiTest(width = 400, height = 1600) {
        setContent { PoctosTheme { MembersScreen(MachineSamples.members, {}) } }
        onNodeWithText("talos-cp-3 does not answer.", substring = true).assertExists()
        onNodeWithText("talos-worker-2: nodeReady: kubelet is not healthy", substring = true).assertExists()
        onNodeWithText("2 of 5 machines ready", substring = true).assertExists()
    }

    /** Review L2: with a control plane node out of reach, a lost quorum is what the reachable members show, said so. */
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

    @Test
    fun theCertificateNoticeStaysBelowAFailedList() = runDesktopComposeUiTest(width = 400, height = 900) {
        setContent { PoctosTheme { MembersScreen(MachineSamples.membersCertificateExpired, {}) } }
        onNodeWithTag(NoticeTags.certificate(CertificateKind.CLIENT)).performScrollTo().assert(stateIs("Failed"))
    }

    /** Three findings show; **Show all** shows the rest and stays open through a rotation. */
    @Test
    fun moreThanThreeFindingsFoldAndShowAllSurvivesARecreation() = runDesktopComposeUiTest(width = 400, height = 1600) {
        val down = TalosFailure.Unreachable("no route to host")
        val rows = MachineSamples.members.rows.mapIndexed { index, row -> if (index == 0) row else row.copy(status = NodeStatus.Failed(down)) }
        val state = MachineSamples.members.copy(rows = rows)
        val recreation = RecreationTester(this)
        recreation.setContent { PoctosTheme { MembersScreen(state, {}) } }
        onNodeWithTag(NoticeTags.finding(3)).assertDoesNotExist()
        onNodeWithTag(NoticeTags.SHOW_ALL_FINDINGS).performScrollTo().performClick()
        onNodeWithTag(NoticeTags.finding(3)).assertExists()
        recreation.recreate()
        onNodeWithTag(NoticeTags.finding(3)).assertExists()
    }

    private fun stateIs(word: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, word)
}
