package io.github.johnnycube.poctos.feature.shell.licences

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.feature.shell.resources.Res
import io.github.johnnycube.poctos.feature.shell.resources.licences_back
import io.github.johnnycube.poctos.feature.shell.resources.licences_group_app
import io.github.johnnycube.poctos.feature.shell.resources.licences_group_fonts
import io.github.johnnycube.poctos.feature.shell.resources.licences_group_glyphs
import io.github.johnnycube.poctos.feature.shell.resources.licences_group_libraries
import io.github.johnnycube.poctos.feature.shell.resources.licences_group_protocol
import io.github.johnnycube.poctos.feature.shell.resources.licences_intro
import io.github.johnnycube.poctos.feature.shell.resources.licences_loading
import io.github.johnnycube.poctos.feature.shell.resources.licences_retry
import io.github.johnnycube.poctos.feature.shell.resources.licences_text_loading
import io.github.johnnycube.poctos.feature.shell.resources.licences_text_missing
import io.github.johnnycube.poctos.feature.shell.resources.licences_text_unknown
import io.github.johnnycube.poctos.feature.shell.resources.licences_title
import io.github.johnnycube.poctos.feature.shell.resources.licences_unavailable
import io.github.johnnycube.poctos.ui.chips.IconAction
import io.github.johnnycube.poctos.ui.chips.TextAction
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.chips.opensBeside
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.keys.PlacesInList
import io.github.johnnycube.poctos.ui.keys.focusPlace
import io.github.johnnycube.poctos.ui.keys.readByKeys
import io.github.johnnycube.poctos.ui.keys.rememberLeaving
import io.github.johnnycube.poctos.ui.keys.screenTitle
import io.github.johnnycube.poctos.ui.layout.listEndRoom
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

object LicencesTags {
    const val LIST = "licences-list"
    const val BACK = "licences-back"
    const val RETRY = "licences-retry"
    const val TEXT_LIST = "licence-text-list"
    const val TEXT_MISSING = "licence-text-missing"
    const val TEXT_BACK = "licence-text-back"

    fun row(id: String): String = "licence-$id"

    fun file(name: String): String = "licence-file-$name"
}

/** The lines stay this wide on a wide window, so the eye does not travel across a tablet. */
private val ContentMaxWidth: Dp = 720.dp

/** What stays empty beside the lines in a list [width] wide. It is part of the list, so that a swipe there scrolls it too. */
private fun besideText(width: Dp): Dp = (width - ContentMaxWidth).coerceAtLeast(0.dp)

/**
 * The licences of everything in the app: the fonts and their glyph sets, the libraries and the Talos protocol
 * definitions, each with its licence in a few words. A row opens its full texts ([LicenceTextScreen]). Stateless:
 * `LicencesScreen(state, onIntent)`.
 */
@Composable
fun LicencesScreen(state: LicencesState, onIntent: (LicencesIntent) -> Unit, modifier: Modifier = Modifier) {
    // Read before the lazy list composes its items: a heading far down is composed while the list scrolls, and a string
    // that is first read there would block the thread that has to deliver it.
    val groupTitles = LicenceGroup.entries.associateWith { stringResource(it.title()) }
    val leaving = rememberLeaving()
    val listState = rememberLazyListState()
    PlacesInList(listState) { key -> itemOf(state.list, key) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().testTag(LicencesTags.LIST),
            state = listState,
            contentPadding = PaddingValues(end = besideText(maxWidth), bottom = listEndRoom(least = 16.dp)),
        ) {
            item(key = "title") { Title(stringResource(Res.string.licences_title), { onIntent(LicencesIntent.Back) }, LicencesTags.BACK) }
            when (val list = state.list) {
                LicenceList.Loading -> item(key = "loading") { Notice(stringResource(Res.string.licences_loading)) }
                LicenceList.Unavailable -> item(key = "unavailable") {
                    Failure(stringResource(Res.string.licences_unavailable), { onIntent(LicencesIntent.Retry) })
                }
                is LicenceList.Ready -> {
                    item(key = "intro") {
                        Text(
                            stringResource(Res.string.licences_intro),
                            style = MaterialTheme.typography.bodyMedium,
                            color = PoctosTheme.colors.textMuted,
                            modifier = Modifier.padding(horizontal = Dimensions.ScreenInset, vertical = 8.dp),
                        )
                    }
                    list.sections.forEach { section ->
                        item(key = "group-${section.group.key}") {
                            Text(
                                groupTitles.getValue(section.group),
                                style = MaterialTheme.typography.titleSmall,
                                color = PoctosTheme.colors.textMuted,
                                modifier = Modifier
                                    .padding(start = Dimensions.ScreenInset, end = Dimensions.ScreenInset, top = 20.dp, bottom = 4.dp)
                                    .semantics { heading() },
                            )
                        }
                        items(section.entries, key = { "entry-${it.id}" }) { entry ->
                            EntryRow(entry, open = entry.id == state.selected) {
                                leaving(LicencesTags.row(entry.id))
                                onIntent(LicencesIntent.Open(entry.id))
                            }
                            HorizontalDivider(color = PoctosTheme.colors.line, modifier = Modifier.padding(start = Dimensions.ScreenInset))
                        }
                    }
                }
            }
        }
    }
}

private fun LicenceGroup.title(): StringResource = when (this) {
    LicenceGroup.APP -> Res.string.licences_group_app
    LicenceGroup.FONTS -> Res.string.licences_group_fonts
    LicenceGroup.GLYPHS -> Res.string.licences_group_glyphs
    LicenceGroup.LIBRARIES -> Res.string.licences_group_libraries
    LicenceGroup.PROTOCOL -> Res.string.licences_group_protocol
}

/** The item of the list with the row [key]: below the title and the sentence each group has a heading and its entries. */
private fun itemOf(list: LicenceList, key: String): Int? {
    var item = 2
    (list as? LicenceList.Ready)?.sections?.forEach { section ->
        val entry = section.entries.indexOfFirst { LicencesTags.row(it.id) == key }
        if (entry >= 0) return item + 1 + entry
        item += 1 + section.entries.size
    }
    return null
}

@Composable
private fun EntryRow(entry: LicenceEntry, open: Boolean, onOpen: () -> Unit) {
    val colors = PoctosTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (open) colors.selected else Color.Transparent)
            // Open is also a bar at the leading edge and a state for a screen reader, never the tint alone.
            .drawBehind { if (open) drawRect(colors.accent, size = Size(3.dp.toPx(), size.height)) }
            .opensBeside(open)
            .focusPlace(LicencesTags.row(entry.id))
            .focusRing(colors.accent, RectangleShape, outset = 0.dp)
            .clickable(role = Role.Button, onClick = onOpen)
            .heightIn(min = Dimensions.ListRowMinHeight)
            .padding(start = Dimensions.ScreenInset, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // The part first, then what it is, then its licence: a screen reader names the part before the licence.
            Text(entry.name, style = MaterialTheme.typography.titleMedium)
            if (entry.note.isNotEmpty()) {
                Text(entry.note, style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
            }
            Text(entry.licence, style = MaterialTheme.typography.bodyMedium)
        }
        Icon(PoctosIcons.ChevronRight, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(20.dp.scaledLikeText()))
    }
}

/** The back arrow beside the heading, as the import screens have it. */
@Composable
internal fun Title(text: String, onBack: () -> Unit, backTag: String) {
    Row(Modifier.padding(top = 4.dp, end = Dimensions.ScreenInset), verticalAlignment = Alignment.CenterVertically) {
        IconAction(PoctosIcons.Back, stringResource(Res.string.licences_back), onBack, Modifier.focusPlace(backTag))
        Text(text, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).screenTitle())
    }
}

/** What went wrong, and a way to try again. */
@Composable
private fun Failure(text: String, onRetry: () -> Unit) {
    Column(Modifier.padding(horizontal = Dimensions.ScreenInset - 8.dp, vertical = 4.dp)) {
        Notice(text, Modifier.padding(horizontal = 8.dp))
        TextAction(stringResource(Res.string.licences_retry), onClick = onRetry, modifier = Modifier.testTag(LicencesTags.RETRY))
    }
}

@Composable
private fun Notice(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = PoctosTheme.colors.textMuted,
        modifier = modifier.padding(horizontal = Dimensions.ScreenInset, vertical = 12.dp),
    )
}

/**
 * The whole texts of one entry, one after the other, each under its file name. A text that the APK lacks says so in
 * its place. Paragraphs are set to the width of the screen ([LicenceBlocks]); tables and rules keep their lines.
 */
@Composable
fun LicenceTextScreen(state: LicenceTextState, onIntent: (LicenceTextIntent) -> Unit, modifier: Modifier = Modifier) {
    val onBack = { onIntent(LicenceTextIntent.Back) }
    val onRetry = { onIntent(LicenceTextIntent.Retry) }
    val colors = PoctosTheme.colors
    val listState = rememberLazyListState()
    BoxWithConstraints(modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().testTag(LicencesTags.TEXT_LIST).readByKeys(listState),
            state = listState,
            contentPadding = PaddingValues(end = besideText(maxWidth), bottom = listEndRoom(least = 24.dp)),
        ) {
            when (state) {
                LicenceTextState.Loading -> {
                    item(key = "title") { Title(stringResource(Res.string.licences_title), onBack, LicencesTags.TEXT_BACK) }
                    item(key = "loading") { Notice(stringResource(Res.string.licences_text_loading)) }
                }
                LicenceTextState.Unavailable -> {
                    item(key = "title") { Title(stringResource(Res.string.licences_title), onBack, LicencesTags.TEXT_BACK) }
                    item(key = "unavailable") { Failure(stringResource(Res.string.licences_unavailable), onRetry) }
                }
                LicenceTextState.Unknown -> {
                    item(key = "title") { Title(stringResource(Res.string.licences_title), onBack, LicencesTags.TEXT_BACK) }
                    item(key = "unknown") { Notice(stringResource(Res.string.licences_text_unknown)) }
                }
                is LicenceTextState.Ready -> {
                    item(key = "title") { Title(state.entry.name, onBack, LicencesTags.TEXT_BACK) }
                    item(key = "licence") {
                        Column(
                            Modifier.padding(horizontal = Dimensions.ScreenInset, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(state.entry.licence, style = MaterialTheme.typography.titleSmall)
                            if (state.entry.note.isNotEmpty()) {
                                Text(state.entry.note, style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
                            }
                        }
                    }
                    state.bodies.forEach { body ->
                        item(key = "file-${body.file}") {
                            Text(
                                body.file,
                                style = PoctosTheme.type.monoSmall,
                                color = colors.textMuted,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = Dimensions.ScreenInset, end = Dimensions.ScreenInset, top = 24.dp, bottom = 8.dp)
                                    .testTag(LicencesTags.file(body.file))
                                    .semantics { heading() },
                            )
                        }
                        val text = body.text
                        if (text == null) {
                            item(key = "missing-${body.file}") {
                                Column(Modifier.testTag(LicencesTags.TEXT_MISSING)) {
                                    Failure(stringResource(Res.string.licences_text_missing), onRetry)
                                }
                            }
                        } else {
                            val blocks = LicenceBlocks.of(text)
                            items(blocks.size, key = { "block-${body.file}-$it" }) { index -> Block(blocks[index]) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Block(block: LicenceBlock) {
    Text(
        block.text,
        style = if (block.keepsLines) PoctosTheme.type.monoSmall else MaterialTheme.typography.bodyMedium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimensions.ScreenInset, vertical = 6.dp),
    )
}
