package io.github.johnnycube.poctos.domain.usecase.settings

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.AppSettings
import io.github.johnnycube.poctos.domain.port.AppSettingsStore
import kotlinx.coroutines.flow.StateFlow

/** The app's settings as stored, current at once. */
@Inject
class ObserveAppSettings(private val store: AppSettingsStore) {
    operator fun invoke(): StateFlow<AppSettings> = store.settings
}
