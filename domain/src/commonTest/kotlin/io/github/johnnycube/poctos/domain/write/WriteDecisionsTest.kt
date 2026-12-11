package io.github.johnnycube.poctos.domain.write

import io.github.johnnycube.poctos.domain.model.CaFingerprint
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.model.WriteTarget
import io.github.johnnycube.poctos.domain.testing.Fixtures
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The friction of a write is the strictest of every registration of the same server (Q96, backlog P9-6): which
 * registrations count ([ConfirmedServer.sameServer]), and that the strictest of their frictions wins. Every cluster asks
 * the same today, so the registrations' frictions differ here only through [WriteDecisions.ofServer], the rule's seam.
 */
class WriteDecisionsTest {
    private val target = WriteTarget("10.0.0.21", "talos-worker-1.lab", controlPlane = false)
    private val lab = Fixtures.cluster(id = "lab", endpoints = listOf("cp-1.lab")).copy(caFingerprint = CaFingerprint("ab".repeat(32)))
    private val labAgain = Fixtures.cluster(id = "lab-2", endpoints = listOf("https://cp-1.lab:50000/")).copy(caFingerprint = CaFingerprint("cd".repeat(32)))
    private val edge = Fixtures.cluster(id = "edge", endpoints = listOf("cp-1.edge")).copy(caFingerprint = CaFingerprint("ef".repeat(32)))

    @Test
    fun theStrictestFrictionWins() {
        val typed = WriteFriction.TypedHostname(target.hostname)
        assertEquals(typed, WriteDecisions.strictest(listOf(WriteFriction.Hold, typed)))
        assertEquals(typed, WriteDecisions.strictest(listOf(typed, WriteFriction.Hold)))
        assertEquals(typed, WriteDecisions.strictest(listOf(WriteFriction.Hold, typed, WriteFriction.Hold)))
        assertEquals(WriteFriction.Hold, WriteDecisions.strictest(listOf(WriteFriction.Hold, WriteFriction.Hold)))
    }

    /** A read-only registration next to an admin one of the same server: a write through either asks the stricter. */
    @Test
    fun aWriteThroughOneRegistrationAsksTheStrictestOfTheServer() {
        val typed = WriteFriction.TypedHostname(target.hostname)
        val asks = mapOf(lab.id to WriteFriction.Hold, labAgain.id to typed, edge.id to typed)
        val all = listOf(lab, labAgain, edge)
        assertEquals(typed, WriteDecisions.ofServer(lab, all) { asks.getValue(it.id) }, "through the laxer registration")
        assertEquals(typed, WriteDecisions.ofServer(labAgain, all) { asks.getValue(it.id) }, "through the stricter")
        val laxEdge = mapOf(lab.id to WriteFriction.Hold, labAgain.id to WriteFriction.Hold, edge.id to typed)
        assertEquals(WriteFriction.Hold, WriteDecisions.ofServer(lab, all) { laxEdge.getValue(it.id) }, "another server does not count")
        assertEquals(WriteFriction.Hold, WriteDecisions.ofServer(lab, emptyList()) { laxEdge.getValue(it.id) }, "the cluster alone")
    }

    @Test
    fun everyRegistrationOfTheServerAsksAtLeastTheActionsFriction() {
        MachineActionKind.entries.forEach { kind ->
            val own = WriteDecisions.friction(kind, target)
            assertEquals(own, WriteDecisions.friction(kind, target, lab, emptyList()), "$kind, the cluster alone")
            assertEquals(own, WriteDecisions.friction(kind, target, lab, listOf(lab, labAgain, edge)), "$kind, with a second registration")
            assertEquals(own, WriteDecisions.friction(kind, target, labAgain, listOf(lab, labAgain, edge)), "$kind, through the second one")
        }
    }
}
