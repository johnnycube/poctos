package io.github.johnnycube.poctos.feature.clusters

import androidx.compose.runtime.Immutable
import io.github.johnnycube.poctos.domain.model.ContextPreview
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.domain.model.TalosFailure

/** The three steps of an import: hand over a talosconfig, choose contexts, review what they may do. */
enum class AddClusterStep { SOURCE, CONTEXTS, REVIEW }

/**
 * Where a talosconfig came from. Every source goes through the same reader, contexts and review; a scan only adds the
 * reminder to close the QR code, which is still on a screen somewhere (backlog P2-4).
 */
enum class ImportSource { FILE, CLIPBOARD, QR }

/**
 * Why a scan gave no talosconfig. None of them quotes what was scanned: a QR code that is not a talosconfig may still
 * hold something private, and one that is part of a talosconfig holds a key.
 */
enum class ScanNotice {
    /** The camera was refused; Android asks again the next time. */
    CAMERA_DENIED,

    /** The camera was refused for good: Android no longer asks, only the app's settings can allow it. */
    CAMERA_SETTINGS,

    /** The device has no camera, or none could be opened. */
    NO_CAMERA,

    /** One code of several (QR structured append): a talosconfig that needs several codes stays a file. */
    TOO_LARGE,

    /** Text that is not a talosconfig in plain text: a link, a Wi-Fi code, compressed or binary data. */
    NOT_A_TALOSCONFIG,
}

/** Why a picked file gave nothing, said beside "Open file". Neither names the file or quotes what was read. */
enum class FileNotice {
    /** The app that holds the file did not deliver it within 30 seconds (a cloud file offline, a provider that hangs). */
    TIMED_OUT,

    /** poctos locked while the file was read; what was read is dropped, and the user opens it again. */
    INTERRUPTED,

    /** Earlier files whose apps never answered still hold every read; closing poctos ends them, or the user pastes. */
    BUSY,
}

/**
 * An import that a lock cut short (P2-24), by the names of its contexts: what is a cluster now and what is not. Names only,
 * in memory only; the keys are gone with the preview.
 */
@Immutable
data class ImportCut(val stored: List<String>, val notStored: List<String>)

/**
 * Everything the import screen draws. The preview holds the private keys of the talosconfig, so this state lives only
 * in the ViewModel's memory: nothing of it goes to saved state, and leaving the screen drops it. After process death the
 * import starts over, which is the price of never writing a key outside the vault.
 */
@Immutable
data class AddClusterState(
    val step: AddClusterStep = AddClusterStep.SOURCE,
    /** Reading the file or parsing the talosconfig. */
    val reading: Boolean = false,
    /** The picked file's provider delivers it: a lock now cuts the read off, which [FileNotice.INTERRUPTED] says. */
    val readingFile: Boolean = false,
    val importing: Boolean = false,
    /** Why the last talosconfig could not be read or imported. */
    val failure: TalosFailure? = null,
    /** The paste came back empty: the clipboard held no text. */
    val clipboardEmpty: Boolean = false,
    /** Why the last scan gave no talosconfig. */
    val scanNotice: ScanNotice? = null,
    /** Why the last picked file gave nothing. */
    val fileNotice: FileNotice? = null,
    /** A lock cut the last import short; on the first step, until the next source, the next lock or the way out. */
    val importCut: ImportCut? = null,
    /** The contexts came from a QR code, which the user should close now. */
    val scanned: Boolean = false,
    val contexts: List<ContextPreview> = emptyList(),
    /** Names of the chosen contexts, in the talosconfig's order. */
    val selected: Set<String> = emptySet(),
) {
    val chosen: List<ContextPreview> get() = contexts.filter { it.name in selected }

    /** The review warns when any chosen identity may do more than read. */
    val canContinue: Boolean get() = chosen.isNotEmpty() && chosen.all { it.importable }
}

sealed interface AddClusterIntent {
    /** "Open file": the system picker, then the file read after the unlock, one pick or scan at a time. */
    data object OpenFile : AddClusterIntent

    /** "Scan a QR code": the camera asked for now, then the scanner, one pick or scan at a time. */
    data object ScanQr : AddClusterIntent

    /** "Open settings" under the notice that Android no longer asks for the camera. */
    data object OpenCameraSettings : AddClusterIntent

    /**
     * The file picker, the clipboard or the scanner produced text. Null: the user cancelled, the clipboard was empty, or
     * the scanner was closed without a code.
     */
    data class Loaded(val text: SecretValue?, val source: ImportSource = ImportSource.FILE) : AddClusterIntent

    /** The file could not be read (too large, gone, no permission). */
    data object LoadFailed : AddClusterIntent

    /** The file's provider did not deliver it in time. */
    data object LoadTimedOut : AddClusterIntent

    /** The file was not opened: earlier reads still wait for providers that never answered. */
    data object LoadBusy : AddClusterIntent

    /** The scan gave no talosconfig, for [notice]'s reason. */
    data class ScanRefused(val notice: ScanNotice) : AddClusterIntent

    /** The camera is allowed now (the user came back from the app's settings): the camera notice has done its job. */
    data object CameraAllowed : AddClusterIntent

    data class Toggle(val context: String) : AddClusterIntent

    data object Continue : AddClusterIntent

    data object Import : AddClusterIntent

    /** One step back inside the flow; from the first step, the shell's Back leaves the screen. */
    data object StepBack : AddClusterIntent

    data object StartOver : AddClusterIntent
}
