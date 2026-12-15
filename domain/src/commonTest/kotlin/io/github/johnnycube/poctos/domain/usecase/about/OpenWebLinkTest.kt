package io.github.johnnycube.poctos.domain.usecase.about

import io.github.johnnycube.poctos.domain.model.WebLink
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeWebBrowser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OpenWebLinkTest {
    private val sessions = FakeClusterSessions()
    private val browser = FakeWebBrowser()
    private val open = OpenWebLink(browser, sessions)

    /** The allow-list of the app's way to the web (owner, 15 December 2026). A new address needs a decision, not only a line. */
    @Test
    fun theAppCanOpenTheseFourAddressesAndNoOther() {
        assertEquals(
            listOf(
                "https://poctos.johanneskueber.com",
                "https://github.com/johnnycube/poctos",
                "https://github.com/johnnycube/talos-kmp",
                "https://johanneskueber.com",
            ),
            WebLink.entries.map { it.url },
        )
    }

    @Test
    fun theAddressShownIsTheOneOpenedWithoutItsScheme() {
        WebLink.entries.forEach { assertEquals(it.url, "https://" + it.address) }
    }

    @Test
    fun theBrowserGetsTheLinkAndTheAnswerSaysWhetherThereIsOne() = runTest {
        assertEquals(true, open(WebLink.SOURCE))
        assertEquals(listOf(WebLink.SOURCE), browser.opened)
        browser.installed = false
        assertEquals(false, open(WebLink.AUTHOR))
        assertEquals(listOf(WebLink.SOURCE), browser.opened)
    }

    @Test
    fun nothingIsOpenedWhileLocked() = runTest {
        sessions.disposeAll()
        assertNull(open(WebLink.WEBSITE))
        assertEquals(emptyList(), browser.opened)
    }
}
