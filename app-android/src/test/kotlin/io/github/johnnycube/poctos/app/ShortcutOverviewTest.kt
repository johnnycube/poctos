package io.github.johnnycube.poctos.app

import android.Manifest
import android.app.Application
import android.os.Build
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.ui.keys.AppKey
import io.github.johnnycube.poctos.ui.keys.KeyHost
import io.github.johnnycube.poctos.ui.keys.ScreenKeys
import io.github.johnnycube.poctos.ui.keys.offersKeys
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Android's overview of the shortcuts: what works on the present screen, and nothing from a locked app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
class ShortcutOverviewTest {
    init {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
    }

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun `a locked app lists no shortcut`() {
        val groups = mutableListOf<KeyboardShortcutGroup>()
        compose.waitForIdle()
        compose.runOnUiThread { compose.activity.onProvideKeyboardShortcuts(groups, null, 0) }
        assertEquals(emptyList(), groups.flatMap { it.items }.map { it.label.toString() })
    }

    @Test
    fun `the overview lists the keys that work now, and none once the app is gone`() {
        val overview = ShortcutOverview()
        val keys = ScreenKeys()
        var unlocked by mutableStateOf(true)
        var offered by mutableStateOf(listOf(AppKey.FILTER, AppKey.REFRESH, AppKey.CLUSTER_2, AppKey.BACK))
        compose.runOnUiThread {
            compose.activity.setContent {
                if (unlocked) {
                    overview.Show(keys)
                    KeyHost(keys) { Box(Modifier.offersKeys(offered.associateWith { {} })) }
                }
            }
        }
        compose.waitForIdle()
        fun listed() = overview.group("poctos")?.items.orEmpty().map { Triple(it.label.toString(), it.modifiers, it.keycode) }
        assertEquals(offered, keys.available)
        assertEquals(
            listOf(
                Triple("Go to the filter", 0, KeyEvent.KEYCODE_UNKNOWN),
                Triple("Refresh", KeyEvent.META_CTRL_ON, KeyEvent.KEYCODE_R),
                Triple("Open cluster 2", KeyEvent.META_CTRL_ON, KeyEvent.KEYCODE_2),
                Triple("Close or go back", 0, KeyEvent.KEYCODE_ESCAPE),
            ),
            listed(),
        )
        assertEquals('/', overview.group("poctos")!!.items.first().baseCharacter)

        compose.runOnUiThread { offered = listOf(AppKey.BACK) }
        compose.waitForIdle()
        assertEquals(listOf("Close or go back"), listed().map { it.first })

        compose.runOnUiThread { unlocked = false }
        compose.waitForIdle()
        assertNull(overview.group("poctos"))
    }

    /** A character belongs to the text field that has the focus, also one of the app's keys. */
    @Test
    fun `a text field keeps its characters`() {
        val keys = ScreenKeys()
        val done = mutableListOf<AppKey>()
        var text by mutableStateOf("")
        compose.runOnUiThread {
            compose.activity.setContent {
                KeyHost(keys) {
                    Box(Modifier.offersKeys(listOf(AppKey.FILTER, AppKey.CLUSTER_1).associateWith { key -> { done += key } })) {
                        BasicTextField(text, { text = it }, Modifier.testTag("field"))
                    }
                }
            }
        }
        compose.onNodeWithTag("field").requestFocus()
        compose.onNodeWithTag("field").performKeyInput {
            pressKey(Key.Slash)
            pressKey(Key.One)
        }
        assertEquals("/1", text)
        assertEquals(emptyList(), done)
    }
}
