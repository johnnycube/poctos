package io.github.johnnycube.poctos.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.johnnycube.poctos.app.clipboard.ProvideClipboard
import io.github.johnnycube.poctos.app.clipboard.pasteTalosconfig
import io.github.johnnycube.poctos.app.lock.LockGate
import io.github.johnnycube.poctos.app.platform.ElapsedRealtimeTimeSource
import io.github.johnnycube.poctos.app.platform.ProvideKeyboardPrivacy
import io.github.johnnycube.poctos.app.platform.ProvideScreenReader
import io.github.johnnycube.poctos.data.vault.KeySecurityLevel
import io.github.johnnycube.poctos.domain.model.RowSize
import io.github.johnnycube.poctos.feature.clusters.AddClusterIntent
import io.github.johnnycube.poctos.feature.clusters.AddClusterScreen
import io.github.johnnycube.poctos.feature.clusters.AddClusterStep
import io.github.johnnycube.poctos.feature.clusters.AddClusterViewModel
import io.github.johnnycube.poctos.feature.clusters.DemoOffer
import io.github.johnnycube.poctos.feature.clusters.ImportSource
import io.github.johnnycube.poctos.feature.clusters.SourceResult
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
import io.github.johnnycube.poctos.feature.shell.ShellIntent
import io.github.johnnycube.poctos.feature.shell.ShellScreen
import io.github.johnnycube.poctos.feature.shell.ShellViewModel
import io.github.johnnycube.poctos.feature.shell.about.AboutRoute
import io.github.johnnycube.poctos.feature.shell.licences.LicenceTextRoute
import io.github.johnnycube.poctos.feature.shell.licences.LicencesRoute
import io.github.johnnycube.poctos.feature.shell.settings.SettingsRoute
import io.github.johnnycube.poctos.navigation.Route
import io.github.johnnycube.poctos.ui.clipboard.rememberCopySensitiveText
import io.github.johnnycube.poctos.ui.keys.FocusMemory
import io.github.johnnycube.poctos.ui.keys.ScreenKeys
import io.github.johnnycube.poctos.ui.keys.rememberFocusMemory
import io.github.johnnycube.poctos.ui.layout.AdaptiveLayout
import io.github.johnnycube.poctos.ui.layout.LocalLargeRows
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import io.github.johnnycube.poctos.ui.theme.ThemeVariant

/**
 * The composition root of the UI. It owns what no feature may know: which ViewModels exist, where a talosconfig comes
 * from on Android, and that the app lock hides everything behind the lock screen.
 *
 * [LockGate] composes the shell only while [AppLock][io.github.johnnycube.poctos.app.lock.AppLock] says unlocked, so
 * the shell's ViewModels are created after the first unlock and nothing of a cluster is drawn before it. [DatabaseGate]
 * does the same for the database: the shell reads from it at once, so it composes only when that is open. The ViewModels
 * belong to the activity's store, those of a cluster's screens to a store of that cluster in it ([ClusterScreens]), so
 * rotation, resizing, split screen and a lock keep them; what must outlive the process is in their `SavedStateHandle`. A
 * lock removes their screens, and stops their loads itself (`WhileUnlocked`).
 * [AdaptiveLayout] measures the window, not the screen, so a split-screen half gets the layout of its own width. The
 * theme follows the system's light or dark setting, and the size of rows and keys the app's own, both at once as they
 * change. [shortcuts] holds the keys that work now, for Android's overview.
 */
@Composable
fun PoctosApp(graph: AppGraph, shortcuts: ShortcutOverview = remember { ShortcutOverview() }) {
    // Above the lock, whose screen replaces all others: an unlock finds the focus where it was.
    val memory = rememberFocusMemory()
    val settings by remember { graph.observeAppSettings() }.collectAsStateWithLifecycle()
    Appearance(if (isSystemInDarkTheme()) ThemeVariant.DARK else ThemeVariant.LIGHT, settings.rowSize) {
        ProvideClipboard(graph.sensitiveClipboard) {
            ProvideKeyboardPrivacy {
                ProvideScreenReader(memory) {
                    AdaptiveLayout {
                        val lock = graph.appLock
                        val state by lock.state.collectAsStateWithLifecycle()
                        val keyLevel by graph.credentialVault.securityLevel.collectAsStateWithLifecycle()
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
                                onFocused = lock::unlockOnResume,
                                onResetVault = lock::startOver,
                            ) {
                                Box(Modifier.fillMaxSize().testTag(APP_CONTENT_TAG)) {
                                    DatabaseGate(graph.localDatabase, lock.unlockedPeriod, memory, onStartOver = lock::startOver) {
                                        Unlocked(graph, shortcuts, memory)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The look of the whole app: the system's theme, and the size of rows and keys that the user chose. */
@Composable
private fun Appearance(variant: ThemeVariant, rows: RowSize, content: @Composable () -> Unit) = PoctosTheme(variant) {
    CompositionLocalProvider(LocalLargeRows provides (rows == RowSize.LARGE), content = content)
}

@Composable
private fun Unlocked(graph: AppGraph, shortcuts: ShortcutOverview, memory: FocusMemory) {
    val keys = remember(memory) {
        ScreenKeys(unlocked = { graph.appLock.unlocked }, canceled = { it.nativeKeyEvent.isCanceled }, memory = memory)
    }
    val shell = viewModel { ShellViewModel(createSavedStateHandle(), graph.shellUseCases) }
    val screens = viewModel { ClusterScreens(createSavedStateHandle(), shell.state) }
    val state by shell.state.collectAsStateWithLifecycle()
    // Again once the screens of a removed cluster are gone: one drawn a last time meanwhile may have made its ViewModel anew.
    LaunchedEffect(state) { screens.keepOnly(state) }
    BackHandler(enabled = state.consumesBack) { shell.back() }
    // After the shell's, so it wins while a sheet is open: Back closes the sheet first, as Esc does, and as its close
    // button does it never cancels a write on its way.
    BackHandler(enabled = keys.covered) { keys.closeOverlay() }
    shortcuts.Show(keys)
    ShellScreen(
        state = state,
        onIntent = shell::onIntent,
        keys = keys,
        routeContent = { route -> RouteContent(route, graph, shell, screens) },
        emptyDetail = { route -> EmptyDetail(route, graph, shell, screens) },
    )
}

/**
 * The pane beside a member list with no machine open. It reads the list's own ViewModel, the same one the list
 * pane has (same key), so it can say when there is no machine to open.
 */
@Composable
private fun EmptyDetail(route: Route, graph: AppGraph, shell: ShellViewModel, screens: ClusterScreens) {
    if (route !is Route.Members) return
    val members = membersViewModel(route, graph, shell, screens)
    val membersState by members.state.collectAsStateWithLifecycle()
    MachinePlaceholder(membersState)
}

@Composable
private fun membersViewModel(
    route: Route.Members,
    graph: AppGraph,
    shell: ShellViewModel,
    screens: ClusterScreens,
): MembersViewModel =
    viewModel(screens.of(route.cluster), key = "members") {
        MembersViewModel(
            route.cluster,
            graph.machineUseCases,
            shell.navigator,
            createSavedStateHandle(),
            ageSource = ElapsedRealtimeTimeSource,
        )
    }

/**
 * The screens behind the shell's routes. The member list, the machine screen, an area and a log get one ViewModel per
 * route, so the machine beside a list on a tablet and the list itself keep their own state, and Back returns to a list
 * as it was. They go with their cluster ([ClusterScreens]).
 * A log's ViewModel lets go of its lines once its route left the stack.
 *
 * The import's ViewModel is not keyed, so a picked file survives a rotation; it forgets the talosconfig by itself when
 * the app locks or the import leaves the stack. It opens the file picker and the scanner itself, one at a time, through
 * the app-scoped `TalosconfigSources`.
 */
@Composable
private fun RouteContent(route: Route, graph: AppGraph, shell: ShellViewModel, screens: ClusterScreens) {
    when (route) {
        Route.AddCluster -> {
            val add = viewModel {
                AddClusterViewModel(
                    graph.previewTalosconfig,
                    graph.importClusters,
                    graph.observeVaultState,
                    graph.whileUnlocked,
                    shell.navigator,
                    graph.talosconfigSources,
                )
            }
            val addState by add.state.collectAsStateWithLifecycle()
            // Composed after the shell's handler, so it wins while enabled: Back steps back through the flow, and on the
            // first step the shell's handler leaves it.
            BackHandler(enabled = addState.step != AddClusterStep.SOURCE) { add.onIntent(AddClusterIntent.StepBack) }
            val context = LocalContext.current
            val shellState by shell.state.collectAsStateWithLifecycle()
            AddClusterScreen(
                state = addState,
                onIntent = add::onIntent,
                // The picker and the scanner run in the ViewModel's scope, one at a time, so their answer still arrives
                // after a rotation; the file is read, and a scan handed over, only while unlocked.
                onOpenFile = { add.onIntent(AddClusterIntent.OpenFile) },
                onPaste = { add.onIntent(pasteTalosconfig(context).toIntent()) },
                onScanQr = { add.onIntent(AddClusterIntent.ScanQr) },
                onOpenCameraSettings = { add.onIntent(AddClusterIntent.OpenCameraSettings) },
                demo = if (shellState.offersDemo) DemoOffer(shellState.demoFailed) { shell.onIntent(ShellIntent.TryDemo) } else null,
            )
        }
        is Route.Members -> {
            val members = membersViewModel(route, graph, shell, screens)
            val membersState by members.state.collectAsStateWithLifecycle()
            MembersScreen(membersState, members::onIntent)
        }
        is Route.Machine -> {
            val machine = viewModel(screens.of(route.cluster), key = "machine:$route") {
                MachineViewModel(
                    route,
                    graph.machineUseCases,
                    shell.navigator,
                    createSavedStateHandle(),
                    ageSource = ElapsedRealtimeTimeSource,
                )
            }
            val machineState by machine.state.collectAsStateWithLifecycle()
            val writeModel = viewModel(screens.of(route.cluster), key = "writes:$route") {
                MachineWritesViewModel(route, graph.machineWritesUseCases)
            }
            val writeState by writeModel.state.collectAsStateWithLifecycle()
            MachineScreenWithWrites(machineState, machine::onIntent, writeState, writeModel::onIntent)
        }
        is Route.Area -> {
            val area = viewModel(screens.of(route.cluster), key = "area:$route") {
                AreaViewModel(
                    route,
                    graph.machineUseCases,
                    shell.navigator.stack,
                    createSavedStateHandle(),
                    ageSource = ElapsedRealtimeTimeSource,
                )
            }
            val areaState by area.state.collectAsStateWithLifecycle()
            AreaScreen(areaState, area::onIntent)
        }
        is Route.Logs -> {
            val logs = viewModel(screens.of(route.cluster), key = "logs:$route") {
                LogsViewModel(route, graph.logsUseCases, shell.navigator.stack, createSavedStateHandle())
            }
            val logsState by logs.state.collectAsStateWithLifecycle()
            // Lines of a node may hold a token: copied as sensitive (`ProvideClipboard`).
            LogsScreen(
                logsState,
                logs::onIntent,
                onCopy = rememberCopySensitiveText(),
                typedFilter = logs.typedFilter,
                place = logs.place,
            )
        }
        Route.Settings -> SettingsRoute(viewModel { graph.settingsUseCases.viewModel(shell.navigator) })
        Route.About -> AboutRoute(viewModel { graph.aboutUseCases.viewModel(shell.navigator) })
        Route.Licences -> LicencesRoute(viewModel { graph.licencesUseCases.viewModel(shell.navigator) })
        is Route.LicenceText -> LicenceTextRoute(
            viewModel(key = "licence:${route.entry}") { graph.licencesUseCases.textViewModel(route.entry, shell.navigator) },
        )
        Route.Home -> Unit
    }
}

/** A paste gives text, nothing, or text that breaks the rules of a talosconfig. */
private fun SourceResult.toIntent(): AddClusterIntent = when (this) {
    is SourceResult.Text -> AddClusterIntent.Loaded(text, ImportSource.CLIPBOARD)
    SourceResult.Unreadable -> AddClusterIntent.LoadFailed
    else -> AddClusterIntent.Loaded(null, ImportSource.CLIPBOARD)
}

/** The root of everything the lock hides. */
const val APP_CONTENT_TAG: String = "app-content"
