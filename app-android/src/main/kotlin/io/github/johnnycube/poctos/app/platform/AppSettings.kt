package io.github.johnnycube.poctos.app.platform

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Opens the app's page in the system settings, where a permission that Android no longer asks for can still be allowed,
 * and returns once the app is back in the foreground: the user went there and came back. Used for the local network
 * access and the camera.
 */
suspend fun openAppSettings(application: Application, activity: Activity?) = withContext(Dispatchers.Main.immediate) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", application.packageName, null))
    val host = activity?.takeUnless { it.isFinishing || it.isDestroyed }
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
}
