package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import io.github.johnnycube.poctos.domain.model.KubernetesApi
import io.github.johnnycube.poctos.domain.model.KubernetesServer
import io.github.johnnycube.poctos.domain.model.LogSource
import io.github.johnnycube.poctos.domain.model.Pock8sState
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

class MachinesScreenshotTest {
    @Test
    fun members() = ScreenshotMatrix.capture("members") { MembersScreen(MachineSamples.members, {}) }

    @Test
    fun membersSelected() = ScreenshotMatrix.capture("members-selected") { MembersScreen(MachineSamples.membersSelected, {}) }

    /** Sorted by status, worst first: the header's chevron on a table, the title's control on a phone. */
    @Test
    fun membersSorted() = ScreenshotMatrix.capture("members-sorted") { MembersScreen(MachineSamples.membersByStatus, {}) }

    /**
     * A phone held sideways at twice the font size: the header scrolls away with the list, the machine and the sort sheet
     * keep the height there is.
     */
    @Test
    fun sideways() {
        ScreenshotMatrix.captureSideways("members") { MembersScreen(MachineSamples.members, {}) }
        ScreenshotMatrix.captureSideways(
            "members-scrolled",
            interact = { onRoot().performTouchInput { swipeUp(startY = bottom - 10, endY = top + 10) } },
        ) { MembersScreen(MachineSamples.members, {}) }
        ScreenshotMatrix.captureSideways("machine-worker-trouble") { MachineScreen(MachineSamples.troubledWorker, {}) }
        ScreenshotMatrix.captureSideways(
            "members-sort-choice",
            interact = { onNodeWithTag(MembersTags.SORT).performClick() },
        ) { MembersScreen(MachineSamples.members, {}) }
    }

    /** The sort choice on a phone, a sheet over the list. */
    @Test
    fun membersSortChoice() = ScreenshotMatrix.capture(
        "members-sort-choice",
        sizes = listOf(ScreenshotSize.COMPACT),
        interact = { onNodeWithTag(MembersTags.SORT).performClick() },
    ) { MembersScreen(MachineSamples.members, {}) }

    /**
     * The member list with the machine beside it, split as the shell splits a medium and an expanded window (the shell
     * cannot show feature screens in its own tests): rows beside the machine on medium, a narrower table on expanded,
     * and the machine in two columns where it has the room.
     */
    @Test
    fun listAndMachine() = ScreenshotMatrix.capture(
        "members-and-machine",
        sizes = listOf(ScreenshotSize.MEDIUM, ScreenshotSize.EXPANDED),
    ) { variant ->
        val listShare = if (variant.layoutClass == LayoutClass.MEDIUM) 0.45f else 0.38f
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(listShare).fillMaxHeight()) { MembersScreen(MachineSamples.membersSelected, {}) }
            VerticalDivider(color = PoctosTheme.colors.line)
            Box(Modifier.weight(1f - listShare).fillMaxHeight()) { MachineScreen(MachineSamples.troubledWorker, {}) }
        }
    }

    /**
     * The machine in the first pane with a service's log beside it, at the width the shell gives it: the row of the open
     * log is selected, as the member row of an open machine.
     */
    @Test
    fun machineWithItsLogOpen() {
        val kubelet = MachineSamples.troubledWorker.copy(openLog = LogSource.Service("kubelet"))
        ScreenshotMatrix.capture("machine-log-open", listOf(ScreenshotSize.MEDIUM), width = 324) { MachineScreen(kubelet, {}) }
        val kernel = MachineSamples.troubledWorker.copy(openLog = LogSource.Kernel)
        ScreenshotMatrix.capture("machine-kernel-log-open", listOf(ScreenshotSize.EXPANDED), width = 486) { MachineScreen(kernel, {}) }
    }

    /** Auto refresh on: the selected chip with its check. */
    @Test
    fun membersAutoRefresh() = ScreenshotMatrix.capture(
        "members-auto-refresh",
        sizes = listOf(ScreenshotSize.COMPACT),
    ) { MembersScreen(MachineSamples.members.copy(autoRefresh = true), {}) }

    /** The focus ring on the auto refresh chip, on: the accent edge of a selection and the ring outside it. */
    @Test
    fun focusAutoRefresh() = ScreenshotMatrix.capture(
        "focus-auto-refresh",
        height = 200,
        sizes = listOf(ScreenshotSize.COMPACT),
        themes = ScreenshotTheme.entries,
        interact = {
            onNodeWithContentDescription("every 30 seconds while this screen is open", substring = true)
                .performSemanticsAction(SemanticsActions.RequestFocus)
        },
    ) { MembersScreen(MachineSamples.members.copy(autoRefresh = true), {}) }

    /**
     * The way to the same cluster in pock8s, in every state: with the cluster's endpoint, with an API server in its
     * place, without an address, and with each pock8s the device can have.
     */
    @Test
    fun membersBridge() {
        val members = MachineSamples.membersBridge
        val apiServer = KubernetesApi.ApiServer(KubernetesServer.of("10.20.0.11", 6443)!!)
        mapOf(
            "members-bridge" to MachineSamples.bridge,
            "members-bridge-api-server" to MachineSamples.bridge.copy(api = apiServer),
            "members-bridge-unknown" to MachineSamples.bridge.copy(api = KubernetesApi.Unknown),
            "members-bridge-missing" to MachineSamples.bridge.copy(app = Pock8sState.NOT_INSTALLED),
            "members-bridge-foreign" to MachineSamples.bridge.copy(app = Pock8sState.FOREIGN_SIGNER),
            "members-bridge-without-entry" to MachineSamples.bridge.copy(app = Pock8sState.WITHOUT_ENTRY),
            "members-bridge-asking" to MachineSamples.bridge.copy(api = null),
        ).forEach { (name, bridge) -> ScreenshotMatrix.capture(name) { MembersScreen(members.copy(bridge = bridge), {}) } }
        val phone = listOf(ScreenshotSize.COMPACT)
        ScreenshotMatrix.capture("members-bridge-large-font", phone, height = 1100, width = 320, fontScale = 2f) {
            MembersScreen(members, {})
        }
        ScreenshotMatrix.capture("members-bridge-without-entry-large-font", phone, height = 1100, width = 320, fontScale = 2f) {
            MembersScreen(members.copy(bridge = MachineSamples.bridge.copy(app = Pock8sState.WITHOUT_ENTRY)), {})
        }
        // The longest address the contract allows, whole: nothing leaves the app that was not shown.
        val label = "a".repeat(63)
        val longest = KubernetesServer.of("$label.$label.$label.${"a".repeat(50)}", 6443)!!
        ScreenshotMatrix.capture("members-bridge-longest-address", phone) {
            MembersScreen(members.copy(bridge = MachineSamples.bridge.copy(api = KubernetesApi.ClusterEndpoint(longest))), {})
        }
    }

    @Test
    fun membersLoading() = ScreenshotMatrix.capture("members-loading") { MembersScreen(MachineSamples.membersLoading, {}) }

    @Test
    fun membersFailed() = ScreenshotMatrix.capture("members-failed") { MembersScreen(MachineSamples.membersFailed, {}) }

    /** Nobody who was asked answered: the sentence names them all, whole also at twice the font size. */
    @Test
    fun membersNoNodeAnswered() {
        ScreenshotMatrix.capture("members-no-node-answered") { MembersScreen(MachineSamples.membersNoNodeAnswered, {}) }
        val phone = listOf(ScreenshotSize.COMPACT)
        ScreenshotMatrix.capture("members-no-node-answered-large-font", phone, height = 1100, width = 320, fontScale = 2f) {
            MembersScreen(MachineSamples.membersNoNodeAnswered, {})
        }
    }

    /** A refresh that failed over a list with answers: the header and the rows say that they are old, the failure leads. */
    @Test
    fun membersRefreshFailed() {
        ScreenshotMatrix.capture("members-refresh-failed") { MembersScreen(MachineSamples.membersRefreshFailed, {}) }
        val phone = listOf(ScreenshotSize.COMPACT)
        ScreenshotMatrix.capture("members-refresh-failed-large-font", phone, height = 1500, width = 320, fontScale = 2f) {
            MembersScreen(MachineSamples.membersRefreshFailed, {})
        }
    }

    /** An endpoint that is not apid: a failed glyph, not the unknown one of a network failure, and the whole sentence. */
    @Test
    fun membersTlsVersion() {
        ScreenshotMatrix.capture("members-tls-version") { MembersScreen(MachineSamples.membersTlsVersion, {}) }
        val phone = listOf(ScreenshotSize.COMPACT)
        ScreenshotMatrix.capture("members-tls-version-large-font", phone, height = 1100, width = 320, fontScale = 2f) {
            MembersScreen(MachineSamples.membersTlsVersion, {})
        }
    }

    /** A name missing from apid's certificate, a setup to fix: failed glyph, the name, where to add it, the names it has. */
    @Test
    fun membersNameMismatch() = ScreenshotMatrix.capture("members-name-mismatch") { MembersScreen(MachineSamples.membersNameMismatch, {}) }

    @Test
    fun membersLocalNetwork() = ScreenshotMatrix.capture("members-local-network") { MembersScreen(MachineSamples.membersLocalNetwork, {}) }

    @Test
    fun membersEmpty() = ScreenshotMatrix.capture("members-empty") { MembersScreen(MachineSamples.membersEmpty, {}) }

    @Test
    fun membersDenied() = ScreenshotMatrix.capture("members-denied") { MembersScreen(MachineSamples.membersDenied, {}) }

    @Test
    fun membersDeniedWithNotices() = ScreenshotMatrix.capture("members-denied-notices", sizes = listOf(ScreenshotSize.COMPACT)) {
        MembersScreen(MachineSamples.membersDeniedWithNotices, {})
    }

    /**
     * The list with no machine open beside it, at the shares the shell gives them: the placeholder says what
     * opens there. And beside a list with no machine, it says there is none to open.
     */
    @Test
    fun listAndPlaceholder() {
        val besideTheList: @Composable (ScreenshotVariant, MembersState) -> Unit = { variant, state ->
            // The shell's shares beside the empty pane (feature-shell's PaneShares): on medium the same as beside a machine,
            // on expanded pock8s's 1.4 to 1, so a tablet shows the table.
            val listShare = if (variant.layoutClass == LayoutClass.MEDIUM) 0.45f else 1.4f / 2.4f
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(listShare).fillMaxHeight()) { MembersScreen(state, {}) }
                VerticalDivider(color = PoctosTheme.colors.line)
                Box(Modifier.weight(1f - listShare).fillMaxHeight()) { MachinePlaceholder(state) }
            }
        }
        val wide = listOf(ScreenshotSize.MEDIUM, ScreenshotSize.EXPANDED)
        ScreenshotMatrix.capture("members-and-placeholder", sizes = wide) { besideTheList(it, MachineSamples.members) }
        ScreenshotMatrix.capture("members-empty-and-placeholder", sizes = listOf(ScreenshotSize.EXPANDED)) {
            besideTheList(it, MachineSamples.membersEmpty)
        }
    }

    @Test
    fun controlPlane() = ScreenshotMatrix.capture("machine-control-plane", height = 1500) { MachineScreen(MachineSamples.controlPlane, {}) }

    /** The whole name, at every width: beside the actions where it fits, below them on a phone. */
    @Test
    fun longHostname() = ScreenshotMatrix.capture("machine-long-hostname") { MachineScreen(MachineSamples.longHostname, {}) }

    /** Where a name has nowhere to break, where the text is large, and where even ten lines are not enough. */
    @Test
    fun longHostnameOnAPhone() {
        val phone = listOf(ScreenshotSize.COMPACT)
        ScreenshotMatrix.capture("machine-unbroken-hostname", phone, height = 420) { MachineScreen(MachineSamples.unbrokenHostname, {}) }
        ScreenshotMatrix.capture("machine-long-hostname-large-font", phone, height = 560, fontScale = 2f) {
            MachineScreen(MachineSamples.longHostname, {})
        }
        ScreenshotMatrix.capture("machine-endless-hostname", phone, height = 640) { MachineScreen(MachineSamples.endlessHostname, {}) }
    }

    /**
     * Twice the font size on a 320 dp phone: every hostname, address and service name whole, wrapped where it must, the
     * machine type below a name that leaves it no room, and a screen's failure never cut.
     */
    @Test
    fun largeFontOnANarrowPhone() {
        val phone = listOf(ScreenshotSize.COMPACT)
        ScreenshotMatrix.capture("members-large-font", phone, height = 1500, width = 320, fontScale = 2f) {
            MembersScreen(MachineSamples.members, {})
        }
        ScreenshotMatrix.capture("members-failed-large-font", phone, height = 700, width = 320, fontScale = 2f) {
            MembersScreen(MachineSamples.membersLocalNetwork, {})
        }
        ScreenshotMatrix.capture("machine-large-font", phone, height = 3000, width = 320, fontScale = 2f) {
            MachineScreen(MachineSamples.controlPlane, {})
        }
    }

    /**
     * Twice the font size on wider windows: the rows on a medium one, where a table would break every name, a table on
     * an expanded one; the machine in one column on a medium window and in two on an expanded one.
     */
    @Test
    fun largeFontOnWiderWindows() {
        val wider = listOf(ScreenshotSize.MEDIUM, ScreenshotSize.EXPANDED)
        ScreenshotMatrix.capture("members-wide-large-font", wider, height = 1400, fontScale = 2f) {
            MembersScreen(MachineSamples.members, {})
        }
        ScreenshotMatrix.capture("machine-wide-large-font", wider, height = 2400, fontScale = 2f) {
            MachineScreen(MachineSamples.controlPlane, {})
        }
    }

    @Test
    fun troubledWorker() = ScreenshotMatrix.capture("machine-worker-trouble", height = 1300) {
        MachineScreen(MachineSamples.troubledWorker, {})
    }

    @Test
    fun etcdTrouble() = ScreenshotMatrix.capture("machine-etcd-trouble", height = 1500) { MachineScreen(MachineSamples.etcdTrouble, {}) }

    /**
     * A failed refresh above the last answers: leading the one column on a phone and a medium window, the first of two on
     * an expanded one; at twice the size on a 320 dp phone it fills the screen and the parts follow when scrolled.
     */
    @Test
    fun refreshFailed() {
        ScreenshotMatrix.capture("machine-refresh-failed", height = 1300) { MachineScreen(MachineSamples.refreshFailed, {}) }
        ScreenshotMatrix.capture("machine-refresh-failed-large-font", listOf(ScreenshotSize.COMPACT), width = 320, fontScale = 2f) {
            MachineScreen(MachineSamples.refreshFailed, {})
        }
    }

    @Test
    fun loading() = ScreenshotMatrix.capture("machine-loading") { MachineScreen(MachineSamples.loading, {}) }

    /** The machine behind an endpoint without TLS 1.3: each part's failure, and the line that says polling waits. */
    @Test
    fun tlsVersionPaused() {
        ScreenshotMatrix.capture("machine-tls-version-paused", height = 1500) { MachineScreen(MachineSamples.tlsVersionPaused, {}) }
        val phone = listOf(ScreenshotSize.COMPACT)
        ScreenshotMatrix.capture("machine-tls-version-paused-large-font", phone, height = 3200, width = 320, fontScale = 2f) {
            MachineScreen(MachineSamples.tlsVersionPaused, {})
        }
    }

    @Test
    fun failed() = ScreenshotMatrix.capture("machine-failed") { MachineScreen(MachineSamples.failed, {}) }

    /** A list left open: the age of its answers under the title, beside the actions or, at twice the font size, on a line of its own. */
    @Test
    fun membersOld() {
        val state = MachineSamples.membersBridge.copy(answeredAt = TimeSource.Monotonic.markNow() - 12.minutes)
        ScreenshotMatrix.capture("members-old-answers") { MembersScreen(state, {}) }
        ScreenshotMatrix.capture("members-old-answers-large-font", listOf(ScreenshotSize.COMPACT), width = 320, fontScale = 2f) {
            MembersScreen(state, {})
        }
    }

    /** A machine that is off: its failure once, with the logs and the actions below it. */
    @Test
    fun machineDown() {
        ScreenshotMatrix.capture("machine-down") { MachineScreen(MachineSamples.down, {}) }
        ScreenshotMatrix.capture("machine-down-large-font", listOf(ScreenshotSize.COMPACT), height = 1100, width = 320, fontScale = 2f) {
            MachineScreen(MachineSamples.down, {})
        }
    }

    /** Certificates, a version skew and the health above the machines; at twice the size every notice whole. */
    @Test
    fun membersNotices() {
        ScreenshotMatrix.capture("members-notices", height = 1300) { MembersScreen(MachineSamples.membersNotices, {}) }
        ScreenshotMatrix.capture("members-notices-large-font", listOf(ScreenshotSize.COMPACT), height = 2600, width = 320, fontScale = 2f) {
            MembersScreen(MachineSamples.membersNotices, {})
        }
    }

    @Test
    fun membersHealthy() = ScreenshotMatrix.capture("members-healthy", sizes = listOf(ScreenshotSize.COMPACT, ScreenshotSize.EXPANDED)) {
        MembersScreen(MachineSamples.membersHealthy, {})
    }

    @Test
    fun membersCertificateExpired() = ScreenshotMatrix.capture("members-certificate-expired", sizes = listOf(ScreenshotSize.COMPACT)) {
        MembersScreen(MachineSamples.membersCertificateExpired, {})
    }

    /** The machine in the first pane with its network beside it: the area's row is selected. */
    @Test
    fun machineWithAnAreaOpen() = ScreenshotMatrix.capture("machine-area-open", listOf(ScreenshotSize.MEDIUM), width = 324) {
        MachineScreen(MachineSamples.troubledWorkerNetworkOpen, {})
    }

    @Test
    fun areaDisks() = ScreenshotMatrix.capture("area-disks") { AreaScreen(MachineSamples.disks, {}) }

    /** Links and addresses in one column on a phone and a medium window, side by side on an expanded one. */
    @Test
    fun areaNetwork() = ScreenshotMatrix.capture("area-network", height = 1400) { AreaScreen(MachineSamples.network, {}) }

    @Test
    fun areaMounts() = ScreenshotMatrix.capture("area-mounts", height = 1100) { AreaScreen(MachineSamples.mounts, {}) }

    @Test
    fun areaFailures() {
        val phone = listOf(ScreenshotSize.COMPACT)
        ScreenshotMatrix.capture("area-network-addresses-refused", phone, height = 1400) {
            AreaScreen(MachineSamples.networkAddressesRefused, {})
        }
        ScreenshotMatrix.capture("area-mounts-unknown-type", phone) { AreaScreen(MachineSamples.mountsUnknownType, {}) }
        ScreenshotMatrix.capture("area-disks-none", phone) { AreaScreen(MachineSamples.disksNone, {}) }
        ScreenshotMatrix.capture("area-network-no-addresses") { AreaScreen(MachineSamples.networkNoAddresses, {}) }
        ScreenshotMatrix.capture("area-loading", phone) { AreaScreen(MachineSamples.areaLoading, {}) }
    }

    /** Twice the font size on a 320 dp phone and on wider windows: every name, address and flag whole. */
    @Test
    fun areasLargeFont() {
        val phone = listOf(ScreenshotSize.COMPACT)
        ScreenshotMatrix.capture("area-network-large-font", phone, height = 3600, width = 320, fontScale = 2f) {
            AreaScreen(MachineSamples.network, {})
        }
        ScreenshotMatrix.capture("area-disks-large-font", phone, height = 1400, width = 320, fontScale = 2f) {
            AreaScreen(MachineSamples.disks, {})
        }
        ScreenshotMatrix.capture("area-mounts-large-font", phone, height = 2600, width = 320, fontScale = 2f) {
            AreaScreen(MachineSamples.mounts, {})
        }
        ScreenshotMatrix.capture("area-network-wide-large-font", listOf(ScreenshotSize.EXPANDED), height = 2400, fontScale = 2f) {
            AreaScreen(MachineSamples.network, {})
        }
    }

    /** Names no call can carry: every machine is listed, each says why it is not asked, and the stored entry is named. */
    @Test
    fun membersUnaskable() = ScreenshotMatrix.capture("members-unaskable", height = 1300, sizes = listOf(ScreenshotSize.COMPACT)) {
        MembersScreen(MachineSamples.membersUnaskable, {})
    }

    @Test
    fun machineUnaskable() = ScreenshotMatrix.capture("machine-unaskable", sizes = listOf(ScreenshotSize.COMPACT)) {
        MachineScreen(MachineSamples.unaskable, {}, actions = { MachineActions(WriteSamples.unaskable, {}) })
    }
}
