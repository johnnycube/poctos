package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import io.github.johnnycube.poctos.domain.model.Mount
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.navigation.MachineArea
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.testing.assertWhole
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The areas of a machine, as a user and a screen reader meet them. */
@OptIn(ExperimentalTestApi::class)
class AreasUiTest {
    private val compact = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)

    @Test
    fun eachAreaRowOpensItsArea() = runDesktopComposeUiTest(width = 400, height = 1600) {
        val intents = mutableListOf<MachineIntent>()
        setContent { PoctosTheme { MachineScreen(MachineSamples.troubledWorker, { intents += it }) } }
        MachineArea.entries.forEach { onNodeWithTag(MachineTags.area(it)).performScrollTo().performClick() }
        assertEquals<List<MachineIntent>>(MachineArea.entries.map { MachineIntent.OpenArea(it) }, intents)
    }

    @Test
    fun theOpenAreaSaysSoAndIsNoToggle() = runDesktopComposeUiTest(width = 400, height = 1600) {
        setContent { PoctosTheme { MachineScreen(MachineSamples.troubledWorkerNetworkOpen, {}) } }
        onNodeWithTag(MachineTags.area(MachineArea.NETWORK)).performScrollTo()
            .assert(hasStateDescription("Open")).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
    }

    /** A link's state is said in words, never by colour alone. */
    @Test
    fun aLinkThatIsDownSaysSo() {
        ScreenshotMatrix.render(compact, height = 1400, content = { AreaScreen(MachineSamples.network, {}) }) {
            val inEth1 = hasAnyAncestor(hasTestTag(AreaTags.link("eth1")))
            onNode(inEth1 and hasText("Down") and hasStateDescription("Warning")).assertExists()
        }
    }

    @Test
    fun onAnExpandedWindowTheAddressesStandBesideTheLinks() {
        val expanded = ScreenshotVariant(ScreenshotSize.EXPANDED, ScreenshotTheme.DARK)
        ScreenshotMatrix.render(expanded, content = { AreaScreen(MachineSamples.network, {}) }) {
            val links = onNodeWithTag(AreaTags.LINKS).getUnclippedBoundsInRoot()
            val addresses = onNodeWithTag(AreaTags.ADDRESSES).getUnclippedBoundsInRoot()
            assertTrue(addresses.left >= links.right, "the addresses beside the links")
        }
    }

    @Test
    fun onAPhoneTheAddressesFollowTheLinks() {
        ScreenshotMatrix.render(compact, height = 2000, content = { AreaScreen(MachineSamples.network, {}) }) {
            val links = onNodeWithTag(AreaTags.LINKS).getUnclippedBoundsInRoot()
            val addresses = onNodeWithTag(AreaTags.ADDRESSES).getUnclippedBoundsInRoot()
            assertTrue(addresses.top >= links.bottom, "the addresses below the links")
        }
    }

    @Test
    fun atTwiceTheFontSizeEveryNameIsWhole() {
        val disks = MachineSamples.disks
        ScreenshotMatrix.render(compact, height = 1400, width = 320, fontScale = 2f, content = { AreaScreen(disks, {}) }) {
            assertWhole("/dev/nvme0n1", "/dev/sda")
        }
        ScreenshotMatrix.render(compact, height = 2600, width = 320, fontScale = 2f, content = { AreaScreen(MachineSamples.mounts, {}) }) {
            assertWhole("/var", "/system/state", "/var/lib/kubelet")
        }
    }

    @Test
    fun aRefusedPartSaysSoInItsPlaceAndTheRestShows() = runDesktopComposeUiTest(width = 400, height = 1400) {
        setContent { PoctosTheme { AreaScreen(MachineSamples.networkAddressesRefused, {}) } }
        onNodeWithTag(AreaTags.link("eth0")).assertExists()
        onNodeWithText("roles do not allow", substring = true).performScrollTo().assertExists()
    }

    /** Units and separators are said in words, and a part that is drawn cut is said whole. */
    @Test
    fun aDetailLineIsSaidInWordsAndWhole() = runDesktopComposeUiTest(width = 400, height = 1400) {
        val source = "/dev/disk/by-id/" + "x".repeat(DETAIL_PART_CHARS)
        val mount = Mount("data", source, "/var/mnt/data", "ext4", "u-data", readOnly = false, encrypted = false)
        var state by mutableStateOf(
            MachineSamples.mounts.copy(content = AreaContent.Mounts(Outcome.Success(Shown.of(listOf(mount), Mount::id)))),
        )
        setContent { PoctosTheme { AreaScreen(state, {}) } }
        onNodeWithText("${capped(source)} · ext4 · volume u-data", useUnmergedTree = true).assertExists()
        onNodeWithContentDescription("$source, ext4, volume u-data", useUnmergedTree = true).assertExists()
        state = MachineSamples.network
        waitForIdle()
        onAllNodesWithContentDescription(" megabits per second", substring = true, useUnmergedTree = true).onFirst().assertExists()
        state = MachineSamples.disks
        waitForIdle()
        onAllNodesWithContentDescription(" gigabytes, ", substring = true, useUnmergedTree = true).onFirst().assertExists()
        onAllNodesWithText(" GB · ", substring = true, useUnmergedTree = true).onFirst().assertExists()
    }

    /** The filesystem stands in the mount's line as the gateway names it, the two new in Talos 1.15 included. */
    @Test
    fun aMountSaysItsFilesystemByName() = runDesktopComposeUiTest(width = 400, height = 900) {
        val mounts = listOf(
            Mount("share", "nas.home:/share", "/var/mnt/share", "nfs", "u-share", readOnly = false, encrypted = false),
            Mount("cache", "tmpfs", "/var/mnt/cache", "tmpfs", "u-cache", readOnly = false, encrypted = false),
        )
        val state = MachineSamples.mounts.copy(content = AreaContent.Mounts(Outcome.Success(Shown.of(mounts, Mount::id))))
        setContent { PoctosTheme { AreaScreen(state, {}) } }
        onNodeWithText("nas.home:/share · nfs · ", substring = true).assertExists()
        onNodeWithText("tmpfs · tmpfs · ", substring = true).assertExists()
    }

    @Test
    fun anOlderTalosSaysWhatItLacks() = runDesktopComposeUiTest(width = 400, height = 900) {
        setContent { PoctosTheme { AreaScreen(MachineSamples.mountsUnknownType, {}) } }
        onNodeWithText("does not have MountStatuses.block.talos.dev", substring = true).assertExists()
    }
}
