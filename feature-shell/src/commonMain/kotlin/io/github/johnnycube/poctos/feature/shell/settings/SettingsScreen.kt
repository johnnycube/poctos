package io.github.johnnycube.poctos.feature.shell.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.johnnycube.poctos.domain.model.RowSize
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.feature.shell.licences.Title
import io.github.johnnycube.poctos.feature.shell.resources.Res
import io.github.johnnycube.poctos.feature.shell.resources.appearance_title
import io.github.johnnycube.poctos.feature.shell.resources.rows_compact
import io.github.johnnycube.poctos.feature.shell.resources.rows_compact_meaning
import io.github.johnnycube.poctos.feature.shell.resources.rows_label
import io.github.johnnycube.poctos.feature.shell.resources.rows_large
import io.github.johnnycube.poctos.feature.shell.resources.rows_large_meaning
import io.github.johnnycube.poctos.feature.shell.resources.settings_title
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.failure.failureText
import io.github.johnnycube.poctos.ui.keys.focusPlace
import io.github.johnnycube.poctos.ui.layout.listEndRoom
import io.github.johnnycube.poctos.ui.status.StatusGlyph
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

object SettingsTags {
    const val SCREEN = "settings-screen"
    const val BACK = "settings-back"
    const val ROW_SIZE_GROUP = "settings-rows-group"
    const val NOTICE = "settings-notice"

    fun rowSize(size: RowSize): String = "settings-rows-${size.name.lowercase()}"
}

/** The settings screen as the shell shows it. */
@Composable
fun SettingsRoute(viewModel: SettingsViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    SettingsScreen(state, viewModel::onIntent, modifier)
}

/**
 * The app's settings: the size of rows and keys, a radio group whose rows say what each choice means, so a screen reader
 * speaks "Large, Every row and key you can tap is at least 48 dp high" and not a bare word.
 */
@Composable
fun SettingsScreen(state: SettingsState, onIntent: (SettingsIntent) -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .testTag(SettingsTags.SCREEN)
                .verticalScroll(rememberScrollState())
                // Inside what scrolls, so that a swipe beside the text scrolls it too.
                .wrapContentWidth(Alignment.Start)
                .widthIn(max = Dimensions.ProseMaxWidth)
                .fillMaxWidth()
                .padding(bottom = listEndRoom(least = 24.dp)),
        ) {
            Title(stringResource(Res.string.settings_title), { onIntent(SettingsIntent.Back) }, SettingsTags.BACK)
            Text(
                stringResource(Res.string.appearance_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = Dimensions.ScreenInset, vertical = 8.dp).semantics { heading() },
            )
            ChoiceGroup(
                groupLabel = stringResource(Res.string.rows_label),
                options = state.rowSizes,
                selected = state.rowSize,
                label = { stringResource(it.label) },
                meaning = { stringResource(it.meaning) },
                onSelect = { onIntent(SettingsIntent.SetRowSize(it)) },
                tag = SettingsTags::rowSize,
                groupTag = SettingsTags.ROW_SIZE_GROUP,
            )
            state.notSaved?.let { NotSaved(failureText(it)) }
        }
    }
}

/**
 * One choice out of [options]: the [groupLabel] as a heading, then a `selectableGroup` of rows with the radio button role,
 * each row one target of at least 48 dp whose label and meaning are read together.
 */
@Composable
private fun <T> ChoiceGroup(
    groupLabel: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    meaning: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    tag: (T) -> String,
    groupTag: String,
) {
    val colors = PoctosTheme.colors
    // A heading a screen reader stops on and reads once, right before the radio group it names.
    Text(
        groupLabel,
        style = MaterialTheme.typography.bodyMedium,
        color = colors.textMuted,
        modifier = Modifier.padding(horizontal = Dimensions.ScreenInset, vertical = 4.dp).semantics { heading() },
    )
    Column(Modifier.fillMaxWidth().selectableGroup().testTag(groupTag)) {
        options.forEach { option ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .focusPlace(tag(option))
                    .focusRing(colors.accent, RectangleShape, outset = 0.dp)
                    .selectable(selected = option == selected, role = Role.RadioButton, onClick = { onSelect(option) })
                    .heightIn(min = Dimensions.MinTouchTarget)
                    .padding(horizontal = Dimensions.ScreenInset, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RadioButton(
                    selected = option == selected,
                    onClick = null,
                    colors = RadioButtonDefaults.colors(selectedColor = colors.accent, unselectedColor = colors.textMuted),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(label(option), style = MaterialTheme.typography.bodyLarge)
                    Text(meaning(option), style = MaterialTheme.typography.bodyMedium, color = colors.textMuted)
                }
            }
        }
    }
}

/** Polite: the tap changed nothing, so a screen reader says why. */
@Composable
private fun NotSaved(text: String) {
    Row(
        Modifier
            .padding(horizontal = Dimensions.ScreenInset, vertical = 8.dp)
            .testTag(SettingsTags.NOTICE)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StatusGlyph(HealthState.WARNING, size = 18.dp.scaledLikeText())
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

private val RowSize.label: StringResource
    get() = when (this) {
        RowSize.COMPACT -> Res.string.rows_compact
        RowSize.LARGE -> Res.string.rows_large
    }

private val RowSize.meaning: StringResource
    get() = when (this) {
        RowSize.COMPACT -> Res.string.rows_compact_meaning
        RowSize.LARGE -> Res.string.rows_large_meaning
    }
