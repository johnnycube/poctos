package io.github.johnnycube.poctos.app.platform

import android.Manifest
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import io.github.johnnycube.poctos.domain.model.HostLocality
import io.github.johnnycube.poctos.domain.model.LocalNetworkAddresses
import io.github.johnnycube.poctos.domain.model.LocalNetworkPermission
import io.github.johnnycube.poctos.domain.port.LocalNetworkAccess
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.ref.WeakReference
import java.net.InetAddress
import java.net.UnknownHostException
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.seconds

/**
 * Android 17's local network protection (developer.android.com/privacy-and-security/local-network-permission): an app
 * that targets API 37 reaches the LAN only with the runtime permission `ACCESS_LOCAL_NETWORK` (protection level
 * dangerous, group `NEARBY_DEVICES`); before 17, or for an app that targets less, `INTERNET` covers it and nothing is
 * asked.
 *
 * App-scoped like the document picker: [attach] registers the result launchers in every new activity, so an answer that
 * arrives after a rotation reaches the coroutine that waits for it.
 *
 * "Don't ask again" is not reported by the platform directly. `shouldShowRequestPermissionRationale` is true only after
 * one denial, and false both before the first request and after the final one; so the first time it is seen true is
 * remembered (a flag in private, non-backed-up preferences, no secret), and false after that means denied for good.
 * Android 17 may reset the count and show the dialog again; the rationale is then true again and the state follows.
 */
class AndroidLocalNetworkAccess(
    private val application: Application,
    private val sdkInt: Int = Build.VERSION.SDK_INT,
) : LocalNetworkAccess {
    private val preferences = application.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private var activity: WeakReference<ComponentActivity>? = null
    private var requestPermission: ActivityResultLauncher<String>? = null
    private var pending: CompletableDeferred<Unit>? = null

    /** Call from the activity's `onCreate`, before it is started. */
    fun attach(activity: ComponentActivity) {
        this.activity = WeakReference(activity)
        requestPermission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { pending?.complete(Unit) }
    }

    private val gated: Boolean get() = sdkInt >= ANDROID_17 && application.applicationInfo.targetSdkVersion >= ANDROID_17

    override fun permission(): LocalNetworkPermission {
        if (!gated) return LocalNetworkPermission.NOT_REQUIRED
        if (application.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED) return LocalNetworkPermission.GRANTED
        val rationale = activity?.get()?.takeUnless { it.isDestroyed }?.shouldShowRequestPermissionRationale(PERMISSION) == true
        if (rationale) preferences.edit().putBoolean(DENIED_ONCE, true).apply()
        return localNetworkPermission(rationale = rationale, deniedBefore = preferences.getBoolean(DENIED_ONCE, false))
    }

    override suspend fun isOnLocalNetwork(host: String): Boolean = withContext(Dispatchers.IO) {
        if (!gated) return@withContext false
        when (LocalNetworkAddresses.classify(host)) {
            HostLocality.LOOPBACK, HostLocality.REMOTE -> false
            // A .local name is resolved over mDNS, which already needs the permission.
            HostLocality.LOCAL -> parseLiteral(host)?.let { !carriedByVpn(it) } ?: true
            HostLocality.NAME -> resolve(host).any { LocalNetworkAddresses.isLocalAddress(it.hostAddress.orEmpty()) && !carriedByVpn(it) }
        }
    }

    override suspend fun request(): LocalNetworkPermission = withContext(Dispatchers.Main.immediate) {
        val launcher = requestPermission
        if (!gated || launcher == null) return@withContext permission()
        val answered = CompletableDeferred<Unit>()
        pending?.cancel()
        pending = answered
        launcher.launch(PERMISSION)
        answered.await()
        permission()
    }

    /** Returns once the app is back in the foreground: the user went to the settings and came back. */
    override suspend fun openSettings(): LocalNetworkPermission = withContext(Dispatchers.Main.immediate) {
        if (!gated) return@withContext permission()
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", application.packageName, null))
        val host = activity?.get()?.takeUnless { it.isFinishing || it.isDestroyed }
        if (host == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val lifecycle = ProcessLifecycleOwner.get().lifecycle
        suspendCancellableCoroutine { continuation ->
            var left = false
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) left = true
                if (event == Lifecycle.Event.ON_START && left && continuation.isActive) continuation.resume(Unit)
            }
            lifecycle.addObserver(observer)
            continuation.invokeOnCancellation { application.mainExecutor.execute { lifecycle.removeObserver(observer) } }
            try {
                (host ?: application).startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                if (continuation.isActive) continuation.resume(Unit)
            }
        }
        permission()
    }

    private suspend fun resolve(host: String): List<InetAddress> = withContext(Dispatchers.IO) {
        withTimeoutOrNull(RESOLVE_TIMEOUT) {
            runInterruptible {
                try {
                    InetAddress.getAllByName(host).toList()
                } catch (_: UnknownHostException) {
                    emptyList()
                } catch (_: SecurityException) {
                    emptyList()
                }
            }
        }.orEmpty()
    }

    /** An IP literal as an address, without a lookup: `getByName` on a literal only parses it. */
    private fun parseLiteral(host: String): InetAddress? {
        val text = host.removePrefix("[").removeSuffix("]")
        if (text.endsWith(".local", ignoreCase = true) || text.equals("local", ignoreCase = true)) return null
        return try {
            InetAddress.getByName(text)
        } catch (_: UnknownHostException) {
            null
        }
    }

    /**
     * Android gates broadcast interfaces only, not a VPN. A VPN that routes [address] through a subnet route (WireGuard
     * `AllowedIPs = 192.168.10.0/24`, a Tailscale subnet router or its `100.64.0.0/10`) carries it, so it is not local
     * network. A full tunnel's default route proves nothing: VPN apps often let the LAN bypass it.
     */
    private fun carriedByVpn(address: InetAddress): Boolean {
        val connectivity = application.getSystemService(ConnectivityManager::class.java) ?: return false
        return try {
            val network = connectivity.activeNetwork ?: return false
            val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
            if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return false
            val routes = connectivity.getLinkProperties(network)?.routes.orEmpty()
            routes.any { route -> !route.isDefaultRoute && route.destination.prefixLength > 0 && route.matches(address) }
        } catch (_: SecurityException) {
            false
        }
    }

    companion object {
        const val PERMISSION: String = Manifest.permission.ACCESS_LOCAL_NETWORK

        /** API level of Android 17, where local network protection is enforced. */
        const val ANDROID_17: Int = 37

        private const val PREFERENCES = "local_network"
        private const val DENIED_ONCE = "denied_once"
        private val RESOLVE_TIMEOUT = 3.seconds
    }
}

/** Not granted: before any denial the app explains and asks; after one it asks again; after the final one only settings help. */
internal fun localNetworkPermission(rationale: Boolean, deniedBefore: Boolean): LocalNetworkPermission = when {
    rationale -> LocalNetworkPermission.DENIED
    deniedBefore -> LocalNetworkPermission.DENIED_PERMANENTLY
    else -> LocalNetworkPermission.NOT_ASKED
}
