package io.github.johnnycube.poctos.feature.machines

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.testing.RecreationTester
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MachinesUiTest {
    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)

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
            onNodeWithText("The node cannot be reached", substring = true).assertExists()
            onNodeWithText("Asking").assertExists()
            onNodeWithText("nodeReady", substring = true).assertExists()
        }
    }

    @Test
    fun theOpenMachineIsMarkedSelected() {
        ScreenshotMatrix.render(compact, content = { MembersScreen(MachineSamples.membersSelected, {}) }) {
            onNodeWithTag(MembersTags.member("talos-worker-2")).performScrollTo().assertIsSelected()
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

    /** The auto refresh choice is the screen's own saveable state: it survives recreation, and RecreationTester checks it fits a Bundle. */
    @Test
    fun autoRefreshSurvivesRecreation() = runDesktopComposeUiTest(width = 400, height = 860) {
        val recreation = RecreationTester(this)
        recreation.setContent { PoctosTheme { MembersScreen(MachineSamples.members, {}) } }
        onNodeWithContentDescription("Refresh every 30 seconds while this screen is open").performClick()
        recreation.recreate()
        onNodeWithContentDescription("Refresh every 30 seconds while this screen is open").assertIsSelected()
    }
}
