package io.github.johnnycube.poctos.app.clipboard

import android.widget.Magnifier
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuComponent
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSeparator
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSession
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import kotlinx.coroutines.awaitCancellation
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

    /** What the menu shows, separators left out. */
    fun components(): List<TextContextMenuComponent> =
        assertNotNull(menu, "the long press selected text and opened the toolbar").data().components.filterNot { it is TextContextMenuSeparator }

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
