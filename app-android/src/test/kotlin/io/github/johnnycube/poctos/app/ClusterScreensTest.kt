package io.github.johnnycube.poctos.app

import android.Manifest
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.domain.testing.DemoTalos
import io.github.johnnycube.poctos.domain.testing.FakeMachine
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.feature.machines.MachineTags
import io.github.johnnycube.poctos.feature.machines.MachineWritesViewModel
import io.github.johnnycube.poctos.feature.machines.MembersTags
import io.github.johnnycube.poctos.feature.machines.MembersViewModel
import io.github.johnnycube.poctos.feature.machines.WriteTags
import io.github.johnnycube.poctos.feature.shell.ClusterRow
import io.github.johnnycube.poctos.feature.shell.ShellIntent
import io.github.johnnycube.poctos.feature.shell.ShellState
import io.github.johnnycube.poctos.feature.shell.ShellViewModel
import io.github.johnnycube.poctos.feature.shell.home.HomeTags
import io.github.johnnycube.poctos.feature.shell.lock.LockTags
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.write.TYPED_FIELD_TAG
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** What a removed cluster takes with it, in the app as it is wired: the ViewModels of its screens and their saved state. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA], application = DemoApplication::class, qualifiers = "w411dp-h2600dp")
class ClusterScreensTest {
    private val app = ApplicationProvider.getApplicationContext<DemoApplication>()
    private val demo = app.graph
    private val homelab = DemoTalos.homelab
    private val other = DemoTalos.clusters.first { it.id != homelab.id }

    init {
        shadowOf(app as Application).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
    }

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun settle() {
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        settle()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
    }

    private fun shown(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun unlock() {
        compose.waitForIdle()
        compose.runOnUiThread { demo.appLock.unlock() }
        settle()
    }

    private fun screens() = ViewModelProvider(compose.activity)[ClusterScreens::class.java]

    private fun members(of: ClusterId) = ViewModelProvider(screens().of(of))["members", MembersViewModel::class.java]

    private fun openAndLeave(name: String) {
        tap(HomeTags.cluster(name))
        back()
    }

    /** A write of the cluster is followed behind its closed screen, which ends with the cluster; another cluster's list stays. */
    @Test
    fun `a removed cluster takes its screens with it, also one that follows a write`() {
        unlock()
        openAndLeave(other.name)
        tap(HomeTags.cluster(homelab.name))
        tap(MembersTags.member("talos-worker-1"))
        tap(WriteTags.OPEN_WINDOW)
        tap(WriteTags.action(MachineActionKind.SHUTDOWN))
        compose.onNodeWithTag(TYPED_FIELD_TAG).performTextInput("talos-worker-1")
        settle()
        compose.onNodeWithText("Shut down talos-worker-1").performSemanticsAction(SemanticsActions.OnClick)
        settle()
        assertEquals(1, demo.homelab.writes.sent.size)
        val shell = ViewModelProvider(compose.activity)[ShellViewModel::class.java]
        val machine = shell.navigator.stack.value.top
        val follower = ViewModelProvider(screens().of(homelab.id))["writes:$machine", MachineWritesViewModel::class.java]
        val list = members(homelab.id)
        val otherList = members(other.id)
        assertTrue(follower.viewModelScope.isActive && list.viewModelScope.isActive)
        while (!shown(HomeTags.MANAGE)) back()
        assertTrue(follower.viewModelScope.isActive, "a closed screen stays, and goes on following its write")

        tap(HomeTags.MANAGE)
        tap(HomeTags.remove(homelab.name))
        compose.runOnUiThread { shell.onIntent(ShellIntent.ConfirmRemoval) }
        settle()

        assertFalse(follower.viewModelScope.isActive)
        assertFalse(list.viewModelScope.isActive)
        assertTrue(otherList.viewModelScope.isActive)
        assertSame(otherList, members(other.id))
        val left = screens().of(homelab.id).viewModelStore.keys().map { it.toString() }
        assertTrue(left.none { it == "members" || it.startsWith("machine:") || it.startsWith("writes:") }, "nothing made one anew: $left")
    }

    /** Names that talos-kmp refuses to send, from discovery: each machine keeps its row and the app goes on. */
    @Test
    fun `machines with names poctos cannot ask by are listed and open`() {
        val names = listOf("", "knöten", "a,b")
        names.forEachIndexed { index, name ->
            val member = Fixtures.member(name, "", MachineType.WORKER).copy(id = "odd-$index", addresses = emptyList())
            demo.homelab.machines[name] = FakeMachine(member)
        }
        unlock()
        tap(HomeTags.cluster(homelab.name))
        (names + "talos-cp-1").forEach { assertTrue(shown(MembersTags.member(it)), "the row of \"$it\"") }
        val said = compose.onAllNodesWithText("This machine has no name poctos can ask.", substring = true, useUnmergedTree = true)
        assertTrue(said.fetchSemanticsNodes().size >= names.size)
        names.forEach { name ->
            tap(MembersTags.member(name))
            assertTrue(shown(MachineTags.DOWN), "the machine \"$name\"")
            assertFalse(shown(WriteTags.OPEN_WINDOW), "no write to a machine that cannot be asked")
            assertTrue(compose.onAllNodesWithText("Retry").fetchSemanticsNodes().isEmpty())
            back()
        }
        tap(MembersTags.member("talos-cp-1"))
        assertFalse(shown(MachineTags.DOWN))
    }

    /** **Reset vault** removes the clusters behind the lock, where no screen is drawn: the ViewModels go all the same. */
    @Test
    fun `clusters that go behind the lock take their screens with them`() {
        unlock()
        openAndLeave(other.name)
        tap(HomeTags.cluster(homelab.name))
        val lists = listOf(members(homelab.id), members(other.id))
        compose.runOnUiThread { demo.appLock.lockNow() }
        settle()
        assertTrue(shown(LockTags.SCREEN))
        assertTrue(lists.all { it.viewModelScope.isActive }, "a lock keeps them")
        // What a deleted database is to the shell; the demo's clusters are in none.
        runBlocking { DemoTalos.clusters.forEach { demo.clusterRepository.remove(it.id) } }
        settle()
        assertTrue(lists.none { it.viewModelScope.isActive })
    }

    private class Choice(val saved: SavedStateHandle) : ViewModel()

    private fun shellWith(only: ClusterId, open: ClusterId? = null): ShellState {
        val rows = DemoTalos.clusters.filter { it.id == only }.map { cluster ->
            ClusterRow(ShellViewModel.badgeOf(cluster), cluster.endpoints, cluster.nodes, cluster.identity.notAfter, null)
        }
        val stack = DrillStack(Route.Home)
        return ShellState(ready = true, clusters = rows, stack = open?.let { stack.push(Route.Members(it)) } ?: stack)
    }

    private fun screensIn(host: ViewModelStoreOwner) =
        viewModelFactory { initializer { ClusterScreens(createSavedStateHandle(), emptyFlow()) } }
            .let { ViewModelProvider.create(host, it)[ClusterScreens::class] }

    private fun choiceIn(screens: ClusterScreens, cluster: ClusterId) =
        viewModelFactory { initializer { Choice(createSavedStateHandle()) } }
            .let { ViewModelProvider.create(screens.of(cluster), it)[Choice::class].saved }

    /** As Android keeps it while the process is gone: written into a parcel and read by another process. */
    private fun Bundle.throughAParcel(): Bundle {
        val parcel = Parcel.obtain()
        parcel.writeBundle(this)
        parcel.setDataPosition(0)
        return parcel.readBundle(javaClass.classLoader)!!.also { parcel.recycle() }
    }

    @Test
    fun `the choices of a screen outlive the process, those of a removed cluster do not`() {
        val before = ClusterOwner(null)
        val screens = screensIn(before)
        choiceIn(screens, homelab.id)["every30s"] = true
        choiceIn(screens, other.id)["every30s"] = true

        // The next process opens no screen of either, and is ended as well: what it did not read stays.
        val middle = ClusterOwner(before.save().throughAParcel())
        screensIn(middle)
        val after = screensIn(ClusterOwner(middle.save().throughAParcel()))
        assertEquals(true, choiceIn(after, homelab.id)["every30s"])

        // Removed while its screen was not opened again in this process, and while it was.
        val last = ClusterOwner(middle.save().throughAParcel())
        val removing = screensIn(last)
        removing.keepOnly(shellWith(homelab.id))
        assertNull(choiceIn(removing, other.id).get<Boolean>("every30s"))
        assertEquals(true, choiceIn(removing, homelab.id)["every30s"])
        removing.keepOnly(shellWith(other.id))
        val restored = screensIn(ClusterOwner(last.save().throughAParcel()))
        assertNull(choiceIn(restored, homelab.id).get<Boolean>("every30s"))
    }

    @Test
    fun `nothing goes before the list was read, and an import may open before the list has it`() {
        val screens = screensIn(ClusterOwner(null))
        val first = choiceIn(screens, homelab.id)
        screens.keepOnly(ShellState())
        assertSame(first, choiceIn(screens, homelab.id))
        screens.keepOnly(shellWith(other.id, open = homelab.id))
        assertSame(first, choiceIn(screens, homelab.id))
        screens.keepOnly(shellWith(other.id))
        assertNotSame(first, choiceIn(screens, homelab.id))
    }
}
