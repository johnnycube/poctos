package io.github.johnnycube.poctos.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.johnnycube.poctos.app.clipboard.ProvideClipboard
import io.github.johnnycube.poctos.app.clusters.SourceResult
import io.github.johnnycube.poctos.app.clusters.readPickedFile
import io.github.johnnycube.poctos.app.clusters.readScan
import io.github.johnnycube.poctos.app.lock.LockGate
import io.github.johnnycube.poctos.data.vault.KeySecurityLevel
import io.github.johnnycube.poctos.feature.clusters.AddClusterIntent
import io.github.johnnycube.poctos.feature.clusters.AddClusterScreen
import io.github.johnnycube.poctos.feature.clusters.AddClusterStep
import io.github.johnnycube.poctos.feature.clusters.AddClusterViewModel
import io.github.johnnycube.poctos.feature.clusters.ImportSource
import io.github.johnnycube.poctos.feature.logs.LogsScreen
import io.github.johnnycube.poctos.feature.logs.LogsViewModel
import io.github.johnnycube.poctos.feature.machines.AreaScreen
import io.github.johnnycube.poctos.feature.machines.AreaViewModel
import io.github.johnnycube.poctos.feature.machines.MachinePlaceholder
import io.github.johnnycube.poctos.feature.machines.MachineScreenWithWrites
import io.github.johnnycube.poctos.feature.machines.MachineViewModel
import io.github.johnnycube.poctos.feature.machines.MachineWritesViewModel
import io.github.johnnycube.poctos.feature.machines.MembersScreen
import io.github.johnnycube.poctos.feature.machines.MembersViewModel
import io.github.johnnycube.poctos.feature.machines.WriteIntent
import io.github.johnnycube.poctos.feature.shell.ShellScreen
import io.github.johnnycube.poctos.feature.shell.ShellViewModel
import io.github.johnnycube.poctos.feature.shell.licences.LicenceTextRoute
import io.github.johnnycube.poctos.feature.shell.licences.LicencesRoute
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.clipboard.rememberCopySensitiveText
import io.github.johnnycube.poctos.ui.layout.AdaptiveLayout
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import io.github.johnnycube.poctos.ui.theme.ThemeVariant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The composition root of the UI. It owns what no feature may know: which ViewModels exist, where a talosconfig comes
 * from on Android, and that the app lock hides everything behind the lock screen.
 *
 * [LockGate] composes the shell only while [AppLock][io.github.johnnycube.poctos.app.lock.AppLock] says unlocked, so
 * the shell's ViewModels are created after the first unlock and nothing of a cluster is drawn before it. The ViewModels
 * belong to the activity's store, so rotation, resizing, split screen and a lock keep them; what must outlive the
 * process is in their `SavedStateHandle`. A lock removes their screens, and stops their loads itself (`WhileUnlocked`).
 * [AdaptiveLayout] measures the window, not the screen, so a split-screen half gets the layout of its own width. The
 * theme follows the system's light or dark setting.
 */
@Composable
fun PoctosApp(graph: AppGraph) {
    PoctosTheme(if (isSystemInDarkTheme()) ThemeVariant.DARK else ThemeVariant.LIGHT) {
        ProvideClipboard(graph.sensitiveClipboard) {
            AdaptiveLayout {
                val lock = graph.appLock
                val state by lock.state.collectAsStateWithLifecycle()
                val keyLevel by graph.credentialVault.securityLevel.collectAsStateWithLifecycle()
                val scope = rememberCoroutineScope()
                // The canvas and the content colour every screen expects at the root (`Themed` in ui-testing does the same).
                // Test tags double as resource ids so the instrumented tests can tell the lock screen from the shell.
                Surface(
                    modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true },
                    color = PoctosTheme.colors.canvas,
                    contentColor = PoctosTheme.colors.text,
                ) {
                    LockGate(
                        state = state,
                        softwareKeys = keyLevel == KeySecurityLevel.SOFTWARE,
                        onUnlock = lock::unlock,
                        onResume = lock::unlockOnResume,
                        onResetVault = {
                            scope.launch {
                                // A cluster without its key in the vault cannot connect, so the reset removes the clusters too.
                                graph.credentialVault.reset()
                                graph.clusterRepository.observeAll().first().forEach { graph.clusterRepository.remove(it.id) }
                                lock.unlock()
                            }
                        },
                    ) {
                        Box(Modifier.fillMaxSize().testTag(APP_CONTENT_TAG)) { Unlocked(graph) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Unlocked(graph: AppGraph) {
    val shell = viewModel { ShellViewModel(createSavedStateHandle(), graph.shellUseCases) }
    val state by shell.state.collectAsStateWithLifecycle()
    BackHandler(enabled = state.consumesBack) { shell.back() }
    ShellScreen(
        state = state,
        onIntent = shell::onIntent,
        routeContent = { route -> RouteContent(route, graph, shell) },
        emptyDetail = { route -> EmptyDetail(route, graph, shell) },
    )
}

/**
 * The pane beside a member list with no machine open (Q117). It reads the list's own ViewModel, the same one the list
 * pane has (same key), so it can say when there is no machine to open.
 */
@Composable
private fun EmptyDetail(route: Route, graph: AppGraph, shell: ShellViewModel) {
    if (route !is Route.Members) return
    val members = membersViewModel(route, graph, shell)
    val membersState by members.state.collectAsStateWithLifecycle()
    MachinePlaceholder(membersState)
}

@Composable
private fun membersViewModel(route: Route.Members, graph: AppGraph, shell: ShellViewModel): MembersViewModel =
    viewModel(key = "members:${route.cluster.value}") {
        MembersViewModel(route.cluster, graph.machineUseCases, shell.navigator, createSavedStateHandle())
    }

/**
 * The screens behind the shell's routes. The member list, the machine screen, an area and a log get one ViewModel per
 * route, so the machine beside a list on a tablet and the list itself keep their own state, and Back returns to a list
 * as it was.
 * A log's ViewModel lets go of its lines once its route left the stack.
 *
 * The import's ViewModel is not keyed, so a picked file survives a rotation; it forgets the talosconfig by itself when
 * the app locks or the import leaves the stack.
 */
@Composable
private fun RouteContent(route: Route, graph: AppGraph, shell: ShellViewModel) {
    when (route) {
        Route.AddCluster -> {
            val add = viewModel {
                AddClusterViewModel(
                    graph.previewTalosconfig,
                    graph.importClusters,
                    graph.observeVaultState,
                    graph.whileUnlocked,
                    shell.navigator,
                )
            }
            val addState by add.state.collectAsStateWithLifecycle()
            // Composed after the shell's handler, so it wins while enabled: Back steps back through the flow, and on the
            // first step the shell's handler leaves it.
            BackHandler(enabled = addState.step != AddClusterStep.SOURCE) { add.onIntent(AddClusterIntent.StepBack) }
            val sources = graph.talosconfigSources
            AddClusterScreen(
                state = addState,
                onIntent = add::onIntent,
                // In the ViewModel's scope, so the picker's answer still arrives after a rotation; read only while unlocked.
                onOpenFile = {
                    add.viewModelScope.launch {
                        readPickedFile(sources::pickFile, sources::read, graph.whileUnlocked) {
                            add.onIntent(it.toIntent(ImportSource.FILE))
                        }
                    }
                },
                onPaste = { add.onIntent(sources.pasteClipboard().toIntent(ImportSource.CLIPBOARD)) },
                // The camera is asked for now and only now; the scanner opens, and its text arrives, only while unlocked.
                // A second tap while one runs starts nothing.
                onScanQr = {
                    sources.scans.start(add.viewModelScope) {
                        readScan(sources::askCamera, sources::scan, graph.whileUnlocked) { add.onIntent(it.toIntent(ImportSource.QR)) }
                    }
                },
                onOpenCameraSettings = {
                    add.viewModelScope.launch { if (sources.openCameraSettings()) add.onIntent(AddClusterIntent.CameraAllowed) }
                },
            )
        }
        is Route.Members -> {
            val members = membersViewModel(route, graph, shell)
            val membersState by members.state.collectAsStateWithLifecycle()
            MembersScreen(membersState, members::onIntent)
        }
        is Route.Machine -> {
            val machine = viewModel(key = "machine:$route") {
                MachineViewModel(route, graph.machineUseCases, shell.navigator, createSavedStateHandle())
            }
            val machineState by machine.state.collectAsStateWithLifecycle()
            val writeModel = viewModel(key = "writes:$route") { MachineWritesViewModel(route, graph.machineWritesUseCases) }
            val writeState by writeModel.state.collectAsStateWithLifecycle()
            // Back closes the sheet, or the progress once its answer is in; it never cancels a write on its way.
            BackHandler(enabled = writeState.sheet != null || writeState.progress?.result != null) {
                writeModel.onIntent(if (writeState.progress != null) WriteIntent.DismissProgress else WriteIntent.DismissSheet)
            }
            MachineScreenWithWrites(machineState, machine::onIntent, writeState, writeModel::onIntent)
        }
        is Route.Area -> {
            val area = viewModel(key = "area:$route") {
                AreaViewModel(route, graph.machineUseCases, shell.navigator.stack, createSavedStateHandle())
            }
            val areaState by area.state.collectAsStateWithLifecycle()
            AreaScreen(areaState, area::onIntent)
        }
        is Route.Logs -> {
            val logs = viewModel(key = "logs:$route") {
                LogsViewModel(route, graph.logsUseCases, shell.navigator.stack, createSavedStateHandle())
            }
            val logsState by logs.state.collectAsStateWithLifecycle()
            // Lines of a node may hold a token: copied as sensitive (`ProvideClipboard`).
            LogsScreen(logsState, logs::onIntent, onCopy = rememberCopySensitiveText())
        }
        Route.Licences -> LicencesRoute(viewModel { graph.licencesUseCases.viewModel(shell.navigator) })
        is Route.LicenceText -> LicenceTextRoute(
            viewModel(key = "licence:${route.entry}") { graph.licencesUseCases.textViewModel(route.entry, shell.navigator) },
        )
        Route.Home -> Unit
    }
}

private fun SourceResult.toIntent(source: ImportSource): AddClusterIntent = when (this) {
    is SourceResult.Text -> AddClusterIntent.Loaded(text, source)
    SourceResult.Nothing -> AddClusterIntent.Loaded(null, source)
    SourceResult.Unreadable -> AddClusterIntent.LoadFailed
    is SourceResult.Refused -> AddClusterIntent.ScanRefused(notice)
}

/** The root of everything the lock hides. */
const val APP_CONTENT_TAG: String = "app-content"
