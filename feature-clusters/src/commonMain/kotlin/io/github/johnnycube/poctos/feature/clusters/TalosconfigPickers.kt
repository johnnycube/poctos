package io.github.johnnycube.poctos.feature.clusters

import io.github.johnnycube.poctos.domain.model.SecretValue

/**
 * The two talosconfig sources that need the platform, implemented by the app: the document picker and the QR scanner.
 * The import stays common code and its tests feed [SourceResult]s directly. The same contract as pock8s's
 * `KubeconfigPickers`.
 *
 * Contract for implementations:
 * - [pickFile] opens the system document picker for one file and reads it read-only, once, up to 256 KiB, keeping no
 *   copy: not in app storage, not in a cache, not in a log, no persisted permission. It reads nothing while the app is
 *   locked: the picker is another app, behind which the app may lock, so only the picked document's address waits, and
 *   the document is opened after the unlock. If the caller is gone by then (its coroutine cancelled), nothing is read;
 *   if the app locks before the read ends, what was read is zeroed and the pick gives [SourceResult.Dropped]. It calls
 *   `reading` when it opens the document, so the screen can show that a read runs; a provider that does not deliver
 *   within its bound gives [SourceResult.TimedOut], and a pick while earlier reads still hang gives [SourceResult.Busy].
 * - [scanQr] asks for the camera permission only now, when the user chose the QR code, over the import screen; opens
 *   the scanner only while the app is unlocked; scans on the device without any network; and returns the first code's
 *   text only while the app is unlocked. A code decoded at or after a lock is dropped.
 * - [openCameraSettings] opens the app's settings, after Android stopped asking for the camera, and says on the user's
 *   return whether the camera is allowed now.
 * - None logs the content or puts it in an intent extra, a saved state or a notification.
 */
interface TalosconfigPickers {
    suspend fun pickFile(reading: () -> Unit = {}): SourceResult

    suspend fun scanQr(): SourceResult

    suspend fun openCameraSettings(): Boolean = false

    /** For previews and tests: no source is there. */
    object Unavailable : TalosconfigPickers {
        override suspend fun pickFile(reading: () -> Unit): SourceResult = SourceResult.Unreadable

        override suspend fun scanQr(): SourceResult = SourceResult.Refused(ScanNotice.NO_CAMERA)
    }
}

/**
 * What a source produced: the text, nothing (cancelled, empty clipboard), something that is not a talosconfig, a file
 * whose provider did not deliver in time, a scan refused for a reason ([Refused]), or what a lock cut off ([Dropped]).
 */
sealed interface SourceResult {
    /** The text holds a private key: [SecretValue] never shows it in `toString`. */
    data class Text(val text: SecretValue) : SourceResult

    data object Nothing : SourceResult

    data object Unreadable : SourceResult

    /** The provider of a picked file did not deliver it within the bound: what it delivered so far was zeroed. */
    data object TimedOut : SourceResult

    /**
     * The file was not opened: earlier picks whose providers never answered still hold every read the app allows, until
     * those providers answer or the app's process ends. Not "unreadable": nothing is wrong with this file.
     */
    data object Busy : SourceResult

    data class Refused(val notice: ScanNotice) : SourceResult

    /**
     * The app locked while the file was read or the scanner was open: what was read is zeroed, and nothing is said to
     * the locked app. The import says after the unlock that a file read was cut off (`FileNotice.INTERRUPTED`).
     */
    data object Dropped : SourceResult
}
