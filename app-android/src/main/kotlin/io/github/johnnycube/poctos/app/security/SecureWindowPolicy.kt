package io.github.johnnycube.poctos.app.security

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.view.Window
import android.view.WindowManager

/**
 * Window protection for every activity of the app (pock8s security review, finding 15), registered once in the
 * [Application] so a new activity cannot forget it. Setting the flags per activity is how the first version missed
 * every screen but the launcher.
 *
 * - `FLAG_SECURE` blocks screenshots, screen recording, casting to non-secure displays and the recents preview.
 * - On API 31 and newer, overlays of other apps are hidden while a poctos window is shown, so a tapjacking overlay
 *   cannot sit over a confirmation. API 30 has no such switch; there sensitive controls reject obscured touches
 *   through [rejectObscuredTouches].
 *
 * The flags are applied in [onActivityPreCreated], before the activity's `onCreate` sets any content, so not even
 * the first frame can be captured.
 */
class SecureWindowPolicy : Application.ActivityLifecycleCallbacks {
    override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) {
        harden(activity.window)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityStarted(activity: Activity) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivityStopped(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit

    companion object {
        /**
         * Also for windows that are not activities, such as dialogs built on a raw [android.app.Dialog]. Compose
         * dialogs and popups inherit `FLAG_SECURE` from their owner window. Needs the `HIDE_OVERLAY_WINDOWS`
         * permission in the manifest on API 31+; without it the platform throws, which tests catch at once.
         */
        fun harden(window: Window) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                window.setHideOverlayWindows(true)
            }
        }
    }
}
