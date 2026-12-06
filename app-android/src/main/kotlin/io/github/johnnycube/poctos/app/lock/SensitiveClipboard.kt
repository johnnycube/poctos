package io.github.johnnycube.poctos.app.lock

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle

/**
 * Copies secrets so that they do not linger (spec, "Security model"; decision 0003, keyboard and clipboard hygiene):
 * the clip is flagged sensitive, which hides it from the clipboard preview and keyboards, and the app clears it on
 * lock if it is still the app's clip.
 */
class SensitiveClipboard(context: Context) {
    private val clipboard = context.getSystemService(ClipboardManager::class.java)
    private var copied = false

    fun copy(text: CharSequence) {
        val clip = ClipData.newPlainText(LABEL, text)
        clip.description.extras = PersistableBundle().apply { putBoolean(extraIsSensitive(), true) }
        clipboard.setPrimaryClip(clip)
        copied = true
    }

    /**
     * Clears the clipboard if the app put a secret there and nothing replaced it since. In the background Android hides
     * the clip from the app; then the description is unreadable and the clip is cleared to be safe.
     */
    fun clearIfOurs() {
        if (!copied) return
        copied = false
        val description = clipboard.primaryClipDescription
        if (description == null || description.label == LABEL) clipboard.clearPrimaryClip()
    }

    /** The constant arrived in API 33; earlier releases honour the same key, as the platform documentation suggests. */
    private fun extraIsSensitive(): String = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> ClipDescription.EXTRA_IS_SENSITIVE
        else -> "android.content.extra.IS_SENSITIVE"
    }

    private companion object {
        const val LABEL = "poctos secret"
    }
}
