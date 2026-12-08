package io.github.johnnycube.poctos.feature.shell.licences

import androidx.lifecycle.SavedStateHandle
import io.github.johnnycube.poctos.domain.testing.FakeLicenceTexts
import io.github.johnnycube.poctos.domain.usecase.licence.ReadLicenceFile
import io.github.johnnycube.poctos.feature.shell.ShellNavigator
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class LicencesViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val navigator = ShellNavigator(SavedStateHandle())
    private val texts = FakeLicenceTexts(
        mutableMapOf(
            "index.json" to """
                {"entries": [
                  {"id": "poctos", "group": "app", "name": "poctos", "licence": "Apache License 2.0", "texts": ["Apache-2.0.txt", "NOTICE.txt"]},
                  {"id": "mono", "group": "fonts", "name": "Mono", "licence": "OFL", "note": "A typeface.", "texts": ["Mono-OFL.txt"]},
                  {"id": "kotlin", "group": "libraries", "name": "Kotlin", "licence": "Apache License 2.0", "texts": ["Apache-2.0.txt"], "modules": ["org.jetbrains.kotlin:*"]}
                ]}
            """.trimIndent(),
            "Apache-2.0.txt" to "Apache License\nVersion 2.0\n",
            "NOTICE.txt" to "poctos\n",
            "Mono-OFL.txt" to "Copyright (c) Mono\n",
        ),
    )
    private val useCases = LicencesUseCases(ReadLicenceFile(texts))

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.list(): LicencesViewModel {
        val viewModel = useCases.viewModel(navigator, backgroundScope)
        backgroundScope.launch(dispatcher) { viewModel.state.collect {} }
        return viewModel
    }

    private fun TestScope.text(id: String): LicenceTextViewModel = useCases.textViewModel(id, navigator, backgroundScope)

    private fun start() {
        navigator.navigate(Route.Home)
        navigator.drill(Route.Licences)
    }

    @Test
    fun theListIsTheIndexOfThePackageByGroupAndNothingIsSelected() = runTest(dispatcher) {
        start()
        val state = list().state.value
        val ready = assertIs<LicenceList.Ready>(state.list)
        assertEquals(listOf(LicenceGroup.APP, LicenceGroup.FONTS, LicenceGroup.LIBRARIES), ready.sections.map { it.group })
        assertNull(state.selected)
    }

    @Test
    fun aPackageWithoutAnIndexSaysSoAndReadsItAgainOnRetry() = runTest(dispatcher) {
        val index = texts.files.remove("index.json")!!
        val licences = list()
        assertEquals(LicenceList.Unavailable, licences.state.value.list)
        texts.files["index.json"] = index
        licences.onIntent(LicencesIntent.Retry)
        assertIs<LicenceList.Ready>(licences.state.value.list)
    }

    @Test
    fun openingAnEntryGoesOneLevelDeeperAndTheListShowsItSelected() = runTest(dispatcher) {
        start()
        val licences = list()
        licences.onIntent(LicencesIntent.Open("mono"))
        assertEquals(Route.LicenceText("mono"), navigator.stack.value.top)
        assertEquals(listOf(Route.Home, Route.Licences, Route.LicenceText("mono")), navigator.stack.value.routes)
        assertEquals("mono", licences.state.value.selected)
    }

    /** Beside the list a tap on another entry replaces the text: Back then leaves the text, not every text read so far. */
    @Test
    fun openingAnotherEntryReplacesTheOpenTextAndBackLeavesItInOneStep() = runTest(dispatcher) {
        start()
        val licences = list()
        licences.onIntent(LicencesIntent.Open("mono"))
        licences.onIntent(LicencesIntent.Open("kotlin"))
        assertEquals(listOf(Route.Home, Route.Licences, Route.LicenceText("kotlin")), navigator.stack.value.routes)
        licences.onIntent(LicencesIntent.Open("kotlin"))
        assertEquals(3, navigator.stack.value.routes.size, "the same entry again changes nothing")
        navigator.back()
        assertEquals(Route.Licences, navigator.stack.value.top)
        assertNull(licences.state.value.selected)
    }

    @Test
    fun backFollowsTheStackToHome() = runTest(dispatcher) {
        start()
        list().onIntent(LicencesIntent.Back)
        assertEquals(Route.Home, navigator.stack.value.top)
    }

    @Test
    fun theTextsOfAnEntryAreItsFilesWholeAndAFileThePackageLacksIsNull() = runTest(dispatcher) {
        texts.files.remove("NOTICE.txt")
        val state = assertIs<LicenceTextState.Ready>(text("poctos").state.value)
        assertEquals("poctos", state.entry.name)
        assertEquals(listOf(LicenceBody("Apache-2.0.txt", "Apache License\nVersion 2.0\n"), LicenceBody("NOTICE.txt", null)), state.bodies)
    }

    @Test
    fun anIdTheIndexLacksIsUnknownAndAPackageWithoutAnIndexIsUnavailable() = runTest(dispatcher) {
        assertEquals(LicenceTextState.Unknown, text("gone").state.value)
        texts.files.remove("index.json")
        assertEquals(LicenceTextState.Unavailable, text("mono").state.value)
    }

    @Test
    fun retryReadsAMissingTextAgain() = runTest(dispatcher) {
        val notice = texts.files.remove("NOTICE.txt")!!
        val licences = text("poctos")
        texts.files["NOTICE.txt"] = notice
        licences.onIntent(LicenceTextIntent.Retry)
        val state = assertIs<LicenceTextState.Ready>(licences.state.value)
        assertEquals(LicenceBody("NOTICE.txt", "poctos\n"), state.bodies.last())
    }

    @Test
    fun backFromATextPopsOneLevelAndFromNowhereItOpensTheList() = runTest(dispatcher) {
        start()
        navigator.drill(Route.LicenceText("mono"))
        text("mono").onIntent(LicenceTextIntent.Back)
        assertEquals(Route.Licences, navigator.stack.value.top)
        navigator.navigate(Route.LicenceText("mono"))
        text("mono").onIntent(LicenceTextIntent.Back)
        assertEquals(Route.Licences, navigator.stack.value.top)
    }
}
