package io.github.johnnycube.poctos.app.platform

import android.content.res.AssetManager
import io.github.johnnycube.poctos.feature.shell.licences.LicenceCatalogue
import io.github.johnnycube.poctos.feature.shell.licences.LicenceSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * The licence texts and the index of the licence screen, from `assets/licenses/` of the APK (the build packages them
 * there, unchanged). Nothing else is opened: a name that is not a plain file name is refused, so the route of a saved
 * stack cannot make the screen read another asset. No network.
 */
class AssetLicenceSource(
    private val assets: AssetManager,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : LicenceSource {
    override suspend fun read(name: String): String? {
        if (!LicenceCatalogue.isPlainFileName(name)) return null
        return withContext(io) {
            try {
                assets.open("$DIRECTORY/$name").use { it.readBytes().decodeToString() }
            } catch (_: IOException) {
                null
            }
        }
    }

    companion object {
        const val DIRECTORY = "licenses"
    }
}
