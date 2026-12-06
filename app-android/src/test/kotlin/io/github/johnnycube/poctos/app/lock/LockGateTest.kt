package io.github.johnnycube.poctos.app.lock

import android.Manifest
import android.app.Application
import android.os.Build
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.app.APP_CONTENT_TAG
import io.github.johnnycube.poctos.app.MainActivity
import io.github.johnnycube.poctos.app.PoctosApplication
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.feature.shell.lock.LockFailure
import io.github.johnnycube.poctos.feature.shell.lock.LockScreenState
import io.github.johnnycube.poctos.feature.shell.lock.LockTags
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Security review, App lock 1: the first frame of a process is the lock screen; nothing of the app is composed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
class LockGateTest {
    init {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
    }

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun `a new process shows the lock screen and composes no content`() {
        compose.onNodeWithTag(LockTags.SCREEN).assertExists()
        compose.onNodeWithTag(APP_CONTENT_TAG).assertDoesNotExist()
        val lock = (compose.activity.application as PoctosApplication).graph.appLock
        assertIs<LockState.Locked>(lock.state.value)
    }

    @Test
    fun `the lock screen shows what the lock reports`() {
        assertEquals(LockScreenState(), lockScreenState(LockState.Locked(), softwareKeys = false))
        assertEquals(LockScreenState(unlocking = true), lockScreenState(LockState.Unlocking, softwareKeys = false))
        assertEquals(
            LockScreenState(failure = LockFailure.KEY_INVALIDATED, softwareKeys = true),
            lockScreenState(LockState.Locked(TalosFailure.VaultKeyInvalidated), softwareKeys = true),
        )
        assertEquals(
            LockScreenState(failure = LockFailure.CANCELLED, obscured = true),
            lockScreenState(LockState.Locked(TalosFailure.AuthenticationCancelled), softwareKeys = false, obscured = true),
        )
    }
}
