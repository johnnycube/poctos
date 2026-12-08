package io.github.johnnycube.poctos.app.platform

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.domain.usecase.licence.ReadLicenceFile
import io.github.johnnycube.poctos.feature.shell.licences.LicenceCatalogue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The licence texts that the build packages (P2-19, P2-20) are reachable through the app's own reader, from the merged
 * assets of this build: every file of both licence folders, byte for byte, and every text that the index names. The
 * release APK itself is checked by `verifyReleaseLicences`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AssetLicenceTextsTest {
    private val source = AssetLicenceTexts(ApplicationProvider.getApplicationContext<Application>().assets, Dispatchers.IO)
    private val folders = listOf(File("../ui-kit/licenses"), File("../app-android/licenses"))
    private val files = folders.flatMap { it.listFiles { file -> file.isFile }.orEmpty().toList() }

    @Test
    fun `every bundled licence file is reachable and unchanged`() = runTest {
        assertTrue("No licence files found from ${File(".").absolutePath}", files.size >= 19)
        files.forEach { file ->
            val read = source.read(file.name)
            assertNotNull("${file.name} is not in the assets", read)
            assertArrayEquals(file.name, file.readBytes(), read!!.toByteArray())
        }
    }

    @Test
    fun `every text that the index names is reachable`() = runTest {
        val catalogue = LicenceCatalogue(ReadLicenceFile(source))
        val entries = catalogue.entries()
        assertNotNull("index.json does not read or parse", entries)
        assertTrue(entries!!.any { it.id == "bouncycastle" } && entries.any { it.id == "wire" } && entries.any { it.id == "talos-protos" })
        entries.forEach { entry -> catalogue.bodies(entry).forEach { assertNotNull("${entry.id}: ${it.file}", it.text) } }
    }

    @Test
    fun `a name that is not a plain file name or not there is null`() = runTest {
        assertNull(source.read("../AndroidManifest.xml"))
        assertNull(source.read("licenses/Apache-2.0.txt"))
        assertNull(source.read("Missing.txt"))
        assertNull(source.read(".hidden"))
        assertEquals("MIT License", source.read("BouncyCastle-MIT.txt")!!.take(11))
    }
}
