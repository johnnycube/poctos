package io.github.johnnycube.poctos.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity

/**
 * The single activity. A `FragmentActivity` because BiometricPrompt hosts its UI in fragments. Everything it shows sits
 * behind the lock gate of [PoctosApp]: the first frame of every process is the lock screen.
 */
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Edge to edge: the dock and the rail pad themselves for the system bars.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // FLAG_SECURE and overlay hiding come from SecureWindowPolicy, registered in PoctosApplication.
        val graph = (application as PoctosApplication).graph
        // Before the activity starts: result launchers must be registered on every creation, rotation included.
        graph.talosconfigSources.attach(this)
        graph.localNetworkAccess.attach(this)
        setContent { PoctosApp(graph) }
    }
}
