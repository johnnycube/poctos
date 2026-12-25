package io.github.johnnycube.poctos.domain.usecase.settings

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.RowSize
import io.github.johnnycube.poctos.domain.port.AppSettingsStore

/** Either size, any time: it protects nothing. Fails only when the store cannot write. */
@Inject
class ChangeRowSize(private val store: AppSettingsStore) {
    suspend operator fun invoke(size: RowSize): Outcome<Unit> = store.setRowSize(size)
}
