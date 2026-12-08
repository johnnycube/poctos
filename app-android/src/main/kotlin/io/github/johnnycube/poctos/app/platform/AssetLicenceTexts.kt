package io.github.johnnycube.poctos.app.platform

import android.content.res.AssetManager
import io.github.johnnycube.poctos.domain.port.LicenceTexts
import io.github.johnnycube.poctos.feature.shell.licences.LicenceCatalogue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * The licence texts in the APK's assets folder `licenses/`, where the build copies the files of both licence folders
 * (`ui-kit/licenses` and `app-android/licenses`) unchanged. Nothing leaves the package: there is no network code on
 * this path. A name that is not a plain file name reads as missing, so an index line or the route of a saved stack
 * cannot reach another asset.
 */
class AssetLicenceTexts(private val assets: AssetManager, private val io: CoroutineDispatcher) : LicenceTexts {
    override suspend fun read(file: String): String? {
        if (!LicenceCatalogue.isPlainFileName(file)) return null
        return withContext(io) {
            runCatching { assets.open("$FOLDER/$file").use { it.readBytes().decodeToString() } }.getOrNull()
        }
    }

    companion object {
        const val FOLDER = "licenses"
    }
}
