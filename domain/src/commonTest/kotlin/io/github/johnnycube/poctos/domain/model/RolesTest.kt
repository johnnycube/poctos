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
