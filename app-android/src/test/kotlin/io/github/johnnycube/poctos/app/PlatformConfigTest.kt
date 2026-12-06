package io.github.johnnycube.poctos.app

import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import io.github.johnnycube.poctos.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/**
 * Pins the platform security configuration as compiled into the app (pock8s security review, findings 17 and 18). These
 * files are easy to loosen in passing, for example by adding a domain-config while debugging a homelab cluster.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class PlatformConfigTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    private data class Tag(val name: String, val attributes: Map<String, String>, val depth: Int)

    private fun tags(xmlRes: Int): List<Tag> {
        val parser = context.resources.getXml(xmlRes)
        val result = mutableListOf<Tag>()
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG) {
                val attributes = (0 until parser.attributeCount).associate { parser.getAttributeName(it) to parser.getAttributeValue(it) }
                result += Tag(parser.name, attributes, parser.depth)
            }
        }
        return result
    }

    private val allDomains = setOf(
        "root", "file", "database", "sharedpref", "external",
        "device_root", "device_file", "device_database", "device_sharedpref",
    )

    @Test
    fun `backups are off`() {
        assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }

    @Test
    fun `network security config allows no cleartext and trusts system CAs only`() {
        val tags = tags(R.xml.network_security_config)
        assertEquals(listOf("network-security-config", "base-config", "trust-anchors", "certificates"), tags.map { it.name })
        assertEquals("false", tags.single { it.name == "base-config" }.attributes["cleartextTrafficPermitted"])
        assertEquals("system", tags.single { it.name == "certificates" }.attributes["src"])
    }

    @Test
    fun `data extraction rules exclude every domain from cloud backup and device transfer`() {
        val tags = tags(R.xml.data_extraction_rules)
        for (section in listOf("cloud-backup", "device-transfer")) {
            val start = tags.indexOfFirst { it.name == section }
            val excluded = tags.drop(start + 1).takeWhile { it.name == "exclude" }.map { it.attributes.getValue("domain") }
            assertEquals(section, allDomains, excluded.toSet())
        }
        assertFalse(tags.any { it.name == "include" })
    }

    @Test
    fun `full backup rules exclude every domain`() {
        val tags = tags(R.xml.backup_rules)
        assertEquals(allDomains, tags.filter { it.name == "exclude" }.map { it.attributes.getValue("domain") }.toSet())
        assertTrue(tags.none { it.name == "include" })
    }
}
