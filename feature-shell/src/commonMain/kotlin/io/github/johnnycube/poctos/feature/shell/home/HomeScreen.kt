package io.github.johnnycube.poctos.feature.shell.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.RoleAdvice
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.feature.shell.ClusterRow
import io.github.johnnycube.poctos.feature.shell.ShellIntent
import io.github.johnnycube.poctos.feature.shell.resources.Res
import io.github.johnnycube.poctos.feature.shell.resources.home_add_cluster
import io.github.johnnycube.poctos.feature.shell.resources.home_certificate_expired
import io.github.johnnycube.poctos.feature.shell.resources.home_certificate_valid
import io.github.johnnycube.poctos.feature.shell.resources.home_empty_body
import io.github.johnnycube.poctos.feature.shell.resources.home_empty_title
import io.github.johnnycube.poctos.feature.shell.resources.home_import
import io.github.johnnycube.poctos.feature.shell.resources.home_remove
import io.github.johnnycube.poctos.feature.shell.resources.home_remove_body
import io.github.johnnycube.poctos.feature.shell.resources.home_remove_cancel
import io.github.johnnycube.poctos.feature.shell.resources.home_remove_title
import io.github.johnnycube.poctos.feature.shell.resources.home_title
import io.github.johnnycube.poctos.ui.chips.DestructiveButton
import io.github.johnnycube.poctos.ui.chips.PrimaryButton
import io.github.johnnycube.poctos.ui.chips.RowAction
import io.github.johnnycube.poctos.ui.chips.TextAction
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.context.RoleMarker
import io.github.johnnycube.poctos.ui.context.roleAdviceText
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.layout.ActionBesideOrBelow
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.layout.LocalLayoutClass
import io.github.johnnycube.poctos.ui.layout.TitleWithActions
import io.github.johnnycube.poctos.ui.overlay.Overlay
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.text.NAME_LINES
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.text.detailLines
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource

object HomeTags {
    const val IMPORT = "home-import"
    const val ADD = "home-add-cluster"
    const val CONFIRM_REMOVAL = "home-confirm-removal"

    fun cluster(name: String): String = "home-cluster-$name"

    fun remove(name: String): String = "home-remove-$name"
}

/**
 * Home: the imported clusters, one tap from their machines. Each row says what its identity may do in words and with
 * the role marker, where it is reached, and how long its certificate lasts. Wider windows show the endpoints on the
 * same line instead of making rows bigger.
 */
@Composable
fun HomeScreen(
    clusters: List<ClusterRow>,
    ready: Boolean,
    onIntent: (ShellIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (ready && clusters.isEmpty()) {
        EmptyHome(onIntent, modifier)
        return
    }
    val wide = LocalLayoutClass.current != LayoutClass.COMPACT
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "title") {
            TitleWithActions(
                title = {
                    Text(
                        stringResource(Res.string.home_title),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                },
                actions = {
                    TextAction(
                        stringResource(Res.string.home_add_cluster),
                        onClick = { onIntent(ShellIntent.AddCluster) },
                        modifier = Modifier.testTag(HomeTags.ADD),
                        leading = {
                            val size = 18.dp.scaledLikeText()
                            Icon(PoctosIcons.Add, contentDescription = null, modifier = Modifier.padding(end = 6.dp).size(size))
                        },
                    )
                },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                actionsEndInset = 12.dp,
            )
        }
        items(clusters, key = { it.badge.id.value }) { row ->
            ClusterLine(row, wide, onIntent)
            HorizontalDivider(color = PoctosTheme.colors.line, modifier = Modifier.padding(start = Dimensions.ScreenInset))
        }
    }
}

@Composable
private fun ClusterLine(row: ClusterRow, wide: Boolean, onIntent: (ShellIntent) -> Unit) {
    val colors = PoctosTheme.colors
    val badge = row.badge
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Dimensions.ListRowMinHeight)
            .testTag(HomeTags.cluster(badge.name))
            .focusRing(colors.accent, RectangleShape, outset = 0.dp)
            .clickable(role = Role.Button) { onIntent(ShellIntent.OpenCluster(badge.id)) }
            .padding(start = Dimensions.ScreenInset, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(PoctosIcons.Cluster, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(20.dp))
        val remove = @Composable {
            // An action inside a row: an outlined slab, never an underline, so it is told from the row by its form.
            RowAction(
                onClick = { onIntent(ShellIntent.RequestRemoval(badge.id)) },
                label = colors.textMuted,
                modifier = Modifier.testTag(HomeTags.remove(badge.name)),
            ) { Text(stringResource(Res.string.home_remove)) }
        }
        if (wide) {
            ClusterText(row, wide = true, Modifier.weight(1f))
            UntrustedText(
                row.endpoints.joinToString(", "),
                style = PoctosTheme.type.monoSmall,
                color = colors.textMuted,
                modifier = Modifier.weight(0.8f),
            )
            remove()
        } else {
            // At a large font size on a phone, Remove moves below the text instead of squeezing it to a few letters.
            ActionBesideOrBelow(action = remove, modifier = Modifier.weight(1f)) { ClusterText(row, wide = false) }
        }
    }
}

@Composable
private fun ClusterText(row: ClusterRow, wide: Boolean, modifier: Modifier = Modifier) {
    val colors = PoctosTheme.colors
    val badge = row.badge
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        UntrustedText(badge.name, style = MaterialTheme.typography.titleMedium, maxLines = NAME_LINES)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RoleMarker(badge.advice)
            Text(
                roleAdviceText(badge.advice),
                style = MaterialTheme.typography.bodySmall,
                color = if (badge.advice == RoleAdvice.READ_ONLY) colors.textMuted else colors.text,
            )
        }
        if (!wide) {
            UntrustedText(
                row.endpoints.joinToString(", "),
                style = PoctosTheme.type.monoSmall,
                color = colors.textMuted,
                maxLines = detailLines(),
            )
        }
        CertificateLine(row)
    }
}

@Composable
private fun CertificateLine(row: ClusterRow) {
    val notAfter = row.certificateNotAfter ?: return
    val colors = PoctosTheme.colors
    // ISO date in UTC: unambiguous in every locale, and what talosctl and openssl show.
    val date = notAfter.toString().take(DATE_LENGTH)
    if (row.certificateExpired) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(
                PoctosIcons.Insecure,
                contentDescription = null,
                tint = colors.status(HealthState.FAILED),
                modifier = Modifier.size(14.dp.scaledLikeText()),
            )
            Text(stringResource(Res.string.home_certificate_expired, date), style = MaterialTheme.typography.bodySmall, color = colors.text)
        }
    } else {
        Text(stringResource(Res.string.home_certificate_valid, date), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
    }
}

/**
 * Asks before a cluster and its key leave the phone. Drawn by the shell over everything, as an in-window overlay: a
 * sheet on phones, a dialog on wide windows. Removing touches nothing on the cluster.
 */
@Composable
fun RemovalQuestion(row: ClusterRow, layoutClass: LayoutClass, onIntent: (ShellIntent) -> Unit) {
    val colors = PoctosTheme.colors
    Overlay(
        title = stringResource(Res.string.home_remove_title, row.badge.name),
        placement = OverlayPlacement.forPalette(layoutClass),
        onDismiss = { onIntent(ShellIntent.CancelRemoval) },
    ) {
        Text(
            stringResource(Res.string.home_remove_body),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textMuted,
            modifier = Modifier.padding(horizontal = Dimensions.ScreenInset, vertical = 8.dp),
        )
        // Remove goes below Cancel, still at the end, when the two do not fit side by side.
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            TextAction(stringResource(Res.string.home_remove_cancel), onClick = { onIntent(ShellIntent.CancelRemoval) })
            DestructiveButton(
                onClick = { onIntent(ShellIntent.ConfirmRemoval) },
                modifier = Modifier.testTag(HomeTags.CONFIRM_REMOVAL),
            ) { Text(stringResource(Res.string.home_remove)) }
        }
    }
}

@Composable
private fun EmptyHome(onIntent: (ShellIntent) -> Unit, modifier: Modifier) {
    // Centred while it fits; scrolls at a large font size, so the import button can always be reached.
    BoxWithConstraints(modifier.fillMaxSize()) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight).fillMaxWidth().padding(24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Column(
                Modifier.widthIn(max = Dimensions.ProseMaxWidth).align(Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(PoctosIcons.Cluster, contentDescription = null, tint = PoctosTheme.colors.textMuted, modifier = Modifier.size(32.dp))
                Text(
                    stringResource(Res.string.home_empty_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    stringResource(Res.string.home_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = PoctosTheme.colors.textMuted,
                )
                Spacer(Modifier.size(4.dp))
                PrimaryButton(onClick = { onIntent(ShellIntent.AddCluster) }, modifier = Modifier.testTag(HomeTags.IMPORT)) {
                    Icon(PoctosIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp.scaledLikeText()))
                    Text(stringResource(Res.string.home_import), modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

private const val DATE_LENGTH = 10
