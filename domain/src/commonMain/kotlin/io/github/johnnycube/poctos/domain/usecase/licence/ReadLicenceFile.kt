package io.github.johnnycube.poctos.domain.usecase.licence

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.port.LicenceTexts

/**
 * One file of the licence folder of the app package, whole and as it is: the index or the text of a licence. Null when the
 * package has no such file or cannot read it.
 */
@Inject
class ReadLicenceFile(private val texts: LicenceTexts) {
    suspend operator fun invoke(file: String): String? = texts.read(file)
}
