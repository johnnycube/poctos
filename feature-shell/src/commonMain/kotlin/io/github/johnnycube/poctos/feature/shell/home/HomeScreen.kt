package io.github.johnnycube.poctos.feature.shell.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import io.github.johnnycube.poctos.ui.context.RoleMarker
import io.github.johnnycube.poctos.ui.context.roleAdviceText
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.layout.LocalLayoutClass
import io.github.johnnycube.poctos.ui.overlay.Overlay
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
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
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(Res.string.home_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                TextButton(
                    shape = PoctosShapes.control,
                    onClick = { onIntent(ShellIntent.AddCluster) },
                    modifier = Modifier.heightIn(min = Dimensions.MinTouchTarget).testTag(HomeTags.ADD),
                ) {
                    Icon(PoctosIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(stringResource(Res.string.home_add_cluster), modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
        items(clusters, key = { it.badge.id.value }) { row ->
            ClusterLine(row, wide, onIntent)
            HorizontalDivider(color = PoctosTheme.colors.line, modifier = Modifier.padding(start = 20.dp))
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
            .heightIn(min = 72.dp)
            .testTag(HomeTags.cluster(badge.name))
            .clickable(role = Role.Button) { onIntent(ShellIntent.OpenCluster(badge.id)) }
            .padding(start = 20.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(PoctosIcons.Cluster, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            UntrustedText(badge.name, style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RoleMarker(badge.advice)
                Text(
                    roleAdviceText(badge.advice),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (badge.advice == RoleAdvice.READ_ONLY) colors.textMuted else colors.text,
                )
            }
            if (!wide) UntrustedText(row.endpoints.joinToString(", "), style = PoctosTheme.type.monoSmall, color = colors.textMuted)
            CertificateLine(row)
        }
        if (wide) {
            UntrustedText(
                row.endpoints.joinToString(", "),
                style = PoctosTheme.type.monoSmall,
                color = colors.textMuted,
                modifier = Modifier.weight(0.8f),
            )
        }
        TextButton(
            shape = PoctosShapes.control,
            onClick = { onIntent(ShellIntent.RequestRemoval(badge.id)) },
            modifier = Modifier.heightIn(min = Dimensions.MinTouchTarget).testTag(HomeTags.remove(badge.name)),
        ) { Text(stringResource(Res.string.home_remove), color = colors.textMuted) }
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
            Icon(PoctosIcons.Insecure, contentDescription = null, tint = colors.status(HealthState.FAILED), modifier = Modifier.size(14.dp))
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
        heightFraction = 0.4f,
    ) {
        Text(
            stringResource(Res.string.home_remove_body),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textMuted,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            TextButton(
                shape = PoctosShapes.control,
                onClick = { onIntent(ShellIntent.CancelRemoval) },
                modifier = Modifier.heightIn(min = Dimensions.MinTouchTarget),
            ) { Text(stringResource(Res.string.home_remove_cancel)) }
            Button(
                shape = PoctosShapes.control,
                onClick = { onIntent(ShellIntent.ConfirmRemoval) },
                colors = ButtonDefaults.buttonColors(containerColor = colors.status(HealthState.FAILED), contentColor = colors.onFailed),
                modifier = Modifier.heightIn(min = Dimensions.MinTouchTarget).testTag(HomeTags.CONFIRM_REMOVAL),
            ) { Text(stringResource(Res.string.home_remove)) }
        }
    }
}

@Composable
private fun EmptyHome(onIntent: (ShellIntent) -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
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
            Button(
                shape = PoctosShapes.control,
                onClick = { onIntent(ShellIntent.AddCluster) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = PoctosTheme.colors.accent,
                    contentColor = PoctosTheme.colors.onAccent,
                ),
                modifier = Modifier.heightIn(min = Dimensions.MinTouchTarget).testTag(HomeTags.IMPORT),
            ) {
                Icon(PoctosIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(Res.string.home_import), modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

private const val DATE_LENGTH = 10
