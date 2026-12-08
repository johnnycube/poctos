package io.github.johnnycube.poctos.app

import android.app.Application
import dev.zacsweers.metro.createGraphFactory
import io.github.johnnycube.poctos.app.clipboard.keepSelectionsInTheApp
import io.github.johnnycube.poctos.app.lock.LockTriggers
import io.github.johnnycube.poctos.app.security.SecureWindowPolicy

class PoctosApplication : Application() {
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
}
