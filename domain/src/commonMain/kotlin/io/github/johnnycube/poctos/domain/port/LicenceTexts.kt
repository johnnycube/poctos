package io.github.johnnycube.poctos.domain.port

/**
 * The licence texts that travel in the app package, read from the package and never from the network. [read] returns the
 * text of one file of the folder `licenses`, or null when the package has no such file or cannot read it.
 */
fun interface LicenceTexts {
    suspend fun read(file: String): String?
}
