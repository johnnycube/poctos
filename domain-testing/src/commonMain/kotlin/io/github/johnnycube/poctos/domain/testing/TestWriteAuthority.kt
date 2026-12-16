package io.github.johnnycube.poctos.domain.testing

import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineWrite
import io.github.johnnycube.poctos.domain.port.ActionLog
import io.github.johnnycube.poctos.domain.port.ClusterRepository
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.port.IdGenerator
import io.github.johnnycube.poctos.domain.usecase.write.SendMachineWrite
import io.github.johnnycube.poctos.domain.write.MachineHolds
import io.github.johnnycube.poctos.domain.write.OpenWriteWindow
import io.github.johnnycube.poctos.domain.write.ReauthProofVerifier
import io.github.johnnycube.poctos.domain.write.SeenLeaving
import io.github.johnnycube.poctos.domain.write.WriteDecisions
import io.github.johnnycube.poctos.domain.write.WriteTicket
import io.github.johnnycube.poctos.domain.write.WriteWindow
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.TimeSource

/**
 * Marks the test fixture that builds a write authority of its own ([TestWriteAuthority]).
 *
 * `domain-testing` is on the classpath of the debug app too (its demo clusters), so the fixture must not be callable from
 * main code. The marker is internal: no source outside this module can name it, so an `@OptIn` of it does not compile
 * there. Only the compiler flag opts in, and the root build file sets it for test compilations alone;
 * `WriteGateArchitectureTest` keeps it out of every other build file. A plain suppression of the compiler's opt-in error
 * at the call does compile, as the design measured (section 2, E1): only the domain's suppression scan
 * (`WriteGateArchitectureTest.noModuleSuppressesTheVisibilityChecks`) refuses it.
 */
@RequiresOptIn(
    level = RequiresOptIn.Level.ERROR,
    message = "Builds a second write authority. Test source sets only; main code gets the app's one authority from its graph.",
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION, AnnotationTarget.CONSTRUCTOR)
internal annotation class WriteAuthorityFixture

/**
 * A write authority of its own for a test: a [window] with its fixed [verifier] that reads clusters from [clusters], the
 * [openWriteWindow] of the window, and the send use case on the window. Main code cannot build any of them: their
 * constructors are private, and the app's graph builds its one authority. Each instance is a second authority to every
 * other one, so a ticket of one is refused by a gateway bound to another ([WriteTicket.claim]).
 *
 * The send use case takes a repository of its own, as the app's does; a test passes [clusters], or another one to show
 * that the use case's repository changes nothing about what the window allows. Its holds are its own unless a test shares
 * them between two.
 */
@WriteAuthorityFixture
class TestWriteAuthority(
    private val time: TimeSource.WithComparableMarks = TimeSource.Monotonic,
    val verifier: ReauthProofVerifier = FakeReauth(),
    val clusters: ClusterRepository = FakeClusterRepository(),
    duration: Duration = WriteDecisions.WINDOW_DURATION,
    ticketLifetime: Duration = WriteWindow.TICKET_LIFETIME,
) {
    val window: WriteWindow = WriteWindow.forTests(verifier, clusters, time, duration, ticketLifetime)
    val openWriteWindow: OpenWriteWindow = OpenWriteWindow.forTests(window)

    fun sendMachineWrite(
        clusters: ClusterRepository,
        sessions: ClusterSessions,
        log: ActionLog,
        seen: SeenLeaving,
        clock: Clock,
        ids: IdGenerator,
        holds: MachineHolds = MachineHolds(log, clock, time),
    ): SendMachineWrite = SendMachineWrite.forTests(clusters, sessions, window, log, seen, clock, ids, holds)

    /**
     * A ticket straight from [window], without a role, a confirmation or an open window: the shape of a forged ticket. A
     * gateway of this authority sends it if its window is open; a gateway of any other refuses it.
     */
    suspend fun ticket(cluster: ClusterId, write: MachineWrite): WriteTicket = window.ticketForTests(cluster, write)
}
