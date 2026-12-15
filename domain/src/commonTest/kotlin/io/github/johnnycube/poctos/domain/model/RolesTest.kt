package io.github.johnnycube.poctos.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals

class RolesTest {
    @Test
    fun onlyReaderIsTheRecommendedReadOnlyIdentity() {
        assertEquals(RoleAdvice.READ_ONLY, TalosRoles.fromOrganizations(listOf("os:reader")).advice)
    }

    @Test
    fun theStrongestRoleDecidesTheAdvice() {
        assertEquals(RoleAdvice.ADMIN, TalosRoles.fromOrganizations(listOf("os:reader", "os:admin")).advice)
        assertEquals(RoleAdvice.ADMIN, TalosRoles.fromOrganizations(listOf("os:impersonator")).advice)
        assertEquals(RoleAdvice.MORE_THAN_READ, TalosRoles.fromOrganizations(listOf("os:operator")).advice)
        assertEquals(RoleAdvice.MORE_THAN_READ, TalosRoles.fromOrganizations(listOf("os:etcd:backup", "os:reader")).advice)
    }

    private fun advice(vararg organizations: String) = TalosRoles.fromOrganizations(organizations.toList()).advice

    /** The roles of Talos 1.13 and 1.15 that may change something: never "read only", with `os:reader` or without it. */
    @Test
    fun aWriterOfMetaOrOfAContentLibraryIsMoreThanRead() {
        for (writer in listOf("os:meta:writer", "os:content-library:writer")) {
            assertEquals(RoleAdvice.MORE_THAN_READ, advice("os:reader", writer), writer)
            assertEquals(RoleAdvice.MORE_THAN_READ, advice(writer), writer)
            assertEquals(RoleAdvice.ADMIN, advice(writer, "os:admin"), writer)
        }
    }

    /** What these two may do, `os:reader` may too; alone they may not make the calls poctos makes. */
    @Test
    fun aRoleForOneReadingCallAddsNothingAndIsNotEnough() {
        for (small in listOf("os:image:verifier", "os:content-library:reader")) {
            assertEquals(RoleAdvice.READ_ONLY, advice("os:reader", small), small)
            assertEquals(RoleAdvice.NO_ROLE, advice(small), small)
        }
    }

    /** A role of a newer Talos, or one written differently: Talos compares the text as it is. */
    @Test
    fun aRolePoctosDoesNotKnowIsNeverReadOnly() {
        for (unknown in listOf("os:future:writer", "os:Admin", "OS:admin", "custom", "system:masters")) {
            assertEquals(RoleAdvice.UNKNOWN_ROLE, advice("os:reader", unknown), unknown)
        }
        assertEquals(RoleAdvice.UNKNOWN_ROLE, advice("os:future:writer"))
        assertEquals(RoleAdvice.UNKNOWN_ROLE, advice("os:image:verifier", "os:future:writer"))
        assertEquals(RoleAdvice.MORE_THAN_READ, advice("os:operator", "os:future:writer"))
        assertEquals(RoleAdvice.ADMIN, advice("os:admin", "os:future:writer"))
    }

    /** Every known role needs a decision here: a new one that lands in "read only" by default fails. */
    @Test
    fun onlyTheRolesWithNoWriteMayStandBesideReaderAsReadOnly() {
        val readOnly = TalosRole.entries.filter { TalosRoles(setOf(TalosRole.READER, it)).advice == RoleAdvice.READ_ONLY }
        assertEquals(listOf(TalosRole.READER, TalosRole.IMAGE_VERIFIER, TalosRole.CONTENT_LIBRARY_READER), readOnly)
    }

    /** The advice is words; what a write is checked against stays the two roles Talos asks for, however many there are. */
    @Test
    fun onlyOperatorAndAdminMayRebootOrShutDown() {
        for (kind in MachineActionKind.entries) {
            assertEquals(listOf(TalosRole.OPERATOR, TalosRole.ADMIN), TalosRole.entries.filter { TalosRoles(setOf(it)).allows(kind) })
            assertEquals(false, TalosRoles.fromOrganizations(listOf("os:reader", "os:Operator", "os:future:admin")).allows(kind))
        }
    }

    /**
     * P2-32: Talos trims each organization with Go's `strings.TrimSpace` and gives the role, so the advice names it.
     * poctos's write check stays at the exact name, and so does what the database gives back.
     */
    @Test
    fun aRoleWithBlanksAroundItWarnsAsTalosReadsItAndOpensNoWrite() {
        for (blank in listOf(" ", "\t", "\r", "\u0085", "\u00A0", "\u2003", "\u3000")) {
            for (padded in listOf("${blank}os:admin", "os:admin$blank", "$blank${blank}os:admin$blank")) {
                val roles = TalosRoles.fromOrganizations(listOf(padded))
                assertEquals(RoleAdvice.ADMIN, roles.advice, "U+" + blank.first().code.toString(16))
                assertEquals(true, roles.mayRead)
                assertEquals(false, MachineActionKind.entries.any(roles::allows), "a write on a padded role")
                assertEquals(roles, TalosRoles.fromOrganizations(roles.names), "read back from the database")
            }
        }
        assertEquals(RoleAdvice.MORE_THAN_READ, advice("os:reader", " os:operator"))
        assertEquals(RoleAdvice.READ_ONLY, advice(" os:reader"))
    }

    /** Kotlin's `trim` takes these off and Go's does not: for Talos they are part of a name it does not know. */
    @Test
    fun whatTalosDoesNotTrimIsNoRole() {
        for (other in listOf("\u001C", "\u001F", "\u200B", "\u2800", "\uFEFF")) {
            assertEquals(RoleAdvice.NO_ROLE, advice("${other}os:admin"), "U+" + other.first().code.toString(16))
        }
    }

    @Test
    fun ofSeveralSpellingsOfARoleTheExactOneCounts() {
        val exact = TalosRoles.fromOrganizations(listOf(" os:operator", "os:operator"))
        assertEquals(TalosRoles(setOf(TalosRole.OPERATOR)), exact)
        assertEquals(true, exact.allows(MachineActionKind.REBOOT))
        val many = TalosRoles.fromOrganizations((1..50).map { " ".repeat(it) + "os:admin" })
        assertEquals(listOf(" os:admin"), many.names)
    }

    /** `machined.go`: what poctos reads needs one of three roles. The ones that only write, and impersonation, are none. */
    @Test
    fun onlyThreeRolesMayReadMachines() {
        val reading = TalosRole.entries.filter { TalosRoles(setOf(it)).mayRead }
        assertEquals(listOf(TalosRole.READER, TalosRole.OPERATOR, TalosRole.ADMIN), reading)
        assertEquals(false, TalosRoles.fromOrganizations(listOf("os:future:writer")).mayRead)
    }

    @Test
    fun withoutATalosRoleTheCertificateIsFlagged() {
        val roles = TalosRoles.fromOrganizations(listOf("system:masters", " "))
        assertEquals(RoleAdvice.NO_ROLE, roles.advice)
        assertEquals(listOf("system:masters"), roles.names)
    }

    @Test
    fun namesListKnownRolesInAFixedOrderThenTheRest() {
        val roles = TalosRoles.fromOrganizations(listOf("custom", "os:admin", "os:reader"))
        assertEquals(listOf("os:reader", "os:admin", "custom"), roles.names)
    }
}
