package io.github.johnnycube.poctos.app.clipboard

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.widget.Magnifier
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuComponent
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSeparator
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSession
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import kotlinx.coroutines.awaitCancellation
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import kotlin.test.assertNotNull

/**
 * Stands in for the floating toolbar of a selection, which Robolectric does not draw: keeps the menu Compose builds for
 * the selection, lists it, and taps its items as a finger would. Ported from pock8s.
 */
class TestToolbar : TextContextMenuProvider {
    private var menu: TextContextMenuDataProvider? = null

    override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
        menu = dataProvider
        try {
            awaitCancellation()
        } finally {
            menu = null
        }
    }

    val isOpen: Boolean get() = menu != null

    /** What the menu shows, separators left out. */
    fun components(): List<TextContextMenuComponent> =
        assertNotNull(menu, "the long press selected text and opened the toolbar").data().components.filterNot {
            it is TextContextMenuSeparator
        }

    fun tapCopy() {
        val copy = components().filterIsInstance<TextContextMenuItem>().single { it.key == TextContextMenuKeys.CopyKey }
        copy.onClick(object : TextContextMenuSession {
            override fun close() = Unit
        })
    }
}

/** The magnifier of a long press is a hardware-rendered popup, which Robolectric cannot draw. */
@Implements(Magnifier::class)
class NoMagnifier {
    @Implementation
    protected fun show(sourceCenterX: Float, sourceCenterY: Float, magnifierCenterX: Float, magnifierCenterY: Float) = Unit
}

/**
 * Installs an app that offers to process selected text, as Translate does, so a menu would list it if it could. The
 * package is installed without activities and the activity is added to it afterwards, as Robolectric registers the
 * filters of an activity only when it adds it. Installing twice replaces the first.
 */
fun installTextProcessor(context: Context) {
    val pm = shadowOf(context.packageManager)
    val application = ApplicationInfo().apply { packageName = TEXT_PROCESSOR.packageName }
    val activity = ActivityInfo().apply {
        packageName = TEXT_PROCESSOR.packageName
        name = TEXT_PROCESSOR.className
        exported = true
        applicationInfo = application
    }
    pm.installPackage(
        PackageInfo().apply {
            packageName = TEXT_PROCESSOR.packageName
            applicationInfo = application
        },
    )
    // The activity is added to the installed package here, not in its PackageInfo: only then does Robolectric make the
    // room for its intent filters that addIntentFilterForActivity needs.
    pm.addOrUpdateActivity(activity)
    pm.addIntentFilterForActivity(TEXT_PROCESSOR, IntentFilter(Intent.ACTION_PROCESS_TEXT).apply { addDataType("text/plain") })
}

private val TEXT_PROCESSOR = ComponentName("org.example.translate", "org.example.translate.TranslateActivity")
