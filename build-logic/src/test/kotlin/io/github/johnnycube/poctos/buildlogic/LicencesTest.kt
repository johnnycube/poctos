package io.github.johnnycube.poctos.buildlogic

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class LicencesTest {
    private val entries = listOf(
        LicenceIndex.Entry("bouncycastle", "libraries", emptyList(), listOf("org.bouncycastle:*"), licence = "MIT License"),
        LicenceIndex.Entry(
            "okhttp",
            "libraries",
            emptyList(),
            listOf("com.squareup.okhttp3:*"),
            licence = "Apache License 2.0; List: Mozilla Public License 2.0",
        ),
    )

    @Test
    fun `a library under the licence of its entry passes`() {
        val poms =
            mapOf("org.bouncycastle:bcprov" to listOf("Bouncy Castle Licence"), "com.squareup.okhttp3:okhttp" to listOf("Apache-2.0"))
        assertEquals(emptyList(), LicenceIndex.licenceProblems(entries, poms))
    }

    @Test
    fun `a licence that poctos does not allow, another one than the entry says and none at all are each reported`() {
        val poms = mapOf(
            "com.squareup.okhttp3:okhttp" to listOf("GPL-3.0"),
            "org.bouncycastle:bcprov" to listOf("Apache-2.0"),
            "org.bouncycastle:bctls" to emptyList(),
        )
        assertEquals(
            listOf(
                "com.squareup.okhttp3:okhttp is under \"GPL-3.0\", which build-logic's Licences does not allow.",
                "org.bouncycastle:bcprov is under the Apache License 2.0, its entry bouncycastle says MIT License.",
                "The POM of org.bouncycastle:bctls names no licence.",
            ),
            LicenceIndex.licenceProblems(entries, poms),
        )
    }

    @Test
    fun `a POM gives its own licences and its parent, not those of what it depends on`() {
        val pom = File.createTempFile("licences", ".pom")
        try {
            pom.writeText(
                """
                <project>
                  <parent><groupId>g</groupId><artifactId>p</artifactId><version>1</version></parent>
                  <licenses><license><name> Apache-2.0 </name></license></licenses>
                  <profiles><profile><licenses><license><name>Other</name></license></licenses></profile></profiles>
                </project>
                """.trimIndent(),
            )
            assertEquals(listOf("Apache-2.0") to Triple("g", "p", "1"), Licences.read(pom))
        } finally {
            pom.delete()
        }
    }
}
