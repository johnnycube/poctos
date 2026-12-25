package io.github.johnnycube.poctos.feature.shell.settings

import androidx.lifecycle.SavedStateHandle
import io.github.johnnycube.poctos.domain.model.AppSettings
import io.github.johnnycube.poctos.domain.model.RowSize
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.testing.FakeAppSettingsStore
import io.github.johnnycube.poctos.domain.usecase.settings.ChangeRowSize
import io.github.johnnycube.poctos.domain.usecase.settings.ObserveAppSettings
import io.github.johnnycube.poctos.feature.shell.ShellNavigator
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val navigator = ShellNavigator(SavedStateHandle()).apply { drill(Route.Settings) }
    private val store = FakeAppSettingsStore()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.settings() =
        SettingsUseCases(ObserveAppSettings(store), ChangeRowSize(store)).viewModel(navigator, backgroundScope)

    @Test
    fun theStoredSizeIsShownAndAChoiceIsStoredAtOnce() = runTest(dispatcher) {
        store.settings.value = AppSettings(RowSize.LARGE)
        val settings = settings()
        assertEquals(SettingsState(RowSize.LARGE), settings.state.value)
        settings.onIntent(SettingsIntent.SetRowSize(RowSize.COMPACT))
        assertEquals(RowSize.COMPACT, store.settings.value.rowSize)
        assertEquals(SettingsState(RowSize.COMPACT), settings.state.value)
    }

    @Test
    fun aChoiceThatWasNotSavedSaysSoUntilOneIsOrTheScreenIsLeft() = runTest(dispatcher) {
        val failure = TalosFailure.Unexpected("not writable")
        val settings = settings()
        store.failure = failure
        settings.onIntent(SettingsIntent.SetRowSize(RowSize.LARGE))
        assertEquals(SettingsState(RowSize.COMPACT, failure), settings.state.value)
        store.failure = null
        settings.onIntent(SettingsIntent.SetRowSize(RowSize.LARGE))
        assertEquals(SettingsState(RowSize.LARGE), settings.state.value)

        store.failure = failure
        settings.onIntent(SettingsIntent.SetRowSize(RowSize.COMPACT))
        settings.onIntent(SettingsIntent.Back)
        assertEquals(Route.Home, navigator.stack.value.top)
        assertNull(settings.state.value.notSaved)
    }
}
