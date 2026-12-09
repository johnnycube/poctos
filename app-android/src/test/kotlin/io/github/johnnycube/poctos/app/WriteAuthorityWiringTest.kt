package io.github.johnnycube.poctos.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.zacsweers.metro.createGraphFactory
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The app has one write authority, and the real graph wires it so (review of 9 December 2026): one window, which reads
 * clusters from the graph's own repository, and whose tickets are the only ones the gateway's writes send. A second
 * window or a send use case on another repository would then get nothing past the gateway or the window.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class WriteAuthorityWiringTest {
    private val graph = createGraphFactory<AppGraph.Factory>().create(ApplicationProvider.getApplicationContext<Application>())

    @Test
    fun theGraphHasOneWindowOnItsOwnRepositoryAndTheGatewayClaimsWithIt() {
        val window = graph.writeWindow
        assertSame(window, graph.writeWindow)
        assertTrue("the window reads the graph's repository", window.readsClustersFrom(graph.clusterRepository))
        assertTrue("the gateway's writes claim tickets with the graph's window", graph.talosSessionFactory.claimsTicketsWith(window))
    }
}
