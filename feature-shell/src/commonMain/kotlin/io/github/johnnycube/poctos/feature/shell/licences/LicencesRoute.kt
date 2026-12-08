package io.github.johnnycube.poctos.feature.shell.licences

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The list of the Licences screen as the shell shows it. */
@Composable
fun LicencesRoute(viewModel: LicencesViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LicencesScreen(state, viewModel::onIntent, modifier)
}

/** The texts of one entry as the shell shows them. */
@Composable
fun LicenceTextRoute(viewModel: LicenceTextViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LicenceTextScreen(state, viewModel::onIntent, modifier)
}
