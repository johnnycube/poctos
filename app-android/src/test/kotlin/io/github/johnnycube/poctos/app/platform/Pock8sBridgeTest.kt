package io.github.johnnycube.poctos.app.platform

import android.app.Application
import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.content.pm.SigningInfo
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.domain.model.KubernetesServer
import io.github.johnnycube.poctos.domain.model.Pock8sState
import io.github.johnnycube.poctos.domain.testing.FakeClusterSessions
import io.github.johnnycube.poctos.domain.usecase.bridge.OpenInPock8s
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowApplicationPackageManager
import java.security.MessageDigest

/**
 * Robolectric 4.18 has no `hasSigningCertificate`: answered here from the signer a test installed the package with. Android's
 * own answer is for the walk on a device.
 */
@Implements(className = "android.app.ApplicationPackageManager", isInAndroidSdk = false)
class SigningPackageManager : ShadowApplicationPackageManager() {
    @Implementation
    fun hasSigningCertificate(packageName: String, certificate: ByteArray, type: Int): Boolean {
        check(type == PackageManager.CERT_INPUT_SHA256) { "the certificate is given by its SHA-256" }
        val info = ApplicationProvider.getApplicationContext<Application>().packageManager
            .getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        return info.signingInfo!!.apkContentsSigners.any {
            MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).contentEquals(certificate)
        }
    }
}

/** What leaves poctos for pock8s, and to whom (P2-8; spec, "Open in pock8s"). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 36], application = Application::class, shadows = [SigningPackageManager::class])
class Pock8sBridgeTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val packages = shadowOf(application.packageManager)
    private val developer = Signature(byteArrayOf(1, 2, 3))
    private val stranger = Signature(byteArrayOf(9, 9, 9))
    private val pock8s = AndroidPock8sApp(
        application,
        Dispatchers.Unconfined,
        signer = MessageDigest.getInstance("SHA-256").digest(developer.toByteArray()),
    )
    private val server = KubernetesServer.of("k8s.example", 6443)!!

    init {
        // A release poctos, unless a test says otherwise.
        debuggable(application.applicationInfo, false)
    }

    private fun debuggable(info: ApplicationInfo, on: Boolean) {
        info.flags = if (on) info.flags or ApplicationInfo.FLAG_DEBUGGABLE else info.flags and ApplicationInfo.FLAG_DEBUGGABLE.inv()
    }

    private fun install(
        signature: Signature = developer,
        entry: Boolean = true,
        exported: Boolean = true,
        debug: Boolean = false,
        name: String = AndroidPock8sApp.PACKAGE,
    ) {
        packages.installPackage(
            PackageInfo().apply {
                packageName = name
                applicationInfo = ApplicationInfo().apply {
                    packageName = name
                    flags = ApplicationInfo.FLAG_INSTALLED
                    debuggable(this, debug)
                }
                signingInfo = Shadow.newInstanceOf(SigningInfo::class.java).also { shadowOf(it).setSignatures(arrayOf(signature)) }
            },
        )
        activity(name, "MainActivity", true, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        if (entry) {
            activity(
                name,
                "OpenClusterActivity",
                exported,
                IntentFilter("io.github.johnnycube.pock8s.action.OPEN_CLUSTER").apply { addCategory(Intent.CATEGORY_DEFAULT) },
            )
        }
    }

    private fun activity(name: String, activity: String, exported: Boolean, filter: IntentFilter) {
        val component = ComponentName(name, "$name.$activity")
        packages.addOrUpdateActivity(
            ActivityInfo().apply {
                packageName = name
                this.name = component.className
                this.exported = exported
                applicationInfo = application.packageManager.getApplicationInfo(name, 0)
            },
        )
        packages.addIntentFilterForActivity(component, filter)
    }

    private fun sent(): Intent? = shadowOf(application).nextStartedActivity

    /** An Android that refuses the start: an entry behind a permission, or a package replaced between the look and the send. */
    private fun refusing(meanwhile: () -> Unit = {}) = AndroidPock8sApp(
        object : ContextWrapper(application) {
            override fun startActivity(intent: Intent) {
                meanwhile()
                throw SecurityException("Permission Denial: starting Intent")
            }
        },
        Dispatchers.Unconfined,
        signer = MessageDigest.getInstance("SHA-256").digest(developer.toByteArray()),
    )

    @Test
    fun `a refused start says what the device has now and crashes nothing`() = runTest {
        install()
        assertEquals(Pock8sState.NOT_INSTALLED, refusing().open(server))
        assertEquals(Pock8sState.FOREIGN_SIGNER, refusing { install(stranger) }.open(server))
    }

    @Test
    fun `the intent names pock8s and carries the address and nothing else`() = runTest {
        install()
        assertEquals(Pock8sState.READY, pock8s.state())
        assertNull("looking sends nothing", sent())
        assertEquals(Pock8sState.READY, pock8s.open(server))
        val intent = sent()!!
        assertEquals("io.github.johnnycube.pock8s", intent.`package`)
        assertEquals("io.github.johnnycube.pock8s.action.OPEN_CLUSTER", intent.action)
        assertEquals(setOf("io.github.johnnycube.pock8s.extra.SERVERS"), intent.extras!!.keySet())
        assertArrayEquals(arrayOf("https://k8s.example:6443"), intent.getStringArrayExtra("io.github.johnnycube.pock8s.extra.SERVERS"))
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags)
        assertNull(intent.data)
        assertNull(intent.clipData)
        assertNull(intent.type)
        assertNull(intent.categories)
        assertNull(intent.identifier)
        assertNull("one intent", sent())
    }

    @Test
    fun `without an address pock8s is opened and told nothing`() = runTest {
        install()
        assertEquals(Pock8sState.READY, pock8s.open(null))
        val intent = sent()!!
        assertEquals("io.github.johnnycube.pock8s.action.OPEN_CLUSTER", intent.action)
        assertNull(intent.extras)
    }

    @Test
    fun `a missing pock8s is not installed, and nothing is sent`() = runTest {
        install(name = "io.github.johnnycube.pock8s.other")
        assertEquals(Pock8sState.NOT_INSTALLED, pock8s.state())
        assertEquals(Pock8sState.NOT_INSTALLED, pock8s.open(server))
        assertNull(sent())
    }

    @Test
    fun `an app signed by someone else gets nothing and is not opened`() = runTest {
        install(signature = stranger)
        assertEquals(Pock8sState.FOREIGN_SIGNER, pock8s.state())
        assertEquals(Pock8sState.FOREIGN_SIGNER, pock8s.open(server))
        assertEquals(Pock8sState.FOREIGN_SIGNER, pock8s.open(null))
        assertNull(sent())
    }

    /** What was true when the list loaded does not count at the tap. */
    @Test
    fun `the signer is checked again before the send`() = runTest {
        install()
        assertEquals(Pock8sState.READY, pock8s.state())
        packages.removePackage(AndroidPock8sApp.PACKAGE)
        install(signature = stranger)
        assertEquals(Pock8sState.FOREIGN_SIGNER, pock8s.open(server))
        assertNull(sent())
    }

    @Test
    fun `the debug key counts only between two debuggable apps`() = runTest {
        install(signature = stranger, debug = true)
        assertEquals("a release poctos", Pock8sState.FOREIGN_SIGNER, pock8s.state())
        debuggable(application.applicationInfo, true)
        assertEquals(Pock8sState.READY, pock8s.state())
        packages.removePackage(AndroidPock8sApp.PACKAGE)
        install(signature = stranger, debug = false)
        assertEquals("an app that is not debuggable", Pock8sState.FOREIGN_SIGNER, pock8s.state())
    }

    /** Every pock8s released so far: it is opened as from the launcher, and the address stays here. */
    @Test
    fun `a pock8s without the entry is opened and told nothing`() = runTest {
        install(entry = false)
        assertEquals(Pock8sState.WITHOUT_ENTRY, pock8s.state())
        assertEquals(Pock8sState.WITHOUT_ENTRY, pock8s.open(server))
        val intent = sent()!!
        assertEquals(Intent.ACTION_MAIN, intent.action)
        assertEquals("io.github.johnnycube.pock8s", intent.component!!.packageName)
        assertNull(intent.extras)
    }

    @Test
    fun `an entry that is not exported is none`() = runTest {
        install(exported = false)
        assertEquals(Pock8sState.WITHOUT_ENTRY, pock8s.state())
    }

    @Test
    fun `a lock between the check and the send stops the send`() = runTest {
        install()
        val sessions = FakeClusterSessions()
        val device = StandardTestDispatcher(testScheduler)
        val slow = AndroidPock8sApp(application, device, MessageDigest.getInstance("SHA-256").digest(developer.toByteArray()))
        val tap = launch(Dispatchers.Unconfined) { assertNull(OpenInPock8s(slow, sessions)(server)) }
        sessions.disposeAll()
        runCurrent()
        tap.join()
        assertNull(sent())
    }

    /** pock8s's docs/RELEASING.md and its install page. A typo here would refuse the real pock8s. */
    @Test
    fun `the signer is the one pock8s publishes`() {
        assertEquals(
            "EA:CA:20:7A:7A:F7:B7:1D:02:79:74:80:7C:2C:44:AC:34:63:B6:6C:8B:4D:6F:98:3B:1B:14:D5:33:60:05:E7",
            AndroidPock8sApp.RELEASE_SIGNER.uppercase().chunked(2).joinToString(":"),
        )
    }
}
