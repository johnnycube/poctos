package io.github.johnnycube.poctos.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.zacsweers.metro.createGraphFactory
import io.github.johnnycube.poctos.data.demo.DemoActionLog
import io.github.johnnycube.poctos.domain.testing.TestWriteAuthority
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The app has one write authority, and the real graph wires it so: one window, which reads
 * clusters from the graph's own repository, and whose tickets are the only ones the write channel sends. A second
 * window or a send use case on another repository would then get nothing past the gateway or the window.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class WriteAuthorityWiringTest {
    private val graph = createGraphFactory<AppGraph.Factory>().create(ApplicationProvider.getApplicationContext<Application>())

    /**
     * The write channel is a graph singleton Metro builds with the graph's window, the gateway sends through
     * it, and the send use case confirms in that same window.
     */
    @Test
    fun theGraphHasOneWindowOnItsOwnRepositoryAndTheWriteChannelSendsOnlyItsTickets() {
        val window = graph.writeWindow
        assertSame(window, graph.writeWindow)
        assertTrue("the window reads the graph's repository", window.readsClustersFrom(graph.clusterRepository))
        val channels = graph.talosWriteChannels
        assertSame(channels, graph.talosWriteChannels)
        assertTrue("the write channel sends only the graph's window's tickets", channels.sendsOnlyTicketsOf(window))
        assertFalse("and no second window's", channels.sendsOnlyTicketsOf(TestWriteAuthority().window))
        assertTrue("the gateway's sessions send through the graph's channel", graph.talosSessionFactory.sendsThrough(channels))
        assertTrue(graph.talosSessionFactory.sendsOnlyTicketsOf(window))
        // The use case the screens confirm with asks that same window, so what it confirms is what the channel
        // sends.
        assertTrue("the send use case confirms in the graph's window", graph.sendMachineWrite.confirmsWith(window))
        assertFalse(graph.sendMachineWrite.confirmsWith(TestWriteAuthority().window))
    }

    /** The demo cluster is no second authority: it takes the tickets of the same window, so it needs the same steps. */
    @Test
    fun theDemoTakesTheTicketsOfTheGraphsWindowAlone() {
        assertSame(graph.demoSessionFactory, graph.demoSessionFactory)
        assertTrue(graph.demoSessionFactory.sendsOnlyTicketsOf(graph.writeWindow))
        assertFalse(graph.demoSessionFactory.sendsOnlyTicketsOf(TestWriteAuthority().window))
    }

    /**
     * Sessions open through the demo's factory, which hands every cluster but the demo to the graph's gateway. Bound to the
     * gateway itself, the demo would be asked for a key and for an address.
     */
    @Test
    fun theDemoStandsBeforeTheGateway() {
        assertSame(graph.demoSessionFactory, graph.clusterSessionFactory)
        assertTrue(graph.demoSessionFactory.standsBefore(graph.talosSessionFactory))
    }

    /** One log for all who write or read it, and the demo's rows stop in it: the database's own would keep them. */
    @Test
    fun theDemoStandsBeforeTheActionLogOfTheDatabase() {
        val log = graph.actionLog
        assertSame(log, graph.actionLog)
        assertTrue(log is DemoActionLog)
        assertTrue(graph.sendMachineWrite.logsTo(log))
        assertTrue(graph.machineWritesUseCases.sendMachineWrite.logsTo(log))
        assertTrue(graph.machineHolds.readsFrom(log))
    }

    /** One hold for one machine in the whole app needs one holder: two would each let a write pass. */
    @Test
    fun everySendClaimsItsMachineInTheOneHolder() {
        assertSame(graph.machineHolds, graph.machineHolds)
        assertTrue(graph.sendMachineWrite.claimsIn(graph.machineHolds))
        assertTrue("another use case of the graph too", graph.machineWritesUseCases.sendMachineWrite.claimsIn(graph.machineHolds))
    }
}
