package io.github.johnnycube.poctos.app

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.johnnycube.poctos.domain.model.DatabaseState
import io.github.johnnycube.poctos.domain.port.LocalDatabase
import io.github.johnnycube.poctos.feature.shell.database.DatabaseIntent
import io.github.johnnycube.poctos.feature.shell.database.DatabaseScreen
import io.github.johnnycube.poctos.feature.shell.database.DatabaseScreenState
import io.github.johnnycube.poctos.ui.keys.FocusMemory
import kotlinx.coroutines.launch

/**
 * Opens [database] after the unlock and shows [content] only once that worked. A failure gets a screen of its own, since no
 * screen behind this one can show anything without the database. It stays open until the process ends, so a later unlock
 * finds [content] at once. Each unlock after a failure tries again by itself ([unlockedPeriod]), also
 * when Android made the screen anew behind the lock. A turn of the unlocked phone does not.
 *
 * The question before starting over stands only while the last try says that the next one cannot work either. A try that
 * begins takes it away, and a screen that Android restores after the end of the process does not bring it back.
 */
@Composable
internal fun DatabaseGate(
    database: LocalDatabase,
    unlockedPeriod: Long,
    memory: FocusMemory,
    onStartOver: () -> Unit,
    content: @Composable () -> Unit,
) {
    val state by database.state.collectAsStateWithLifecycle()
    if (state is DatabaseState.Open) {
        content()
        return
    }
    val scope = rememberCoroutineScope()
    var asking by rememberSaveable { mutableStateOf(false) }
    var triedIn by rememberSaveable { mutableStateOf<Long?>(null) }
    // What failed stays on the screen while the next try runs.
    var lastFailure by remember { mutableStateOf<DatabaseState.Failed?>(null) }
    val broken = state == DatabaseState.Failed(mayPass = false)
    val failure = state as? DatabaseState.Failed ?: lastFailure
    val listLost by database.listLost.collectAsStateWithLifecycle()
    LaunchedEffect(database, unlockedPeriod) {
        if (triedIn != unlockedPeriod) {
            triedIn = unlockedPeriod
            asking = false
            database.open()
        }
        // A restored screen finds it closed. And a reset and the unlock after it can both be done before this left the screen.
        database.state.collect { if (it == DatabaseState.Deleted || it == DatabaseState.Closed) database.open() }
    }
    LaunchedEffect(state) { (state as? DatabaseState.Failed)?.let { lastFailure = it } }
    LaunchedEffect(broken) { if (!broken) asking = false }
    BackHandler(enabled = asking && broken) { asking = false }
    DatabaseScreen(
        DatabaseScreenState(
            mayPass = failure?.mayPass,
            softwareKeys = failure?.softwareKeys == true,
            opening = state !is DatabaseState.Failed,
            asking = asking && broken,
            listLost = listLost,
        ),
        onIntent = { intent ->
            when (intent) {
                DatabaseIntent.TryAgain -> scope.launch { database.open() }
                DatabaseIntent.AskToStartOver -> asking = true
                DatabaseIntent.KeepAll -> asking = false
                DatabaseIntent.StartOver -> {
                    asking = false
                    onStartOver()
                }
            }
        },
        memory = memory,
    )
}
