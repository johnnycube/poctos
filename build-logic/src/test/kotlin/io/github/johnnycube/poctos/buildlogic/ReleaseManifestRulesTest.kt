package io.github.johnnycube.poctos.buildlogic

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReleaseManifestRulesTest {
    private val launcher = "io.github.johnnycube.poctos.app.MainActivity"

    private val pock8s = "io.github.johnnycube.pock8s"

    private fun manifest(application: String, components: String, before: String = "") = """
        <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="io.github.johnnycube.poctos">
            $before
            <application $application>
                $components
            </application>
        </manifest>
    """.trimIndent()

    private fun violations(xml: String) = ReleaseManifestRules.violations(
        xml,
        setOf(launcher),
        setOf("android.permission.DUMP"),
        setOf(pock8s),
    )

    @Test
    fun `the hardened launcher passes`() {
        val xml = manifest(
            "",
            """
            <activity android:name=".app.MainActivity" android:exported="true" android:taskAffinity="" />
            <activity android:name="androidx.SomeInternalActivity" android:exported="false" />
            <receiver android:name="androidx.profileinstaller.ProfileInstallReceiver" android:exported="true"
                android:permission="android.permission.DUMP" />
            """,
        )
        assertEquals(emptyList(), violations(xml))
    }

    @Test
    fun `a debuggable release fails`() {
        val xml = manifest("""android:debuggable="true"""", "")
        assertEquals(listOf("The release manifest is debuggable."), violations(xml))
    }

    @Test
    fun `an exported activity without an empty task affinity fails`() {
        val xml = manifest("", """<activity android:name="$launcher" android:exported="true" />""")
        assertEquals(1, violations(xml).size)
        assertTrue(violations(xml).single().contains("taskAffinity"))
    }

    @Test
    fun `an exported component that is not on the allow-list fails`() {
        val xml = manifest(
            "",
            """
            <service android:name="com.example.Leaky" android:exported="true" />
            <provider android:name="com.example.Guarded" android:exported="true" android:permission="com.example.NORMAL" />
            """,
        )
        assertEquals(2, violations(xml).size)
    }

    @Test
    fun `only pock8s may be seen`() {
        assertEquals(emptyList(), violations(manifest("", "", """<queries><package android:name="$pock8s" /></queries>""")))
        val more = """
            <uses-permission android:name="android.permission.QUERY_ALL_PACKAGES" />
            <queries>
                <package android:name="$pock8s" />
                <package android:name="com.example.other" />
                <intent><action android:name="android.intent.action.VIEW" /></intent>
                <provider android:authorities="com.example" />
            </queries>
            <queries><package android:name="com.example.merged" /></queries>
        """
        val found = violations(manifest("", "", more))
        assertEquals(5, found.size, "$found")
        listOf("com.example.other", "<intent>", "<provider>", "com.example.merged", "QUERY_ALL_PACKAGES").forEach { name ->
            assertTrue(found.any { name in it }, "$name in $found")
        }
    }
}
