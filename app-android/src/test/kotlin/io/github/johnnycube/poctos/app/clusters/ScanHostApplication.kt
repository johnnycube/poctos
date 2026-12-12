package io.github.johnnycube.poctos.app.clusters

import android.app.Application
import kotlinx.coroutines.flow.MutableStateFlow

/** An application that only hosts the scanner, for its own tests: no graph, no lock, no window policy. */
class ScanHostApplication :
    Application(),
    QrScanHost {
    override val scanWanted = MutableStateFlow(true)
    val delivered = mutableListOf<QrDecoded>()

    override fun deliverScan(decoded: QrDecoded) {
        delivered += decoded
    }
}
