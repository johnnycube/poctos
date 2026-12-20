package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.TalosCluster
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The friction of a write is the strictest of every registration of the same server: which
 * registrations count ([ConfirmedServer.sameServer]). There is one friction today, so that the strictest wins cannot be
 * seen here; [WriteDecisions.ofServer] is the rule's seam.
 */
class WriteDecisionsTest {
    private val target = WriteTarget("10.0.0.21", "talos-worker-1.lab", controlPlane = false)
    private val lab = Fixtures.cluster(id = "lab", endpoints = listOf("cp-1.lab")).copy(caFingerprint = CaFingerprint("ab".repeat(32)))
    private val labAgain = Fixtures.cluster(
        id = "lab-2",
        endpoints = listOf("https://cp-1.lab:50000/"),
    ).copy(caFingerprint = CaFingerprint("cd".repeat(32)))
    private val garage = Fixtures.cluster(
        id = "garage",
        endpoints = listOf("cp-1.garage"),
    ).copy(caFingerprint = CaFingerprint("ef".repeat(32)))

    /** A read-only registration next to an admin one of the same server: a write through either asks what both ask. */
    @Test
    fun aWriteThroughOneRegistrationAsksEveryRegistrationOfTheServer() {
        val typed = WriteFriction.TypedHostname(target.hostname)
        fun asked(through: TalosCluster, all: List<TalosCluster>): Set<TalosCluster> = buildSet {
            assertEquals(
                typed,
                WriteDecisions.ofServer(through, all) {
                    add(it)
                    typed
                },
            )
        }
        val all = listOf(lab, labAgain, garage)
        assertEquals(setOf(lab, labAgain), asked(lab, all), "another server does not count")
        assertEquals(setOf(lab, labAgain), asked(labAgain, all))
        assertEquals(setOf(lab), asked(lab, emptyList()), "the cluster alone")
    }

    @Test
    fun everyRegistrationOfTheServerAsksAtLeastTheActionsFriction() {
        MachineActionKind.entries.forEach { kind ->
            val own = WriteDecisions.friction(kind, target)
            assertEquals(own, WriteDecisions.friction(kind, target, lab, emptyList()), "$kind, the cluster alone")
            assertEquals(
                own,
                WriteDecisions.friction(kind, target, lab, listOf(lab, labAgain, garage)),
                "$kind, with a second registration",
            )
            assertEquals(
                own,
                WriteDecisions.friction(kind, target, labAgain, listOf(lab, labAgain, garage)),
                "$kind, through the second one",
            )
        }
    }

    /** The typed text is one sheet's: a screen that kept it for the next sheet, of the same write too, has nothing typed. */
    @Test
    fun whatWasTypedInOneSheetIsInNoOther() {
        val typed = TypedText()
        val sheet = ShownWrite(lab.id, target, MachineActionKind.REBOOT)
        assertEquals("", typed.of(sheet))
        typed.type(sheet, target.hostname)
        assertEquals(target.hostname, typed.of(sheet))
        assertEquals("", typed.of(sheet.copy()), "the next sheet, for the same write")
        assertEquals("", typed.of(sheet.copy(action = MachineActionKind.SHUTDOWN)))
        assertEquals("TypedText", "$typed", "no name in a log")
    }
}
