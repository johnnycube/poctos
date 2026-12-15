package io.github.johnnycube.poctos.app.clipboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.os.SystemClock
import kotlin.time.Duration.Companion.milliseconds

/**
 * [ClipboardPort] on Android's [ClipboardManager]. The marker sits in the description's extras, beside the sensitive
 * flag; only the description is read, never the clip, so Android shows no "pasted from your clipboard" notice for it.
 * The label says nothing about the content: every app that may read the clip can read the label too. The copy time is
 * `elapsedRealtime`, which runs on across the app's processes (the clipboard does not survive a reboot).
 */
class AndroidClipboardPort internal constructor(
    context: Context,
    /** How the clip is set: the system's call, or a test's that throws as the system does for a clip too large. */
    private val setClip: (ClipboardManager, ClipData) -> Unit,
) : ClipboardPort {
    constructor(context: Context) : this(context, { manager, clip -> manager.setPrimaryClip(clip) })

    private val clipboard = context.getSystemService(ClipboardManager::class.java)

    override fun put(text: CharSequence, sensitive: Boolean, marker: String): Boolean {
        val clip = ClipData.newPlainText(LABEL, text)
        clip.description.extras = PersistableBundle().apply {
            putString(EXTRA_MARKER, marker)
            putLong(EXTRA_COPIED_AT, SystemClock.elapsedRealtime())
            if (sensitive) putBoolean(extraIsSensitive(), true)
        }
        // For a clip larger than the Binder transaction's buffer the system throws (a TransactionTooLargeException wrapped
        // in a RuntimeException). It is caught here so the app does not crash; nothing of the text goes into a log.
        return try {
            setClip(clipboard, clip)
            true
        } catch (_: RuntimeException) {
            false
        }
    }

    override fun marker(): ClipMarker {
        val description = clipboard.primaryClipDescription ?: return ClipMarker.Unreadable
        val extras = description.extras ?: return ClipMarker.Readable(null)
        val copiedAt = extras.getLong(EXTRA_COPIED_AT, -1L).takeIf { it >= 0 }
        return ClipMarker.Readable(
            marker = extras.getString(EXTRA_MARKER),
            sensitive = extras.getBoolean(extraIsSensitive(), false),
            age = copiedAt?.let { (SystemClock.elapsedRealtime() - it).milliseconds },
        )
    }

    override fun clear() = clipboard.clearPrimaryClip()

    /** The same call: Android lets an app clear the clipboard without focus, only reading needs it. */
    override fun clearUnseen() = clipboard.clearPrimaryClip()

    override fun onChanged(listener: () -> Unit) {
        clipboard.addPrimaryClipChangedListener { listener() }
    }

    /** The constant arrived in API 33; earlier releases honour the same key, as the platform documentation suggests. */
    private fun extraIsSensitive(): String = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> ClipDescription.EXTRA_IS_SENSITIVE
        else -> LEGACY_EXTRA_IS_SENSITIVE
    }

    companion object {
        const val LABEL = "poctos"
        const val EXTRA_MARKER = "io.github.johnnycube.poctos.extra.CLIP"
        const val EXTRA_COPIED_AT = "io.github.johnnycube.poctos.extra.COPIED_AT"
        const val LEGACY_EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
    }
}
