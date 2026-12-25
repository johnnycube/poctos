package io.github.johnnycube.poctos.domain.usecase.settings

import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.RowSize
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.FakeAppSettingsStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ChangeRowSizeTest {
    private val store = FakeAppSettingsStore()

    @Test
    fun rowsAndKeysAreCompactUntilChosenOtherwiseAndTheChoiceIsStored() = runTest {
        assertEquals(RowSize.COMPACT, store.settings.value.rowSize)
        listOf(RowSize.LARGE, RowSize.COMPACT).forEach { size ->
            assertEquals(Outcome.Success(Unit), ChangeRowSize(store)(size))
            assertEquals(size, store.settings.value.rowSize)
        }
    }

    @Test
    fun aSizeTheStoreCannotSaveIsReported() = runTest {
        store.failure = TalosFailure.Unexpected("settings file not writable")
        assertEquals(Outcome.Failure(TalosFailure.Unexpected("settings file not writable")), ChangeRowSize(store)(RowSize.LARGE))
        assertEquals(RowSize.COMPACT, store.settings.value.rowSize)
    }
}
