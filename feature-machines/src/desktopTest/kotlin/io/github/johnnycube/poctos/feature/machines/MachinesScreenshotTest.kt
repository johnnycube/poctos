package io.github.johnnycube.poctos.feature.machines

import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import kotlin.test.Test

class MachinesScreenshotTest {
    @Test
    fun members() = ScreenshotMatrix.capture("members") { MembersScreen(MachineSamples.members, {}) }

    @Test
    fun membersSelected() = ScreenshotMatrix.capture("members-selected") { MembersScreen(MachineSamples.membersSelected, {}) }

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
