package io.github.johnnycube.poctos.domain.usecase.licence

import io.github.johnnycube.poctos.domain.testing.FakeLicenceTexts
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReadLicenceFileTest {
    private val texts = FakeLicenceTexts(mutableMapOf("Mono-OFL.txt" to "Copyright (c) Mono\n"))

    @Test
    fun aFileOfThePackageIsHandedOutWhole() = runTest {
        assertEquals("Copyright (c) Mono\n", ReadLicenceFile(texts)("Mono-OFL.txt"))
        assertEquals(listOf("Mono-OFL.txt"), texts.reads)
    }

    @Test
    fun aFileThePackageLacksIsNull() = runTest {
        assertNull(ReadLicenceFile(texts)("Gone.txt"))
    }
}
