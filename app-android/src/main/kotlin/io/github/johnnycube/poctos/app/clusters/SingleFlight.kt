package io.github.johnnycube.poctos.app.clusters

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Runs one block at a time. A double tap on "Scan a QR code" would otherwise ask for the camera twice or open two
 * scanners, the second cancelling the first one's wait. Main thread only, as the taps that call it.
 */
class SingleFlight {
    private var running: Job? = null

    /** Launches [block] in [scope] and returns true, or returns false while the last one still runs. */
    fun start(scope: CoroutineScope, block: suspend CoroutineScope.() -> Unit): Boolean {
        if (running?.isActive == true) return false
        running = scope.launch(block = block)
        return true
    }
}
