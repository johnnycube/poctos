package io.github.johnnycube.poctos.app.clusters

import android.app.Application
import android.os.Build
import android.content.ClipData
import android.content.ClipboardManager
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.domain.model.SecretValue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse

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

    @Test
    fun `pasting reads the clipboard and clears it, because the text holds a private key`() {
        clipboard.setPrimaryClip(ClipData.newPlainText("talosconfig", "context: lab\n"))
        assertEquals(SourceResult.Text(SecretValue("context: lab\n")), TalosconfigSources(application).pasteClipboard())
        assertFalse(clipboard.hasPrimaryClip() && clipboard.primaryClip?.getItemAt(0)?.text?.isNotEmpty() == true)
    }

    @Test
    fun `an empty clipboard gives nothing`() {
        clipboard.clearPrimaryClip()
        assertEquals(SourceResult.Nothing, TalosconfigSources(application).pasteClipboard())
    }
}
