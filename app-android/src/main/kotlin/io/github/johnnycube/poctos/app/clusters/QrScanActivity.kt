package io.github.johnnycube.poctos.app.clusters

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.PowerManager
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.annotation.VisibleForTesting
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import io.github.johnnycube.poctos.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds

/**
 * The import's side of the scanner, which the application hands it ([io.github.johnnycube.poctos.app.PoctosApplication]
 * passes it on to [TalosconfigSources]). The same interface as pock8s's.
 */
interface QrScanHost {
    /**
     * The scan's lifetime: true from the moment the import starts the scanner until its result came back, the scan was
     * cancelled or the app locked. The scanner runs only while it holds and ends when it falls. A lock makes it fall one
     * or two main-thread messages later, not in the same instant; [deliverScan]'s own check of the lock and the scanner's
     * end in `onStop` (the screen off, Home) cover that window.
     */
    val scanWanted: StateFlow<Boolean>

    /** The first code the scanner decoded, on the main thread. Kept only while a scan waits and the app is unlocked. */
    fun deliverScan(decoded: QrDecoded)
}

/**
 * Scans one QR code that holds a talosconfig. Not exported; only the import starts it, after the camera
 * was allowed ([TalosconfigSources.scanQr] asks, over the import screen, so the dialog stands beside the sentence that
 * the camera is used only for this scan).
 *
 * The same design as pock8s's scanner:
 * - Analysis at 1920x1080 ([analysisResolution]). CameraX's default of 640x480 leaves about 2.5 pixels per module for
 *   the version 30 to 32 code of one read-only context, too few to read reliably.
 * - It ends in [onStop], and in [onPause] while the screen is off. Leaving the app or turning the screen off closes the
 *   camera and the scan, so the scanner never stays on top of an app that locks; only a configuration change keeps it.
 * - It releases the camera the moment it ends ([releaseCamera]), not when Android stops or destroys the activity:
 *   Android pauses an activity at the power key at once but may stop a finishing one seconds later while the display
 *   sleeps, and CameraX by itself lets go of the camera only at the stop (the minified check before 0.5.0 saw poctos
 *   still listed as a camera client about 4 seconds after the power key, in one sample).
 * - It opens only while the import waits for it and the app is unlocked ([QrScanHost.scanWanted]), and ends when that
 *   turns false, so it never shows a camera over a locked app or after process death, when no import waits.
 * - It says how to leave: **Close**, as Back does, gives the import a cancel. After [NOT_READ_AFTER] without a code the line at
 *   the top says what helps.
 * - Each frame's copy, its enlarged centre, and the byte copies ZXing hands back, are zeroed after its decode
 *   ([QrFrameDecoder]).
 * - One frame at a time: CameraX hands over the next one, the latest, only after [analyse] closed the one before, so a
 *   slow phone skips frames and queues none. The end of the scan does not wait for the frame in work.
 *
 * Frames are decoded on the device with ZXing: no `ImageCapture`, no `VideoCapture`, no file, no bitmap, no log. The
 * first decoded result goes to the app-scoped [TalosconfigSources] in memory, never into the result intent, so it
 * cannot reach another app or the saved instance state; it is kept only while the app is unlocked. The window is
 * `FLAG_SECURE`, set here before anything is drawn as well as by `SecureWindowPolicy` for every window of the app: it
 * shows a credential, and the flag also blanks its preview in the recents.
 */
class QrScanActivity : ComponentActivity() {
    private val done = AtomicBoolean(false)
    private lateinit var analysis: ExecutorService

    /** Internal for the test that a scan which ended begins no second pass. */
    @VisibleForTesting
    internal val decoder = QrFrameDecoder()

    /**
     * Lets go of the camera now: the provider's unbind once the use cases were handed to it, nothing before. Called on
     * the main thread when the scanner ends, once. The tests see it on their provider ([cameraProvider]).
     */
    private var releaseCamera: () -> Unit = {}

    override fun onCreate(savedInstanceState: Bundle?) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onCreate(savedInstanceState)
        analysis = Executors.newSingleThreadExecutor()
        val host = application as? QrScanHost
        when {
            // No import waits: the app locked, or Android restored the scanner after the process died.
            host == null || !host.scanWanted.value -> finishWith(RESULT_CANCELED)
            !packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) -> finishWith(RESULT_NO_CAMERA)
            // The import asks before it starts the scanner; the permission can still be revoked in between.
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED ->
                finishWith(RESULT_CAMERA_DENIED)
            else -> {
                startCamera()
                // The app locked or the import stopped waiting: no camera over the lock screen.
                lifecycleScope.launch {
                    host.scanWanted.first { !it }
                    if (done.compareAndSet(false, true)) finishWith(RESULT_CANCELED)
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        // The screen went off: Android pauses at once and may stop only later. A rotation pauses too, with the screen on.
        val screenOff = getSystemService(PowerManager::class.java)?.isInteractive == false
        if (screenOff && !isChangingConfigurations && done.compareAndSet(false, true)) finishWith(RESULT_CANCELED)
    }

    override fun onStop() {
        super.onStop()
        // The app went away or the screen went off: no camera and no scan behind it. A decode that won the race has
        // already been posted; the import keeps it only while unlocked.
        if (!isChangingConfigurations && done.compareAndSet(false, true)) finishWith(RESULT_CANCELED)
    }

    override fun onDestroy() {
        analysis.shutdown()
        super.onDestroy()
    }

    private fun startCamera() {
        val preview = PreviewView(this)
        val hint = TextView(this).apply {
            setText(R.string.qr_scan_hint)
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(HINT_BACKGROUND)
            // It changes once, when no code was read: a screen reader says the new line then.
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val close = Button(this).apply {
            setText(R.string.qr_scan_close)
            isAllCaps = false
            minimumHeight = (CLOSE_HEIGHT_DP * resources.displayMetrics.density).roundToInt()
            // The theme's button shows no sign that a keyboard is on it.
            foreground = context.getDrawable(R.drawable.qr_scan_close_ring)
            setOnClickListener { if (done.compareAndSet(false, true)) finishWith(RESULT_CANCELED) }
        }
        // From Android 15 on the window is edge to edge: keep the hint clear of the status bar and the camera cutout.
        ViewCompat.setOnApplyWindowInsetsListener(hint) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left + PADDING, bars.top + PADDING, bars.right + PADDING, PADDING)
            insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(close) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.layoutParams = (view.layoutParams as FrameLayout.LayoutParams).apply { bottomMargin = bars.bottom + PADDING }
            insets
        }
        setContentView(
            FrameLayout(this).apply {
                addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                addView(hint, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(close, closeParams())
            },
        )
        lifecycleScope.launch {
            delay(NOT_READ_AFTER)
            hint.setText(R.string.qr_scan_not_read)
        }
        cameraProvider(this) provided@{ ready ->
            val camera = try {
                ready()
            } catch (_: Exception) {
                // A provider that fails after the scan ended (a cancel, the lock) must not overwrite that result.
                if (done.compareAndSet(false, true)) finishWith(RESULT_NO_CAMERA)
                return@provided
            }
            if (done.get() || isFinishing) return@provided
            val selector = analysisResolution()
            val previewUse = Preview.Builder().setResolutionSelector(selector).build().also { it.surfaceProvider = preview.surfaceProvider }
            val analysisUse = ImageAnalysis.Builder()
                .setResolutionSelector(selector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { it.setAnalyzer(analysis, ::analyse) }
            releaseCamera = camera::unbindAll
            try {
                camera.unbindAll()
                camera.bind(this, CameraSelector.DEFAULT_BACK_CAMERA, previewUse, analysisUse)
            } catch (_: IllegalArgumentException) {
                finishWith(RESULT_NO_CAMERA)
            } catch (_: IllegalStateException) {
                finishWith(RESULT_NO_CAMERA)
            }
        }
    }

    /** Below the code, where a thumb reaches it. */
    private fun closeParams() = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
    ).apply { bottomMargin = PADDING }

    /** The analyser of each frame, on the analysis thread. The tests hand it frames, as Robolectric has no camera. */
    @VisibleForTesting
    internal fun analyse(image: ImageProxy) {
        image.use {
            if (done.get()) return
            val plane = it.planes.firstOrNull() ?: return
            val decoded = decoder.decode(plane.buffer, plane.rowStride, it.width, it.height, done::get) ?: return
            if (done.compareAndSet(false, true)) {
                runOnUiThread {
                    // The host keeps it only if the app is still unlocked now, on the main thread where the lock flips.
                    (application as? QrScanHost)?.deliverScan(decoded)
                    finishWith(RESULT_OK)
                }
            }
        }
    }

    private fun finishWith(code: Int) {
        // Ends analysis, and keeps onStop from overwriting the result.
        done.set(true)
        releaseCamera()
        releaseCamera = {}
        setResult(code)
        finish()
    }

    companion object {
        const val RESULT_CAMERA_DENIED = RESULT_FIRST_USER + 1
        const val RESULT_NO_CAMERA = RESULT_FIRST_USER + 2

        /**
         * Where the scanner gets its camera: CameraX's process provider, handed over on the main thread once it is ready
         * (`ready` gives it, or throws the provider's failure). The tests hand it a camera of their own, to see each bind
         * and unbind, as Robolectric has no camera. CameraX's `LifecycleCameraProvider` would be the natural seam, but
         * `ProcessCameraProvider` 1.7.0 does not implement it.
         */
        @VisibleForTesting
        internal var cameraProvider: (Context, (ready: () -> ScanCamera) -> Unit) -> Unit = { context, onReady ->
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({ onReady { ProcessScanCamera(future.get()) } }, ContextCompat.getMainExecutor(context))
        }

        /** The analysis size asked for: about 6 pixels per module for a version 30 code that fills 80 % of the short side. */
        val ANALYSIS_SIZE = Size(1920, 1080)

        /**
         * 1920x1080 in 16:9, else the closest larger size, else the closest smaller one: a phone without that size still
         * scans, at the best size it has. The preview uses the same, so both show the same part of the sensor.
         */
        fun analysisResolution(): ResolutionSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_16_9, AspectRatioStrategy.FALLBACK_RULE_AUTO))
            .setResolutionStrategy(ResolutionStrategy(ANALYSIS_SIZE, ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
            .build()

        /** Long enough to hold the phone still and come closer; after that the size of the code is the likely reason. */
        @VisibleForTesting
        internal val NOT_READ_AFTER = 15.seconds

        private const val CLOSE_HEIGHT_DP = 48
        private const val PADDING = 48
        private const val HINT_BACKGROUND = 0x99000000.toInt()
    }
}

/** What the scanner needs of CameraX's provider: bind its use cases to the scanner's lifecycle, and let go of the camera. */
internal interface ScanCamera {
    fun bind(owner: LifecycleOwner, selector: CameraSelector, vararg useCases: UseCase)

    fun unbindAll()
}

/** CameraX's process provider, as the scanner uses it. */
private class ProcessScanCamera(private val provider: ProcessCameraProvider) : ScanCamera {
    override fun bind(owner: LifecycleOwner, selector: CameraSelector, vararg useCases: UseCase) {
        provider.bindToLifecycle(owner, selector, *useCases)
    }

    override fun unbindAll() = provider.unbindAll()
}
