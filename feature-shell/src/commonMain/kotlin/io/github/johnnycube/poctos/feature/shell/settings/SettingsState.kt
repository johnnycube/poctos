package io.github.johnnycube.poctos.feature.shell.settings

import io.github.johnnycube.poctos.domain.model.RowSize
import io.github.johnnycube.poctos.domain.model.TalosFailure

/** The app's settings screen: the size of rows and keys. [notSaved] is why the last choice was not kept, until one is. */
data class SettingsState(val rowSize: RowSize = RowSize.DEFAULT, val notSaved: TalosFailure? = null) {
    val rowSizes: List<RowSize> get() = RowSize.entries
}

sealed interface SettingsIntent {
    data class SetRowSize(val size: RowSize) : SettingsIntent

    /** Back follows the drill stack. */
    data object Back : SettingsIntent
}
