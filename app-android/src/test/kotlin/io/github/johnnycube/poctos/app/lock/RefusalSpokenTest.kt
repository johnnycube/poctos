package io.github.johnnycube.poctos.app.lock

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Application
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.feature.shell.database.DatabaseScreen
import io.github.johnnycube.poctos.feature.shell.database.DatabaseScreenState
import io.github.johnnycube.poctos.feature.shell.lock.LockFailure
import io.github.johnnycube.poctos.feature.shell.lock.LockScreen
import io.github.johnnycube.poctos.feature.shell.lock.LockScreenState
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * What Android tells a screen reader of a device that poctos cannot run on, held sideways with large text. The column is a stop of
 * the keyboard there, which scrolls it. A screen reader must not take it for one: it would read the title and the reason in one go,
 * and the title would be no heading to jump to. What TalkBack makes of it only a device shows.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA], qualifiers = "w780dp-h360dp-land", fontScale = 2f)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RefusalSpokenTest {
    init {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        shadowOf(app.getSystemService(AccessibilityManager::class.java)).run {
            setEnabledAccessibilityServiceList(listOf(AccessibilityServiceInfo()))
            setEnabled(true)
            setTouchExplorationEnabled(true)
        }
    }

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun views(view: View): Sequence<View> =
        sequenceOf(view) + ((view as? ViewGroup)?.children?.flatMap(::views) ?: emptySequence())

    private fun infoOf(node: SemanticsNode): AccessibilityNodeInfo? =
        views(compose.activity.window.decorView).firstNotNullOf { it.accessibilityNodeProvider }.createAccessibilityNodeInfo(node.id)

    private fun assertReadOneByOne(title: String, screen: @Composable () -> Unit) {
        compose.setContent { PoctosTheme { screen() } }
        compose.waitForIdle()
        compose.onNode(SCROLLS).assertExists("the text is longer than the window")
        for (text in listOf(title, REASON)) {
            val node = compose.onNodeWithText(text).fetchSemanticsNode()
            val info = assertNotNull(infoOf(node), text)
            assertEquals(text, info.text?.toString())
            assertEquals(text == title, info.isHeading, text)
            for (around in generateSequence(node.parent) { it.parent }.mapNotNull(::infoOf)) {
                assertFalse(around.isFocusable || around.isClickable || around.isScreenReaderFocusable, "a stop around \"$text\": $around")
                assertTrue(around.text == null && around.contentDescription == null, "said around \"$text\": $around")
            }
        }
    }

    @Test
    fun `the lock screen's title is a heading and the reason is read by itself`() =
        assertReadOneByOne("poctos cannot run on this device") { LockScreen(LockScreenState(failure = LockFailure.SOFTWARE_KEYS), {}) }

    @Test
    fun `the database screen's title is a heading and the reason is read by itself`() =
        assertReadOneByOne(DATABASE_TITLE) { DatabaseScreen(DatabaseScreenState(mayPass = false, softwareKeys = true), {}) }

    private companion object {
        val SCROLLS: SemanticsMatcher = hasScrollAction()
        const val DATABASE_TITLE = "The cluster list did not open"
        const val REASON =
            "This device keeps keys in software only. poctos needs secure hardware to protect your credentials, so it cannot run here."
    }
}
