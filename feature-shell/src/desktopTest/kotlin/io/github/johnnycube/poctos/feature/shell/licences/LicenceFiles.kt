package io.github.johnnycube.poctos.feature.shell.licences

import io.github.johnnycube.poctos.domain.port.LicenceTexts
import io.github.johnnycube.poctos.domain.usecase.licence.ReadLicenceFile
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * The licence folders of the repository, as the build packages them into the APK (`assets/licenses/`): the tests and the
 * screenshots show the real index and the real texts. Gradle runs a test in its module's directory.
 */
internal object LicenceFiles {
    val folders: List<File> = listOf(File("../ui-kit/licenses"), File("../app-android/licenses"))

    val texts = LicenceTexts { name -> folders.map { File(it, name) }.firstOrNull { it.isFile }?.readText() }

    val useCases = LicencesUseCases(ReadLicenceFile(texts))

    val catalogue = LicenceCatalogue(ReadLicenceFile(texts))

    val entries: List<LicenceEntry> by lazy { runBlocking { catalogue.entries() } ?: error("index.json does not parse") }

    fun entry(id: String): LicenceEntry = entries.first { it.id == id }

    val list = LicencesState(LicenceList.Ready(LicenceCatalogue.sections(entries)))

    fun text(id: String): LicenceTextState = LicenceTextState.Ready(entry(id), runBlocking { catalogue.bodies(entry(id)) })

    /** Every file of the folders, which the APK holds under the same name. */
    val files: List<File> by lazy { folders.flatMap { it.listFiles { file -> file.isFile }.orEmpty().toList() } }
}
