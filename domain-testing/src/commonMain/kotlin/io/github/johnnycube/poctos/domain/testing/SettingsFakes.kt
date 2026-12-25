package io.github.johnnycube.poctos.domain.testing

import io.github.johnnycube.poctos.domain.model.AppSettings
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.RowSize
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.port.AppSettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** The settings in memory. With [failure] set the store cannot write: every setter then fails with it and changes nothing. */
class FakeAppSettingsStore(initial: AppSettings = AppSettings()) : AppSettingsStore {
    override val settings: MutableStateFlow<AppSettings> = MutableStateFlow(initial)
    var failure: TalosFailure? = null

    override suspend fun setRowSize(size: RowSize): Outcome<Unit> {
        failure?.let { return Outcome.Failure(it) }
        settings.update { it.copy(rowSize = size) }
        return Outcome.Success(Unit)
    }
}
