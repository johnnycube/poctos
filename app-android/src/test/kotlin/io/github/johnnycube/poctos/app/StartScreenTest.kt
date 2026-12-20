package io.github.johnnycube.poctos.app

import android.app.Application
import android.content.ComponentName
import android.os.Build
import android.view.ContextThemeWrapper
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.R
import io.github.johnnycube.poctos.app.clusters.QrScanActivity
import io.github.johnnycube.poctos.ui.theme.PoctosColors
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** What Android draws before the first frame, from the theme in the manifest: the app's canvas, light or dark as the system is. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
class StartScreenTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()

    @Test
    @Config(qualifiers = "notnight")
    fun `a light system starts on the light canvas with dark icons in the bars`() = assertStart(PoctosColors.Light, darkIcons = true)

    @Test
    @Config(qualifiers = "night")
    fun `a dark system starts on the dark canvas with light icons in the bars`() = assertStart(PoctosColors.Dark, darkIcons = false)

    /** A camera picture fills it: it keeps the plain theme. */
    @Test
    fun `the scanner keeps its theme`() = assertEquals(R.style.Theme_Poctos, themeOf(QrScanActivity::class.java))

    private fun assertStart(colors: PoctosColors, darkIcons: Boolean) {
        // Android wants the attributes in the order of their ids.
        val sorted = intArrayOf(
            android.R.attr.windowBackground,
            android.R.attr.windowLightStatusBar,
            android.R.attr.windowLightNavigationBar,
        ).sortedArray()
        val values = ContextThemeWrapper(application, themeOf(MainActivity::class.java)).obtainStyledAttributes(sorted)
        assertEquals(colors.canvas.toArgb(), values.getColor(sorted.indexOf(android.R.attr.windowBackground), 0))
        assertEquals(darkIcons, values.getBoolean(sorted.indexOf(android.R.attr.windowLightStatusBar), !darkIcons))
        assertEquals(darkIcons, values.getBoolean(sorted.indexOf(android.R.attr.windowLightNavigationBar), !darkIcons))
        values.recycle()
    }

    private fun themeOf(activity: Class<*>): Int =
        application.packageManager.getActivityInfo(ComponentName(application, activity), 0).themeResource
}
