package io.github.johnnycube.poctos.app.platform

import android.app.Application
import android.content.ClipboardManager
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.text.Spanned
import android.text.style.ClickableSpan
import android.text.style.URLSpan
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.app.PoctosApplication
import io.github.johnnycube.poctos.app.clipboard.AndroidClipboardPort
import io.github.johnnycube.poctos.app.clipboard.SensitiveClipboard
import io.github.johnnycube.poctos.app.lock.AppLock
import io.github.johnnycube.poctos.app.lock.LockState
import io.github.johnnycube.poctos.app.lock.LockTriggers
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.WebLink
import io.github.johnnycube.poctos.domain.testing.FakeClusterRepository
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeCredentialVault
import io.github.johnnycube.poctos.domain.testing.FakeReauth
import io.github.johnnycube.poctos.domain.testing.Fixtures
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import io.github.johnnycube.poctos.domain.usecase.about.OpenWebLink
import io.github.johnnycube.poctos.domain.usecase.lock.LockApp
import io.github.johnnycube.poctos.domain.usecase.lock.UnlockApp
import io.github.johnnycube.poctos.domain.write.ReauthPurpose
import io.github.johnnycube.poctos.feature.shell.ShellNavigator
import io.github.johnnycube.poctos.feature.shell.about.AboutRoute
import io.github.johnnycube.poctos.feature.shell.about.AboutTags
import io.github.johnnycube.poctos.feature.shell.about.AboutUseCases
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * The app's one way to the web, the About screen's links: what leaves the app, and what the app does meanwhile. On API
 * 30, like the other activity tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.R])
@OptIn(ExperimentalCoroutinesApi::class)
class AndroidWebBrowserTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val browser = AndroidWebBrowser(application)

    private fun sent(): Intent? = shadowOf(application).nextStartedActivity

    @Test
    fun `the intent carries the fixed address and nothing else`() {
        WebLink.entries.forEach { link ->
            assertTrue(browser.open(link))
            val intent = assertNotNull(sent())
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals(link.url, intent.dataString)
            assertEquals(setOf(Intent.CATEGORY_BROWSABLE), intent.categories)
            assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags)
            assertNull(intent.extras, "no referrer, no headers, nothing about a cluster")
            assertNull(intent.clipData)
            assertNull(intent.type)
            assertNull(intent.`package`)
            assertNull(intent.component)
            assertNull(intent.selector)
            assertNull(sent(), "one intent")
        }
    }

    @Test
    fun `a device without a browser is an answer and no crash`() {
        shadowOf(application).checkActivities(true)
        assertFalse(browser.open(WebLink.WEBSITE))
        assertNull(sent())
    }

    @Test
    fun `a refused start is an answer and no crash`() {
        val refusing = object : ContextWrapper(application) {
            override fun startActivity(intent: Intent) = throw SecurityException("Permission Denial: starting Intent")
        }
        assertFalse(AndroidWebBrowser(refusing).open(WebLink.WEBSITE))
    }

    @Test
    fun `the version on the screen is the build's`() {
        val build = File("build.gradle.kts").readText()
        val version = assertNotNull(Regex("""versionName = "([^"]+)"""").find(build)).groupValues[1]
        assertEquals(version, (application as PoctosApplication).graph.aboutUseCases.version)
    }

    private fun about(): ShellNavigator {
        val navigator = ShellNavigator(SavedStateHandle()).apply { drill(Route.About) }
        val viewModel = AboutUseCases("1.0.0", OpenWebLink(browser, FakeClusterSessions())).viewModel(navigator)
        compose.setContent { PoctosTheme { AboutRoute(viewModel) } }
        return navigator
    }

    @Test
    fun `a tap on a link of the screen reaches the browser`() {
        about()
        compose.onNodeWithTag(AboutTags.link(WebLink.LIBRARY)).performScrollTo().performFirstLinkClick()
        compose.waitForIdle()
        assertEquals(WebLink.LIBRARY.url, assertNotNull(sent()).dataString)
    }

    /**
     * What TalkBack reads: the text of the row with a clickable span over the address, which it calls a link. No URL span,
     * which would open the address past [AndroidWebBrowser].
     */
    @Test
    fun `a screen reader is handed a link over the address`() {
        about()
        val node = compose.onNodeWithTag(AboutTags.link(WebLink.SOURCE)).performScrollTo().fetchSemanticsNode()
        val view = compose.activity.window.decorView.composeView()
        val text = assertIs<Spanned>(assertNotNull(view.accessibilityNodeProvider.createAccessibilityNodeInfo(node.id)).text)
        assertEquals(node.config[SemanticsProperties.Text].single().text, text.toString())
        val link = text.getSpans(0, text.length, ClickableSpan::class.java).single()
        assertFalse(link is URLSpan)
        assertEquals(WebLink.SOURCE.address, text.substring(text.getSpanStart(link), text.getSpanEnd(link)))
    }

    private fun View.composeView(): View = assertNotNull(findComposeView(), "the view with Compose's accessibility tree")

    private fun View.findComposeView(): View? = when {
        accessibilityNodeProvider != null -> this
        this is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findComposeView() }
        else -> null
    }

    private class Owner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this)
    }

    /**
     * A link leaves the app like any switch to another app: nothing waits for the browser, so the stop that follows closes
     * the write window at once, a minute away locks, and a copied value keeps its clear.
     */
    @Test
    fun `the write window, the lock and a copy behave as when any other app comes in front`() = runTest {
        val time = TestTime()
        val sessions = FakeClusterSessions()
        val vault = FakeCredentialVault(unlocked = false)
        val reauth = FakeReauth()
        val cluster = ClusterId("basement")
        val clusters = FakeClusterRepository(listOf(Fixtures.cluster(id = cluster.value)))
        val authority = TestWriteAuthority(time, verifier = reauth, clusters = clusters)
        val clipboard = SensitiveClipboard(AndroidClipboardPort(application), backgroundScope, time)
        val lock = AppLock(
            unlockApp = UnlockApp(vault, sessions),
            lockApp = LockApp(sessions, vault, authority.window),
            vaultState = vault.state,
            timeSource = time,
            scope = backgroundScope,
            writeWindow = authority.window,
            onLock = clipboard::onLock,
        )
        val owner = Owner()
        LockTriggers(application, lock).register(owner)
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        lock.unlock()
        runCurrent()
        val proof = (reauth.authenticate(ReauthPurpose.OpenWriteWindow(cluster)) as Outcome.Success).value
        authority.openWriteWindow(cluster, proof)
        assertEquals(setOf(cluster), authority.window.windows.value.keys)
        clipboard.copy("FAKE-test-value", sensitive = true)

        assertEquals(true, OpenWebLink(browser, sessions)(WebLink.WEBSITE))
        assertEquals(LockState.Unlocked, lock.state.value)
        assertTrue(clipboard.sensitiveCopyHeld.value, "the copy keeps its clear")

        owner.lifecycle.currentState = Lifecycle.State.CREATED
        assertEquals(emptySet(), authority.window.windows.value.keys, "closed as the browser came in front")
        assertEquals(LockState.Unlocked, lock.state.value)
        time.advanceBy(60.seconds)
        advanceTimeBy(61.seconds)
        runCurrent()
        assertEquals(LockState.Locked(), lock.state.value, "a minute away locks")
        assertNull(OpenWebLink(browser, sessions)(WebLink.WEBSITE), "nothing opens while locked")
        assertFalse(application.getSystemService(ClipboardManager::class.java).hasPrimaryClip(), "and the copy is gone")
    }
}
