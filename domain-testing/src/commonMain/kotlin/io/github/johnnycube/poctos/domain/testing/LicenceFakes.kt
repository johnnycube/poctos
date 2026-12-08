package io.github.johnnycube.poctos.domain.testing

import io.github.johnnycube.poctos.domain.port.LicenceTexts

/** The licence texts of a package as a map from file name to text; a name that is not in it reads as missing. */
class FakeLicenceTexts(val files: MutableMap<String, String> = mutableMapOf()) : LicenceTexts {
    val reads = mutableListOf<String>()

    override suspend fun read(file: String): String? {
        reads += file
        return files[file]
    }
}
