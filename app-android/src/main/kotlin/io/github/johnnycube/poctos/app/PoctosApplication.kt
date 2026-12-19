package io.github.johnnycube.poctos.app

import android.app.Application
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import dev.zacsweers.metro.createGraphFactory
import io.github.johnnycube.poctos.app.clipboard.keepSelectionsInTheApp
import io.github.johnnycube.poctos.app.clusters.QrDecoded
import io.github.johnnycube.poctos.app.clusters.QrScanHost
import io.github.johnnycube.poctos.app.lock.LockTriggers
import io.github.johnnycube.poctos.app.platform.leaveScreenReaderInPlace
import io.github.johnnycube.poctos.app.security.SecureWindowPolicy
import kotlinx.coroutines.flow.StateFlow

/** Open, with its [graph], only for the tests that run the whole app on fakes. */
open class PoctosApplication :
    Application(),
    QrScanHost {
    /** The compile-time checked dependency graph of the app. */
    open val graph: AppGraph by lazy { createGraphFactory<AppGraph.Factory>().create(this) }

    override fun onCreate() {
        super.onCreate()
        // Before any activity exists, so every window of the app is protected from its first frame.
        registerActivityLifecycleCallbacks(SecureWindowPolicy())
        // Before the first composition, so no selection ever offers another app the text.
        keepSelectionsInTheApp()
        leaveScreenReaderInPlace()
        // The vault's prompt needs the resumed activity; the lock needs to hear about background, screen off and keyguard.
        registerActivityLifecycleCallbacks(graph.foregroundActivities)
        // The clipboard hears the screen-off first: a copy of the app it knows to be its own goes before the lock begins.
        LockTriggers(this, graph.appLock, onScreenOff = graph.sensitiveClipboard::onScreenOff).register()
        // The clipboard's backstop for a focus loss that never came. Here, not in a composition: a finished activity's
        // composition is gone before the process's stop arrives, 700 ms after its last activity stopped.
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) graph.sensitiveClipboard.onBackground() },
        )
        BuildVariant.onCreate(this)
    }

    // The scanner's way to the import, in memory: the sources keep a code only while a scan waits and the app is unlocked.
    override val scanWanted: StateFlow<Boolean> get() = graph.talosconfigSources.scanWanted

    override fun deliverScan(decoded: QrDecoded) = graph.talosconfigSources.deliverScan(decoded)
}
