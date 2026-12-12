package io.github.johnnycube.poctos.app.clusters

import android.app.Application
import android.os.Build
import android.content.ClipData
import android.content.ClipboardManager
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.app.clipboard.pasteTalosconfig
import io.github.johnnycube.poctos.domain.model.SecretValue
import io.github.johnnycube.poctos.feature.clusters.SourceResult
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.CharBuffer
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** On the newest Android that the offline Robolectric jars cover (see app-android/build.gradle.kts). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
class TalosconfigSourcesTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val clipboard = application.getSystemService(ClipboardManager::class.java)

    @Test
    fun `a UTF-8 file is read as a secret`() {
        val text = "context: lab\ncontexts:\n  lab:\n    endpoints: [192.168.10.11]\n"
        assertEquals(SourceResult.Text(SecretValue(text)), talosconfigFromBytes(text.toByteArray()))
    }

    @Test
    fun `binary data, malformed UTF-8 and oversized files are refused`() {
        assertEquals(SourceResult.Unreadable, talosconfigFromBytes(byteArrayOf(0x50, 0x4b, 0x03, 0x04, 0x00)))
        assertEquals(SourceResult.Unreadable, talosconfigFromBytes(byteArrayOf(0x61, 0xc3.toByte(), 0x28)))
        assertEquals(SourceResult.Unreadable, talosconfigFromBytes(ByteArray(MAX_BYTES + 1) { 'a'.code.toByte() }))
    }

    /** Whatever the decoding gives, the bytes it was handed are zeroed: a text, a refusal, an oversized file. */
    @Test
    fun `the bytes of a file are zeroed once decoded`() {
        val text = "context: lab\ncontexts:\n  lab:\n    endpoints: [192.168.10.11]\n".toByteArray()
        val binary = byteArrayOf(0x50, 0x4b, 0x03, 0x04, 0x00)
        val malformed = byteArrayOf(0x61, 0xc3.toByte(), 0x28)
        val oversized = ByteArray(MAX_BYTES + 1) { 'a'.code.toByte() }
        listOf(text, binary, malformed, oversized).forEach { bytes ->
            talosconfigFromBytes(bytes)
            assertTrue(bytes.all { it == 0.toByte() }, "bytes of ${bytes.size} left after decoding")
        }
    }

    /**
     * The characters decoded are zeroed whatever the decoding gave, held here as the very buffer. A malformed byte after
     * the key leaves the key in the characters decoded so far (the review's L3: `CharsetDecoder.decode` threw and its
     * buffer was never zeroed).
     */
    @Test
    fun `the characters decoded from a file are zeroed`() {
        val key = "key: LS0tLS1CRUdJTiBQUklWQVRFIEtFWS0tLS0t\n"
        val cases = listOf(
            key.toByteArray() to true,
            key.toByteArray() + byteArrayOf(0xc3.toByte(), 0x28) to false,
            key.toByteArray() + byteArrayOf(0x00) to false,
        )
        cases.forEach { (bytes, text) ->
            val chars = CharBuffer.allocate(bytes.size)
            val result = talosconfigFromBytes(bytes, chars)
            assertEquals(text, result is SourceResult.Text, "result of ${bytes.size} bytes")
            assertTrue(chars.array().all { it == Char(0) }, "the characters of ${bytes.size} bytes kept the key")
        }
    }

    @Test
    fun `pasting reads the clipboard and clears it, because the text holds a private key`() {
        clipboard.setPrimaryClip(ClipData.newPlainText("talosconfig", "context: lab\n"))
        assertEquals(SourceResult.Text(SecretValue("context: lab\n")), pasteTalosconfig(application))
        assertFalse(clipboard.hasPrimaryClip() && clipboard.primaryClip?.getItemAt(0)?.text?.isNotEmpty() == true)
    }

    @Test
    fun `an empty clipboard gives nothing`() {
        clipboard.clearPrimaryClip()
        assertEquals(SourceResult.Nothing, pasteTalosconfig(application))
    }
}
