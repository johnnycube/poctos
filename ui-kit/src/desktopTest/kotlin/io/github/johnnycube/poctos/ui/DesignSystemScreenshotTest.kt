package io.github.johnnycube.poctos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.RoleAdvice
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.ui.activity.ActivityBar
import io.github.johnnycube.poctos.ui.activity.ButtonProgress
import io.github.johnnycube.poctos.ui.activity.Skeleton
import io.github.johnnycube.poctos.ui.activity.SkeletonBlock
import io.github.johnnycube.poctos.ui.activity.SkeletonLine
import io.github.johnnycube.poctos.ui.activity.StaleContent
import io.github.johnnycube.poctos.ui.activity.keptWhileBusy
import io.github.johnnycube.poctos.ui.activity.outlineKeptWhileBusy
import io.github.johnnycube.poctos.ui.chips.ContextChip
import io.github.johnnycube.poctos.ui.context.ClusterBadge
import io.github.johnnycube.poctos.ui.context.ContextBarActions
import io.github.johnnycube.poctos.ui.context.ContextBarState
import io.github.johnnycube.poctos.ui.context.ContextBreadcrumb
import io.github.johnnycube.poctos.ui.context.ContextDock
import io.github.johnnycube.poctos.ui.context.ContextRail
import io.github.johnnycube.poctos.ui.context.NodeBadge
import io.github.johnnycube.poctos.ui.context.RailState
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.overlay.Overlay
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.status.StatusBadge
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.text.UntrustedText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosShapes
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test

class DesignSystemScreenshotTest {
    private val homelab = ClusterBadge(ClusterId("homelab"), "homelab", RoleAdvice.READ_ONLY, listOf("os:reader"))
    private val edge = ClusterBadge(ClusterId("edge"), "edge-admin", RoleAdvice.ADMIN, listOf("os:admin"))
    private val basement = ClusterBadge(ClusterId("basement"), "basement-operator", RoleAdvice.MORE_THAN_READ, listOf("os:operator"))
    private val odd = ClusterBadge(ClusterId("odd"), "a-rather-long-context-name-from-a-talosconfig", RoleAdvice.NO_ROLE, emptyList())

    private val bars = listOf(
        ContextBarState(homelab, NodeBadge("192.168.10.11", "talos-cp-1", controlPlane = true)),
        ContextBarState(edge, NodeBadge("10.40.0.21", "edge-worker-with-a-long-hostname-01", controlPlane = false)),
        ContextBarState(basement),
        ContextBarState(odd, NodeBadge("10.0.0.5", "w5", controlPlane = false)),
        ContextBarState(),
    )

    @Test
    fun statusVocabulary() = ScreenshotMatrix.capture("status-vocabulary", height = 360) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            HealthState.entries.forEach { state ->
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    StatusBadge(state, Modifier.width(140.dp))
                    StatusBadge(state, reason = reasons.getValue(state))
                }
            }
        }
    }

    /** The chrome each size class uses: the dock on compact and medium, breadcrumb and rail on expanded. */
    @Test
    fun contextChrome() = ScreenshotMatrix.capture("context-chrome", height = 520) { variant ->
        if (variant.layoutClass == LayoutClass.EXPANDED) {
            Row(Modifier.fillMaxSize()) {
                ContextRail(
                    bars[0],
                    RailState(listOf(homelab, edge, basement, odd)),
                    ContextBarActions(),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    bars.forEach { bar ->
                        ContextBreadcrumb(bar, ContextBarActions())
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                bars.forEach { ContextDock(it, ContextBarActions()) }
            }
        }
    }

    /**
     * No right-to-left sample: the bundled fonts have no Hebrew or Arabic, so a system font would draw it and the golden
     * would differ per OS. `UntrustedTextRenderTest` covers the isolation instead.
     */
    @Test
    fun untrustedText() = ScreenshotMatrix.capture("untrusted-text", height = 300, sizes = listOf(ScreenshotSize.COMPACT)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            UntrustedText("talos-cp-1", style = PoctosTheme.type.mono)
            UntrustedText("invoice‮txt.exe", style = PoctosTheme.type.mono)
            UntrustedText("talos​cp", style = PoctosTheme.type.mono)
            UntrustedText("first\nsecond", style = PoctosTheme.type.mono)
            UntrustedText("x".repeat(80), style = PoctosTheme.type.mono, maxLength = 24)
        }
    }

    @Test
    fun typeAndControls() = ScreenshotMatrix.capture("type-and-controls", height = 420, sizes = listOf(ScreenshotSize.COMPACT)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Clusters", style = MaterialTheme.typography.displaySmall)
            Text("Needs attention", style = MaterialTheme.typography.titleLarge)
            Text("Machines of homelab", style = MaterialTheme.typography.titleMedium)
            Text("Every call goes to one node, and every node answers for itself.", style = MaterialTheme.typography.bodyMedium)
            Text("talos-cp-1  0O 1lI rnm", style = PoctosTheme.type.mono)
            Text("v1.14.7 · 192.168.10.11 · control plane", style = PoctosTheme.type.monoSmall, color = PoctosTheme.colors.textMuted)
        }
    }

    /** Every kind of control the screens use, with its selected state: buttons, the text action, chips. */
    @Test
    fun controls() = ScreenshotMatrix.capture(
        "controls",
        height = 400,
        sizes = listOf(ScreenshotSize.COMPACT),
        themes = ScreenshotTheme.entries,
    ) {
        val colors = PoctosTheme.colors
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    shape = PoctosShapes.control,
                    onClick = {},
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                    modifier = Modifier.heightIn(min = Dimensions.MinTouchTarget),
                ) { Text("Import 3 clusters") }
                OutlinedButton(
                    shape = PoctosShapes.control,
                    onClick = {},
                    border = outlineKeptWhileBusy(enabled = true, busy = false),
                    modifier = Modifier.heightIn(min = Dimensions.MinTouchTarget),
                ) { Text("Retry") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(shape = PoctosShapes.control, onClick = {}, modifier = Modifier.heightIn(min = Dimensions.MinTouchTarget)) { Text("Start over") }
                TextButton(shape = PoctosShapes.control, onClick = {}, modifier = Modifier.heightIn(min = Dimensions.MinTouchTarget)) { Text("Cancel") }
                Button(
                    shape = PoctosShapes.control,
                    onClick = {},
                    colors = ButtonDefaults.buttonColors(containerColor = colors.status(HealthState.FAILED), contentColor = colors.onFailed),
                    modifier = Modifier.heightIn(min = Dimensions.MinTouchTarget),
                ) { Text("Remove") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(false, true).forEach { selected ->
                    FilterChip(
                        selected = selected,
                        onClick = {},
                        label = { Text("Every 30 s") },
                        leadingIcon = if (selected) {
                            { Icon(PoctosIcons.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                        } else {
                            null
                        },
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = colors.outline,
                            selectedBorderColor = colors.outline,
                            selectedBorderWidth = 1.dp,
                        ),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                ContextChip(description = "homelab", onClick = {}) { Text("homelab", style = PoctosTheme.type.code) }
                ContextChip(description = "talos-cp-1", onClick = {}, selected = true) { Text("talos-cp-1", style = PoctosTheme.type.mono) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = true,
                    onCheckedChange = null,
                    colors = CheckboxDefaults.colors(checkedColor = colors.accent, checkmarkColor = colors.onAccent),
                )
                Text("homelab", style = MaterialTheme.typography.titleMedium)
                Checkbox(checked = false, onCheckedChange = null)
                Text("edge-admin", style = MaterialTheme.typography.titleMedium)
            }
        }
    }

    /** The shared activity indicators (spec, "Loading and waiting"), frozen on a fixed frame by the matrix. */
    @Test
    fun activity() = ScreenshotMatrix.capture("activity", height = 460, sizes = listOf(ScreenshotSize.COMPACT)) { ActivitySample() }

    @Test
    fun activityTrueBlack() = ScreenshotMatrix.capture(
        "activity-true-black",
        height = 460,
        sizes = listOf(ScreenshotSize.COMPACT),
        themes = listOf(ScreenshotTheme.TRUE_BLACK),
    ) { ActivitySample() }

    @Composable
    private fun ActivitySample() {
        Column {
            Text("machines  homelab", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
            ActivityBar(active = true, description = "Loading machines of homelab")
            HorizontalDivider()
            Skeleton("Loading machines of homelab") {
                Column {
                    repeat(2) { index ->
                        Row(
                            Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SkeletonBlock(CircleShape, Modifier.size(16.dp))
                            Column(Modifier.padding(start = 8.dp)) {
                                SkeletonLine(PoctosTheme.type.mono, Modifier.width(if (index == 0) 200.dp else 150.dp))
                                SkeletonLine(MaterialTheme.typography.bodySmall, Modifier.width(if (index == 0) 120.dp else 140.dp))
                            }
                        }
                    }
                }
            }
            StaleContent(stale = true, description = "Refreshing machines of homelab") {
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusBadge(HealthState.HEALTHY, reason = "Running")
                    Text("talos-cp-1", Modifier.padding(start = 12.dp), style = PoctosTheme.type.mono)
                }
            }
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val colors = PoctosTheme.colors
                val accent = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)
                Button(shape = PoctosShapes.control, onClick = {}, enabled = false, colors = accent.keptWhileBusy(true)) {
                    ButtonProgress(busy = true) { Text("Import") }
                }
                OutlinedButton(
                    shape = PoctosShapes.control,
                    onClick = {},
                    enabled = false,
                    colors = ButtonDefaults.outlinedButtonColors().keptWhileBusy(true),
                    border = outlineKeptWhileBusy(enabled = true, busy = true),
                ) { ButtonProgress(busy = true) { Text("Retry") } }
                OutlinedButton(shape = PoctosShapes.control, onClick = {}) { Text("Retry") }
            }
        }
    }

    @Test
    fun overlays() = ScreenshotMatrix.capture("overlay") { variant ->
        Box(Modifier.fillMaxSize()) {
            Text("Content behind the overlay", Modifier.padding(24.dp), style = MaterialTheme.typography.titleLarge)
            Overlay("Context", OverlayPlacement.forPicker(variant.layoutClass), onDismiss = {}) {
                listOf("homelab", "edge-admin", "basement").forEach {
                    Text(it, style = PoctosTheme.type.mono, modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp))
                }
            }
        }
    }

    @Test
    fun trueBlack() = ScreenshotMatrix.capture(
        "true-black",
        sizes = listOf(ScreenshotSize.COMPACT),
        themes = listOf(ScreenshotTheme.TRUE_BLACK),
        height = 300,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HealthState.entries.forEach { StatusBadge(it) }
            }
            ContextDock(bars[0], ContextBarActions())
        }
    }

    private val reasons = mapOf(
        HealthState.HEALTHY to "Running",
        HealthState.PROGRESSING to "Booting",
        HealthState.WARNING to "kubelet: not ready",
        HealthState.FAILED to "etcd: Failed",
        HealthState.SUSPENDED to "Maintenance",
        HealthState.UNKNOWN to "Unreachable",
    )
}
