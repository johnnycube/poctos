package io.github.johnnycube.poctos.feature.shell.licences

import androidx.lifecycle.SavedStateHandle
import io.github.johnnycube.poctos.feature.shell.ShellNavigator
import io.github.johnnycube.poctos.navigation.DrillStack
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

@OptIn(ExperimentalCoroutinesApi::class)
class LicencesViewModelTest {
    private val index = """
        {"entries": [
          {"id": "bouncycastle", "group": "libraries", "name": "Bouncy Castle", "licence": "MIT License", "texts": ["BC.txt"]},
          {"id": "jetbrains-mono", "group": "fonts", "name": "JetBrains Mono", "licence": "OFL and MIT", "texts": ["OFL.txt", "Gone.txt"]}
        ]}
    """.trimIndent()
    private val files = mutableMapOf<String, String>("index.json" to index, "BC.txt" to "MIT License\n\nCopyright", "OFL.txt" to "OFL")
    private val catalogue = LicenceCatalogue { files[it] }
    private val navigator = ShellNavigator(SavedStateHandle()).also { it.drill(Route.Licences) }

    private fun TestScope.scope() = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

    @Test
    fun theListHasTheEntriesByGroup() = runTest {
        val state = LicencesViewModel(catalogue, navigator, scope()).state.value
        assertIs<LicencesState.Ready>(state)
        assertEquals(listOf(LicenceGroup.FONTS, LicenceGroup.LIBRARIES), state.sections.map { it.group })
        assertEquals(listOf("jetbrains-mono"), state.sections[0].entries.map { it.id })
    }

    @Test
    fun aMissingOrBrokenIndexIsSaidNotThrown() = runTest {
        files.remove("index.json")
        assertEquals(LicencesState.Unavailable, LicencesViewModel(catalogue, navigator, scope()).state.value)
        files["index.json"] = "{"
        assertEquals(LicencesState.Unavailable, LicencesViewModel(catalogue, navigator, scope()).state.value)
    }

    @Test
    fun openingARowDrillsToItsTextAndBackReturns() = runTest {
        val list = LicencesViewModel(catalogue, navigator, scope())
        list.onIntent(LicencesIntent.Open("bouncycastle"))
        assertEquals(DrillStack(Route.Home, listOf(Route.Licences, Route.LicenceText("bouncycastle"))), navigator.stack.value)
        LicenceTextViewModel("bouncycastle", catalogue, navigator, scope()).onBack()
        assertEquals(Route.Licences, navigator.stack.value.top)
        list.onIntent(LicencesIntent.Back)
        assertEquals(Route.Home, navigator.stack.value.top)
    }

    @Test
    fun theTextScreenReadsEveryTextOfTheEntryAndNamesAMissingOne() = runTest {
        val state = LicenceTextViewModel("jetbrains-mono", catalogue, navigator, scope()).state.value
        assertIs<LicenceTextState.Ready>(state)
        assertEquals(listOf(LicenceBody("OFL.txt", "OFL"), LicenceBody("Gone.txt", null)), state.bodies)
    }

    @Test
    fun anIdThatTheIndexDoesNotHaveIsUnknown() = runTest {
        assertEquals(LicenceTextState.Unknown, LicenceTextViewModel("nope", catalogue, navigator, scope()).state.value)
    }

    @Test
    fun anIndexThatCannotBeReadIsUnavailableForTheTextToo() = runTest {
        files.remove("index.json")
        assertEquals(LicenceTextState.Unavailable, LicenceTextViewModel("bouncycastle", catalogue, navigator, scope()).state.value)
    }

    @Test
    fun retryReadsTheIndexAgainAfterItWasMissing() = runTest {
        files.remove("index.json")
        val list = LicencesViewModel(catalogue, navigator, scope())
        val text = LicenceTextViewModel("bouncycastle", catalogue, navigator, scope())
        assertEquals(LicencesState.Unavailable, list.state.value)
        files["index.json"] = index
        list.onIntent(LicencesIntent.Retry)
        text.onRetry()
        assertIs<LicencesState.Ready>(list.state.value)
        assertIs<LicenceTextState.Ready>(text.state.value)
    }

    @Test
    fun besideATextARowReplacesItAndIsMarkedSelected() = runTest {
        val list = LicencesViewModel(catalogue, navigator, scope())
        assertEquals(null, (list.state.value as LicencesState.Ready).selected)
        list.onIntent(LicencesIntent.Open("bouncycastle"))
        list.onIntent(LicencesIntent.Open("jetbrains-mono"))
        assertEquals(DrillStack(Route.Home, listOf(Route.Licences, Route.LicenceText("jetbrains-mono"))), navigator.stack.value)
        assertEquals("jetbrains-mono", (list.state.value as LicencesState.Ready).selected)
        list.onIntent(LicencesIntent.Back)
        assertEquals(null, (list.state.value as LicencesState.Ready).selected)
    }
}
