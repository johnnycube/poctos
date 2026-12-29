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
 * Robolectric 4.18 has no `hasSigningCertificate`: answered here from the signers a test installed the package with, by the rules
 * of `SigningDetails.hasSha256Certificate` in Android 17's source: the one signer or an earlier one of its history, and never one
 * of several signers. Android's own answer needs a device.
 */
@Implements(className = "android.app.ApplicationPackageManager", isInAndroidSdk = false)
class SigningPackageManager : ShadowApplicationPackageManager() {
    @Implementation
    fun hasSigningCertificate(packageName: String, certificate: ByteArray, type: Int): Boolean {
        check(type == PackageManager.CERT_INPUT_SHA256) { "the certificate is given by its SHA-256" }
        asked += certificate.toHexString()
        val info = ApplicationProvider.getApplicationContext<Application>().packageManager
            .getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo!!
        return !info.hasMultipleSigners() && info.signingCertificateHistory.any { it.sha256().contentEquals(certificate) }
    }

    companion object {
        /** Every certificate Android was asked for. */
        val asked = mutableListOf<String>()
    }
}

private fun Signature.sha256(): ByteArray = MessageDigest.getInstance("SHA-256").digest(toByteArray())

/** What leaves poctos for pock8s, and to whom (spec, "Open in pock8s"). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 36], application = Application::class, shadows = [SigningPackageManager::class])
class Pock8sBridgeTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val packages = shadowOf(application.packageManager)
    private val developer = Signature(byteArrayOf(1, 2, 3))
    private val playAndroid16 = Signature(byteArrayOf(6, 6, 6))
    private val play = Signature(byteArrayOf(4, 5, 6))
    private val playPqc = Signature(byteArrayOf(7, 8, 9))
    private val stranger = Signature(byteArrayOf(9, 9, 9))
    private val signers = listOf(developer, playAndroid16, play, playPqc).map { it.sha256() }
    private val pock8s = AndroidPock8sApp(application, Dispatchers.Unconfined, signers)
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
        /** Signers at once, in the place of the one. */
        together: List<Signature> = listOf(signature),
        /** Earlier signers, each of which handed over to the next, the last to [signature]. */
        earlier: List<Signature> = emptyList(),
    ) {
        packages.installPackage(
            PackageInfo().apply {
                packageName = name
                applicationInfo = ApplicationInfo().apply {
                    packageName = name
                    flags = ApplicationInfo.FLAG_INSTALLED
                    debuggable(this, debug)
                }
                signingInfo = Shadow.newInstanceOf(SigningInfo::class.java).also {
                    shadowOf(it).setSignatures(together.toTypedArray())
                    if (earlier.isNotEmpty()) shadowOf(it).setPastSigningCertificates((earlier + signature).toTypedArray())
                }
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
        signers,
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

    /** From GitHub, and from Google Play: on Android 16 and older, on Android 17, and where the post-quantum certificate alone counts. */
    @Test
    fun `each certificate of pock8s is enough`() = runTest {
        for (signature in listOf(developer, playAndroid16, play, playPqc)) {
            install(signature = signature)
            assertEquals(Pock8sState.READY, pock8s.open(server))
            assertArrayEquals(
                arrayOf("https://k8s.example:6443"),
                sent()!!.getStringArrayExtra("io.github.johnnycube.pock8s.extra.SERVERS"),
            )
            packages.removePackage(AndroidPock8sApp.PACKAGE)
        }
    }

    /** Android 16 and older show one signer of a pock8s from Google Play, which is neither of the two that the Play Console shows. */
    @Test
    fun `pock8s from Google Play is accepted on Android 16 and older, and an unknown signer is not`() = runTest {
        install(signature = playAndroid16)
        assertEquals(Pock8sState.READY, pock8s.open(server))
        assertArrayEquals(arrayOf("https://k8s.example:6443"), sent()!!.getStringArrayExtra("io.github.johnnycube.pock8s.extra.SERVERS"))
        packages.removePackage(AndroidPock8sApp.PACKAGE)
        install(signature = stranger)
        assertEquals(Pock8sState.FOREIGN_SIGNER, pock8s.open(server))
        assertNull(sent())
    }

    /** As Android 17 reads a signature by both keys of Google Play: the classical one first, then the post-quantum one. */
    @Test
    fun `an earlier signer that handed over counts`() = runTest {
        install(signature = playPqc, earlier = listOf(play))
        assertEquals(Pock8sState.READY, pock8s.state())
        packages.removePackage(AndroidPock8sApp.PACKAGE)
        install(signature = Signature(byteArrayOf(5, 5, 5)), earlier = listOf(developer))
        assertEquals("a new key that the release key vouches for", Pock8sState.READY, pock8s.state())
        packages.removePackage(AndroidPock8sApp.PACKAGE)
        install(signature = stranger, earlier = listOf(Signature(byteArrayOf(8, 8, 8))))
        assertEquals(Pock8sState.FOREIGN_SIGNER, pock8s.state())
    }

    @Test
    fun `several signers at once are never pock8s`() = runTest {
        for (together in listOf(listOf(developer, stranger), listOf(stranger, play), listOf(developer, play), listOf(play, playPqc))) {
            install(together = together)
            assertEquals(Pock8sState.FOREIGN_SIGNER, pock8s.open(server))
            assertNull(sent())
            packages.removePackage(AndroidPock8sApp.PACKAGE)
        }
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
        val slow = AndroidPock8sApp(application, device, signers)
        val tap = launch(Dispatchers.Unconfined) { assertNull(OpenInPock8s(slow, sessions)(server)) }
        sessions.disposeAll()
        runCurrent()
        tap.join()
        assertNull(sent())
    }

    /** GitHub's, and the three that Google signs pock8s with. A typo here would refuse the real pock8s. */
    @Test
    fun `the app asks for the four certificates of pock8s and no other`() = runTest {
        install(signature = stranger)
        SigningPackageManager.asked.clear()
        assertEquals(Pock8sState.FOREIGN_SIGNER, AndroidPock8sApp(application, Dispatchers.Unconfined).state())
        assertEquals(
            listOf(
                "EA:CA:20:7A:7A:F7:B7:1D:02:79:74:80:7C:2C:44:AC:34:63:B6:6C:8B:4D:6F:98:3B:1B:14:D5:33:60:05:E7",
                "3E:25:CD:34:B0:66:FF:14:8F:B8:95:16:DD:DA:E1:C0:11:53:F9:BD:6B:91:35:D5:48:5B:11:FE:89:C5:F3:43",
                "C4:D7:0B:AB:A3:11:50:F8:91:62:96:85:A2:DF:E7:3C:61:7E:DE:61:1F:0B:1D:DE:68:17:83:3B:1F:E5:7F:43",
                "B6:7F:93:DC:BA:32:04:97:45:E6:C4:D4:CB:A0:F8:6B:80:A3:B9:57:77:2C:3D:ED:ED:C7:AA:FD:24:5D:80:12",
            ),
            SigningPackageManager.asked.map { it.uppercase().chunked(2).joinToString(":") },
        )
    }
}
