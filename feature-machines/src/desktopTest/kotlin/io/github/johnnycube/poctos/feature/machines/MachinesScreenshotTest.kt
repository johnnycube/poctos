package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import kotlin.test.Test

class MachinesScreenshotTest {
    @Test
    fun members() = ScreenshotMatrix.capture("members") { MembersScreen(MachineSamples.members, {}) }

    @Test
    fun membersSelected() = ScreenshotMatrix.capture("members-selected") { MembersScreen(MachineSamples.membersSelected, {}) }

    /** Auto refresh on: the selected chip with its check. */
    @Test
    fun membersAutoRefresh() = ScreenshotMatrix.capture(
        "members-auto-refresh",
        sizes = listOf(ScreenshotSize.COMPACT),
        interact = {
            onNodeWithContentDescription("Refresh every 30 seconds while this screen is open").performSemanticsAction(SemanticsActions.OnClick)
        },
    ) { MembersScreen(MachineSamples.members, {}) }

    @Test
    fun membersLoading() = ScreenshotMatrix.capture("members-loading") { MembersScreen(MachineSamples.membersLoading, {}) }

    @Test
    fun membersFailed() = ScreenshotMatrix.capture("members-failed") { MembersScreen(MachineSamples.membersFailed, {}) }

    @Test
    fun membersLocalNetwork() = ScreenshotMatrix.capture("members-local-network") { MembersScreen(MachineSamples.membersLocalNetwork, {}) }

    @Test
    fun membersEmpty() = ScreenshotMatrix.capture("members-empty") { MembersScreen(MachineSamples.membersEmpty, {}) }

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
        ScreenshotMatrix.capture("machine-long-hostname-large-font", phone, height = 560) {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                MachineScreen(MachineSamples.longHostname, {})
            }
        }
        ScreenshotMatrix.capture("members-large-font", phone, height = 1100, width = 320) {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                MembersScreen(MachineSamples.membersFailed, {})
            }
        }
        ScreenshotMatrix.capture("machine-endless-hostname", phone, height = 640) { MachineScreen(MachineSamples.endlessHostname, {}) }
    }

    @Test
    fun troubledWorker() = ScreenshotMatrix.capture("machine-worker-trouble", height = 1300) {
        MachineScreen(MachineSamples.troubledWorker, {})
    }

    @Test
    fun etcdTrouble() = ScreenshotMatrix.capture("machine-etcd-trouble", height = 1500) { MachineScreen(MachineSamples.etcdTrouble, {}) }

    @Test
    fun loading() = ScreenshotMatrix.capture("machine-loading") { MachineScreen(MachineSamples.loading, {}) }

    @Test
    fun failed() = ScreenshotMatrix.capture("machine-failed") { MachineScreen(MachineSamples.failed, {}) }
}
