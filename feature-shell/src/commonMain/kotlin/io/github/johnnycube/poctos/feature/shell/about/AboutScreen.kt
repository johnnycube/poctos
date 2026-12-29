package io.github.johnnycube.poctos.feature.shell.about

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.johnnycube.poctos.domain.model.WebLink
import io.github.johnnycube.poctos.feature.shell.licences.Title
import io.github.johnnycube.poctos.feature.shell.resources.Res
import io.github.johnnycube.poctos.feature.shell.resources.about_author_body
import io.github.johnnycube.poctos.feature.shell.resources.about_author_title
import io.github.johnnycube.poctos.feature.shell.resources.about_independent
import io.github.johnnycube.poctos.feature.shell.resources.about_library_body
import io.github.johnnycube.poctos.feature.shell.resources.about_library_title
import io.github.johnnycube.poctos.feature.shell.resources.about_link_author
import io.github.johnnycube.poctos.feature.shell.resources.about_link_library
import io.github.johnnycube.poctos.feature.shell.resources.about_link_privacy
import io.github.johnnycube.poctos.feature.shell.resources.about_link_source
import io.github.johnnycube.poctos.feature.shell.resources.about_link_website
import io.github.johnnycube.poctos.feature.shell.resources.about_links_title
import io.github.johnnycube.poctos.feature.shell.resources.about_name
import io.github.johnnycube.poctos.feature.shell.resources.about_not_opened
import io.github.johnnycube.poctos.feature.shell.resources.about_tagline
import io.github.johnnycube.poctos.feature.shell.resources.about_title
import io.github.johnnycube.poctos.feature.shell.resources.about_warning
import io.github.johnnycube.poctos.feature.shell.resources.about_why_body
import io.github.johnnycube.poctos.feature.shell.resources.about_why_kudos
import io.github.johnnycube.poctos.feature.shell.resources.about_why_title
import io.github.johnnycube.poctos.feature.shell.resources.licences_title
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.input.hoverTint
import io.github.johnnycube.poctos.ui.keys.focusPlace
import io.github.johnnycube.poctos.ui.keys.rememberLeaving
import io.github.johnnycube.poctos.ui.layout.listEndRoom
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

object AboutTags {
    const val SCREEN = "about-screen"
    const val BACK = "about-back"
    const val VERSION = "about-version"
    const val LICENCES = "about-licences"
    const val NOT_OPENED = "about-not-opened"

    fun link(link: WebLink): String = "about-link-${link.name.lowercase()}"
}

/** The About screen as the shell shows it. */
@Composable
fun AboutRoute(viewModel: AboutViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AboutScreen(state, viewModel::onIntent, modifier)
}

/**
 * What poctos is, the warning about what it can do, why it exists, the library under it, who makes it, its links and the
 * way to the licences. The words are the same as on the website (`AboutTextTest`). Stateless: `AboutScreen(state, onIntent)`.
 */
@Composable
fun AboutScreen(state: AboutState, onIntent: (AboutIntent) -> Unit, modifier: Modifier = Modifier) {
    val leaving = rememberLeaving()
    Box(modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .testTag(AboutTags.SCREEN)
                .verticalScroll(rememberScrollState())
                // Inside what scrolls, so that a swipe beside the text scrolls it too.
                .wrapContentWidth(Alignment.Start)
                .widthIn(max = Dimensions.ProseMaxWidth)
                .fillMaxWidth()
                .padding(bottom = listEndRoom(least = 24.dp)),
        ) {
            Title(stringResource(Res.string.about_title), { onIntent(AboutIntent.Back) }, AboutTags.BACK)
            // One stop for a screen reader: the name with its version.
            Row(
                Modifier
                    .padding(start = Dimensions.ScreenInset, end = Dimensions.ScreenInset, top = 8.dp)
                    .testTag(AboutTags.VERSION)
                    .semantics(mergeDescendants = true) { heading() },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(Res.string.about_name), Modifier.alignByBaseline(), style = MaterialTheme.typography.titleLarge)
                Text(
                    state.version,
                    Modifier.alignByBaseline(),
                    style = MaterialTheme.typography.titleMedium,
                    color = PoctosTheme.colors.textMuted,
                )
            }
            Paragraph(Res.string.about_tagline)
            Paragraph(Res.string.about_warning)
            Heading(Res.string.about_why_title)
            Paragraph(Res.string.about_why_body)
            Paragraph(Res.string.about_why_kudos)
            Paragraph(Res.string.about_independent)
            Heading(Res.string.about_library_title)
            Paragraph(Res.string.about_library_body)
            Heading(Res.string.about_author_title)
            Paragraph(Res.string.about_author_body)
            Heading(Res.string.about_links_title)
            WebLink.entries.forEach { link ->
                LinkRow(link) { onIntent(AboutIntent.OpenLink(link)) }
                if (state.notOpened == link) NotOpened()
            }
            HorizontalDivider(Modifier.padding(start = Dimensions.ScreenInset, top = 12.dp), color = PoctosTheme.colors.line)
            LicencesRow {
                leaving(AboutTags.LICENCES)
                onIntent(AboutIntent.OpenLicences)
            }
        }
    }
}

@Composable
private fun Heading(text: StringResource) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier
            .padding(start = Dimensions.ScreenInset, end = Dimensions.ScreenInset, top = 20.dp, bottom = 2.dp)
            .semantics { heading() },
    )
}

@Composable
private fun Paragraph(text: StringResource) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = Dimensions.ScreenInset, vertical = 4.dp),
    )
}

private fun WebLink.sentence(): StringResource = when (this) {
    WebLink.WEBSITE -> Res.string.about_link_website
    WebLink.PRIVACY -> Res.string.about_link_privacy
    WebLink.SOURCE -> Res.string.about_link_source
    WebLink.LIBRARY -> Res.string.about_link_library
    WebLink.AUTHOR -> Res.string.about_link_author
}

/**
 * What is there and its address, which is a link in the text: a screen reader says "link", which no `Role` can. The
 * annotation is a clickable one, never a `LinkAnnotation.Url`, so that the one way out is [onOpen]. A touch counts on the
 * whole row, the keyboard focus rings it, and a pointer gets the hand there.
 */
@Composable
private fun LinkRow(link: WebLink, onOpen: () -> Unit) {
    val colors = PoctosTheme.colors
    val open by rememberUpdatedState(onOpen)
    val sentence = stringResource(link.sentence(), link.address)
    Box(
        Modifier
            .fillMaxWidth()
            .focusRing(colors.accent, RectangleShape, outset = 0.dp)
            .hoverTint()
            .pointerHoverIcon(PointerIcon.Hand)
            .pointerInput(link) { detectTapGestures { open() } }
            .heightIn(min = Dimensions.MinTouchTarget)
            .padding(horizontal = Dimensions.ScreenInset, vertical = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val style = SpanStyle(color = colors.text, textDecoration = TextDecoration.Underline)
        Text(
            linked(sentence, link, TextLinkStyles(style)) { open() },
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(AboutTags.link(link)),
        )
    }
}

private fun linked(sentence: String, link: WebLink, styles: TextLinkStyles, onOpen: () -> Unit): AnnotatedString = buildAnnotatedString {
    append(sentence.substringBefore(link.address))
    withLink(LinkAnnotation.Clickable(link.name, styles) { onOpen() }) { append(link.address) }
    append(sentence.substringAfter(link.address))
}

/** Polite: the tap changed nothing else, so a screen reader says why. */
@Composable
private fun NotOpened() {
    Text(
        stringResource(Res.string.about_not_opened),
        style = MaterialTheme.typography.bodySmall,
        color = PoctosTheme.colors.textMuted,
        modifier = Modifier
            .padding(start = Dimensions.ScreenInset, end = Dimensions.ScreenInset, bottom = 8.dp)
            .testTag(AboutTags.NOT_OPENED)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun LicencesRow(onOpen: () -> Unit) {
    val colors = PoctosTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .focusPlace(AboutTags.LICENCES)
            .focusRing(colors.accent, RectangleShape, outset = 0.dp)
            .clickable(role = Role.Button, onClick = onOpen)
            .heightIn(min = 56.dp)
            .padding(start = Dimensions.ScreenInset, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(Res.string.licences_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Icon(PoctosIcons.ChevronRight, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(20.dp.scaledLikeText()))
    }
}
