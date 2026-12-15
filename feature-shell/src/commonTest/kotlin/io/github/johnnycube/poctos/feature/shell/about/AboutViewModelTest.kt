package io.github.johnnycube.poctos.feature.shell.about

import androidx.lifecycle.SavedStateHandle
import io.github.johnnycube.poctos.domain.model.WebLink
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeWebBrowser
import io.github.johnnycube.poctos.domain.testing.TestTime
import io.github.johnnycube.poctos.domain.usecase.about.OpenWebLink
import io.github.johnnycube.poctos.feature.shell.ShellNavigator
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class AboutViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val navigator = ShellNavigator(SavedStateHandle()).apply { drill(Route.About) }
    private val browser = FakeWebBrowser()
    private val sessions = FakeClusterSessions()
    private val time = TestTime()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.about() = AboutUseCases("1.2.3", OpenWebLink(browser, sessions), time).viewModel(navigator, backgroundScope)

    @Test
    fun theVersionIsTheBuildsAndALinkGoesToTheBrowser() = runTest(dispatcher) {
        val about = about()
        assertEquals(AboutState("1.2.3"), about.state.value)
        WebLink.entries.forEach {
            about.onIntent(AboutIntent.OpenLink(it))
            time.advanceBy(2.seconds)
        }
        assertEquals(WebLink.entries.toList(), browser.opened.toList())
        assertEquals(AboutState("1.2.3"), about.state.value)
        assertEquals(Route.About, navigator.stack.value.top, "Back in the browser returns to About")
    }

    @Test
    fun aLinkThatDidNotOpenSaysSoUntilOneOpensOrTheScreenIsLeft() = runTest(dispatcher) {
        browser.installed = false
        val about = about()
        about.onIntent(AboutIntent.OpenLink(WebLink.SOURCE))
        assertEquals(WebLink.SOURCE, about.state.value.notOpened)
        about.onIntent(AboutIntent.OpenLink(WebLink.AUTHOR))
        assertEquals(WebLink.AUTHOR, about.state.value.notOpened)
        browser.installed = true
        about.onIntent(AboutIntent.OpenLink(WebLink.AUTHOR))
        assertNull(about.state.value.notOpened)

        browser.installed = false
        time.advanceBy(2.seconds)
        about.onIntent(AboutIntent.OpenLink(WebLink.SOURCE))
        assertEquals(WebLink.SOURCE, about.state.value.notOpened)
        navigator.back()
        assertNull(about.state.value.notOpened, "system Back goes past the screen")
    }

    /** Two links at once count as a double tap as well; after a second a tap is meant, the same link again too. */
    @Test
    fun aDoubleTapOpensTheAddressOnceAndALaterTapOpensItAgain() = runTest(dispatcher) {
        val about = about()
        about.onIntent(AboutIntent.OpenLink(WebLink.SOURCE))
        time.advanceBy(150.milliseconds)
        about.onIntent(AboutIntent.OpenLink(WebLink.SOURCE))
        about.onIntent(AboutIntent.OpenLink(WebLink.LIBRARY))
        assertEquals(listOf(WebLink.SOURCE), browser.opened.toList())
        time.advanceBy(1.seconds)
        about.onIntent(AboutIntent.OpenLink(WebLink.SOURCE))
        assertEquals(listOf(WebLink.SOURCE, WebLink.SOURCE), browser.opened.toList())
    }

    @Test
    fun aTapThatRacedTheLockOpensNothingAndSaysNothing() = runTest(dispatcher) {
        val about = about()
        sessions.disposeAll()
        about.onIntent(AboutIntent.OpenLink(WebLink.SOURCE))
        assertEquals(emptyList<WebLink>(), browser.opened.toList())
        assertNull(about.state.value.notOpened)
    }

    @Test
    fun theLicencesOpenOnTopAndBackReturnsToAboutThenHome() = runTest(dispatcher) {
        val about = about()
        about.onIntent(AboutIntent.OpenLicences)
        about.onIntent(AboutIntent.OpenLicences)
        assertEquals(listOf(Route.Home, Route.About, Route.Licences), navigator.stack.value.routes)
        navigator.back()
        assertEquals(Route.About, navigator.stack.value.top)
        about.onIntent(AboutIntent.Back)
        assertEquals(Route.Home, navigator.stack.value.top)
    }
}
