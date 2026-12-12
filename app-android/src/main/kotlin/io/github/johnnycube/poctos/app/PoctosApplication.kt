package io.github.johnnycube.poctos.app

import android.app.Application
import dev.zacsweers.metro.createGraphFactory
import io.github.johnnycube.poctos.app.clipboard.keepSelectionsInTheApp
import io.github.johnnycube.poctos.app.clusters.QrDecoded
import io.github.johnnycube.poctos.app.clusters.QrScanHost
import io.github.johnnycube.poctos.app.lock.LockTriggers
import io.github.johnnycube.poctos.app.security.SecureWindowPolicy
import kotlinx.coroutines.flow.StateFlow

class PoctosApplication :
    Application(),
    QrScanHost {
    /** The compile-time checked dependency graph of the app. */
    val graph: AppGraph by lazy { createGraphFactory<AppGraph.Factory>().create(this) }

    override fun onCreate() {
        super.onCreate()
        // Before any activity exists, so every window of the app is protected from its first frame.
        registerActivityLifecycleCallbacks(SecureWindowPolicy())
        // Before the first composition, so no selection ever offers another app the text.
        keepSelectionsInTheApp()
        // The vault's prompt needs the resumed activity; the lock needs to hear about background, screen off and keyguard.
        registerActivityLifecycleCallbacks(graph.foregroundActivities)
        LockTriggers(this, graph.appLock).register()
        BuildVariant.onCreate(this)
    }

    // The scanner's way to the import, in memory: the sources keep a code only while a scan waits and the app is unlocked.
    override val scanWanted: StateFlow<Boolean> get() = graph.talosconfigSources.scanWanted

    override fun deliverScan(decoded: QrDecoded) = graph.talosconfigSources.deliverScan(decoded)
}
