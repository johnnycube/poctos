package io.github.johnnycube.poctos.domain.usecase.settings

import io.github.johnnycube.poctos.domain.model.AppSettings
import io.github.johnnycube.poctos.domain.model.RowSize
import io.github.johnnycube.poctos.domain.testing.FakeAppSettingsStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ObserveAppSettingsTest {
    @Test
    fun theStoredSettingsAreThereAtOnceAndFollowAChange() = runTest {
        val store = FakeAppSettingsStore(AppSettings(RowSize.LARGE))
        val settings = ObserveAppSettings(store)()
        assertEquals(AppSettings(RowSize.LARGE), settings.value)
        store.setRowSize(RowSize.COMPACT)
        assertEquals(AppSettings(RowSize.COMPACT), settings.value)
    }
}
