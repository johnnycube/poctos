package io.github.johnnycube.poctos.feature.shell.about

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.johnnycube.poctos.domain.model.WebLink
import io.github.johnnycube.poctos.domain.usecase.about.OpenWebLink
import io.github.johnnycube.poctos.navigation.Navigator
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** The version of the installed build and the one use case of the About screen, provided by the app graph. */
class AboutUseCases(
    val version: String,
    private val openWebLink: OpenWebLink,
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) {
    fun viewModel(
        navigator: Navigator,
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    ): AboutViewModel = AboutViewModel(version, openWebLink, navigator, timeSource, scope)
}

class AboutViewModel(
    version: String,
    private val openWebLink: OpenWebLink,
    private val navigator: Navigator,
    private val timeSource: TimeSource.WithComparableMarks,
    scope: CoroutineScope,
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(AboutState(version))
    val state: StateFlow<AboutState> = mutableState.asStateFlow()

    /** When the last address was handed over, or is being. */
    private var opened: ComparableTimeMark? = null

    init {
        // The ViewModel outlives the screen; what a tap found does not, however the screen was left.
        viewModelScope.launch { navigator.stack.collect { if (it.top != Route.About) notOpened(null) } }
    }

    fun onIntent(intent: AboutIntent) {
        when (intent) {
            is AboutIntent.OpenLink -> open(intent.link)
            AboutIntent.OpenLicences -> if (navigator.stack.value.top != Route.Licences) navigator.drill(Route.Licences)
            AboutIntent.Back -> if (!navigator.back()) navigator.navigate(Route.Home)
        }
    }

    /**
     * The screen still takes touches until the browser is in front, so the second tap of a double tap would open the
     * address again. After [ONE_TAP] a tap is meant, also in split screen, where poctos never leaves the front. A tap that
     * opened nothing holds no other back.
     */
    private fun open(link: WebLink) {
        if (opened?.let { it.elapsedNow() < ONE_TAP } == true) return
        opened = timeSource.markNow()
        viewModelScope.launch {
            val answer = openWebLink(link)
            if (answer != true) opened = null
            notOpened(link.takeIf { answer == false })
        }
    }

    private fun notOpened(link: WebLink?) = mutableState.update { it.copy(notOpened = link) }

    private companion object {
        val ONE_TAP = 1.seconds
    }
}
