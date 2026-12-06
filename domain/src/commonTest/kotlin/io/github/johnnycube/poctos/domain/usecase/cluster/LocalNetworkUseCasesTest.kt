package io.github.johnnycube.poctos.domain.usecase.cluster

import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.testing.FakeLocalNetworkAccess
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CheckLocalNetworkTest {
    private val access = FakeLocalNetworkAccess(LocalNetworkPermission.NOT_ASKED)
    private val check = CheckLocalNetwork(access)

    @Test
    fun aLanAddressIsDeniedWithThePermissionThatSaysWhatToDo() = runTest {
        val blocking = listOf(LocalNetworkPermission.NOT_ASKED, LocalNetworkPermission.DENIED, LocalNetworkPermission.DENIED_PERMANENTLY)
        for (permission in blocking) {
            access.permission = permission
            assertEquals(TalosFailure.LocalNetworkDenied("192.168.10.11", permission), check("192.168.10.11"))
        }
    }

    @Test
    fun aLanAddressThatAVpnCarriesIsNotGated() = runTest {
        access.viaVpn += "192.168.10.11"
        assertNull(check("192.168.10.11"))
    }

    @Test
    fun loopbackIsNeverGated() = runTest {
        assertNull(check("127.0.0.1"))
        assertNull(check("localhost"))
        assertNull(check("::1"))
        assertTrue(access.lookups.isEmpty())
    }

    @Test
    fun namesAndOtherAddressesAskThePlatform() = runTest {
        access.localNames += "talos.home.arpa"
        assertEquals(LocalNetworkPermission.NOT_ASKED, check("talos.home.arpa")?.permission)
        assertNull(check("talos.example.com"))
        assertEquals(listOf("talos.home.arpa", "talos.example.com"), access.lookups)
    }

    @Test
    fun withAccessOrWithoutTheGateNothingIsCheckedOrResolved() = runTest {
        for (permission in listOf(LocalNetworkPermission.GRANTED, LocalNetworkPermission.NOT_REQUIRED)) {
            access.permission = permission
            assertNull(check("192.168.10.11"))
        }
        assertTrue(access.lookups.isEmpty())
    }
}

class RequestLocalNetworkAccessTest {
    private val access = FakeLocalNetworkAccess(LocalNetworkPermission.NOT_ASKED)
    private val sessions = FakeClusterSessions()
    private val request = RequestLocalNetworkAccess(access, sessions)

    @Test
    fun theFirstTapShowsTheSystemDialogAndScreensLoadAgain() = runTest {
        assertEquals(LocalNetworkPermission.GRANTED, request())
        assertEquals(1, access.requests)
        assertEquals(1, sessions.renewCount)
    }

    @Test
    fun afterDontAskAgainOnlyTheSettingsAreLeft() = runTest {
        access.permission = LocalNetworkPermission.DENIED_PERMANENTLY
        assertEquals(LocalNetworkPermission.GRANTED, request())
        assertEquals(0, access.requests)
        assertEquals(1, access.settingsOpened)
    }

    @Test
    fun withoutTheGateNothingIsShown() = runTest {
        access.permission = LocalNetworkPermission.NOT_REQUIRED
        assertEquals(LocalNetworkPermission.NOT_REQUIRED, request())
        assertEquals(0, access.requests + access.settingsOpened)
    }
}
