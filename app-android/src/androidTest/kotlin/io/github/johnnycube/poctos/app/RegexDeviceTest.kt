package io.github.johnnycube.poctos.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.johnnycube.poctos.domain.model.ReportedServer
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The app's regexes on the device's engine, as pock8s's device walk D1 asked for. `java.util.regex` on Android is ICU's
 * engine, which refuses patterns the JDK takes: in pock8s a bare `}` in `SecretSealing`'s placeholder pattern failed that
 * object's class initialisation, so Apply YAML crashed at the first paste, keystroke or opened file, while every JVM test
 * passed. The JVM's `AndroidRegexArchitectureTest` walks every regex literal by ICU's rules; this test runs poctos's on
 * the real engine, and loads the objects that hold them on the way from an imported talosconfig to its machines, so the
 * next device run fails loudly instead of the app.
 *
 * Needs no PIN, no unlock and no cluster: `./gradlew :app-android:connectedDebugAndroidTest`.
 */
@RunWith(AndroidJUnit4::class)
class RegexDeviceTest {
    private val loader = javaClass.classLoader

    @Test
    fun everyPatternTheAppShipsCompiles() {
        val refused = PATTERNS.mapNotNull { pattern ->
            runCatching { Regex(pattern) }.exceptionOrNull()?.let { "$pattern: ${it::class.simpleName} ${it.message}" }
        }
        assertEquals(emptyList(), refused)
    }

    /**
     * The objects that hold a regex load: their regexes are compiled when the class is initialised. The first connection
     * after an import checks the node's certificate (talos-kmp's `TalosTls`), reads each member's name and the cluster's
     * endpoint (`TalosSessions`, `KubernetesSpecs`); a write reads the CA (`TicketCheck`) and logs its failure
     * (`SendMachineWrite`); Home compares versions (`VersionSkew`); the licence page reads its texts (`LicenceBlocks`).
     */
    @Test
    fun theObjectsThatHoldARegexLoad() {
        REGEX_HOLDERS.forEach { name -> Class.forName(name, true, loader) }
    }

    /** A member's name and the cluster's endpoint, read from the specs the machine returns, through their patterns. */
    @Test
    fun aMembersNameAndTheClustersEndpointAreRead() {
        assertEquals("node-1.lab.example", call(TALOS_SESSIONS, "nameOf", "hostname: node-1\ndomainname: lab.example\n"))
        assertEquals(
            ReportedServer("10.5.0.2", 6443),
            call(KUBERNETES_SPECS, "firstEndpointOf", "endpoints:\n  - host: 10.5.0.2\n    port: 6443\n  - host: localhost\n"),
        )
    }

    /** The CA of a write's ticket, read block by block from the PEM. */
    @Test
    fun aCaPemIsRead() {
        assertNotNull(call(TICKET_CHECK, "trustOf", CA_PEM), "the certificate block was found")
    }

    /** The log's filter: the user's text through `Regex.escape`, braces and brackets included, matches as on the JDK. */
    @Test
    fun theLogFilterMatchesItsTextAsOnTheJdk() {
        val filter = Regex(Regex.escape("a}b] {2} (c"), RegexOption.IGNORE_CASE)
        assertTrue(filter.containsMatchIn("x A}B] {2} (C y"))
        assertTrue(!filter.containsMatchIn("x ab  c y"))
    }

    /** A top-level function of the data layer, internal to its module, so it is reached by name. */
    private fun call(facade: String, name: String, argument: String): Any? {
        val method = Class.forName(facade, true, loader).methods.single { it.name == name || it.name.startsWith("$name$") }
        return method.invoke(null, argument)
    }

    private companion object {
        const val TALOS_SESSIONS = "io.github.johnnycube.poctos.data.talos.TalosSessionsKt"
        const val KUBERNETES_SPECS = "io.github.johnnycube.poctos.data.talos.KubernetesSpecsKt"
        const val TICKET_CHECK = "io.github.johnnycube.poctos.data.talos.writes.TicketCheckKt"

        val REGEX_HOLDERS = listOf(
            "io.github.johnnycube.taloskmp.client.TalosTls",
            TALOS_SESSIONS,
            KUBERNETES_SPECS,
            TICKET_CHECK,
            "io.github.johnnycube.poctos.domain.usecase.write.SendMachineWrite",
            "io.github.johnnycube.poctos.domain.status.VersionSkew",
            "io.github.johnnycube.poctos.feature.shell.licences.LicenceBlocks",
        )

        const val CA_PEM = "-----BEGIN CERTIFICATE-----\nRkFLRS1kZXZpY2UtY2E=\n-----END CERTIFICATE-----\n"

        /** Every pattern of the code the app ships, as `AndroidRegexArchitectureTest` finds it; that test keeps it equal. */
        val PATTERNS = listOf(
            "(?<=[a-z0-9])(?=[A-Z])",
            "-----BEGIN (?:X509 )?CERTIFICATE-----([A-Za-z0-9+/=\\s]*)-----END (?:X509 )?CERTIFICATE-----",
            "[^.?!:;)\"'\\s] {2,}\\S",
            "\\Qx\\E",
            "\\d+|\\D+",
            "^( *)- (.+)\$",
            "^([A-Za-z]+):[ \\t]*(.*?)[ \\t]*\$",
        )
    }
}
