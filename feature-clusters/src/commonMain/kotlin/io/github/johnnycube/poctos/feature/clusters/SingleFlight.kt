package io.github.johnnycube.poctos.feature.clusters

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Runs one block at a time. A double tap on "Open file" or "Scan a QR code" would otherwise open two pickers, ask for
 * the camera twice or open two scanners, the second cancelling the first one's wait. Main thread only, as the taps that
 * call it. The same class as pock8s's.
 */
class SingleFlight {
    private var running: Job? = null

    /** Launches [block] in [scope] and returns true, or returns false while the last one still runs. */
    fun start(scope: CoroutineScope, block: suspend CoroutineScope.() -> Unit): Boolean {
        if (running?.isActive == true) return false
        running = scope.launch(block = block)
        return true
    }

    /** Ends the block that runs, if one does: its screen is gone. */
    fun cancel() {
        running?.cancel()
        running = null
    }
}
