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

/** The version of the installed build and the one use case of the About screen, provided by the app graph. */
class AboutUseCases(val version: String, private val openWebLink: OpenWebLink) {
    fun viewModel(
        navigator: Navigator,
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    ): AboutViewModel = AboutViewModel(version, openWebLink, navigator, scope)
}

class AboutViewModel(
    version: String,
    private val openWebLink: OpenWebLink,
    private val navigator: Navigator,
    scope: CoroutineScope,
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(AboutState(version))
    val state: StateFlow<AboutState> = mutableState.asStateFlow()

    init {
        // The ViewModel outlives the screen; what a tap found does not, however the screen was left.
        viewModelScope.launch { navigator.stack.collect { if (it.top != Route.About) notOpened(null) } }
    }

    fun onIntent(intent: AboutIntent) {
        when (intent) {
            is AboutIntent.OpenLink -> viewModelScope.launch {
                notOpened(intent.link.takeIf { openWebLink(it) == false })
            }
            AboutIntent.OpenLicences -> if (navigator.stack.value.top != Route.Licences) navigator.drill(Route.Licences)
            AboutIntent.Back -> if (!navigator.back()) navigator.navigate(Route.Home)
        }
    }

    private fun notOpened(link: WebLink?) = mutableState.update { it.copy(notOpened = link) }
}
