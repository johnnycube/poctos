package io.github.johnnycube.poctos.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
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
import io.github.johnnycube.poctos.ui.chips.ContextChip
import io.github.johnnycube.poctos.ui.chips.DestructiveButton
import io.github.johnnycube.poctos.ui.chips.IconAction
import io.github.johnnycube.poctos.ui.chips.PrimaryButton
import io.github.johnnycube.poctos.ui.chips.RowAction
import io.github.johnnycube.poctos.ui.chips.SecondaryButton
import io.github.johnnycube.poctos.ui.chips.TextAction
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.context.ClusterBadge
import io.github.johnnycube.poctos.ui.context.ContextBarActions
import io.github.johnnycube.poctos.ui.context.ContextBarState
import io.github.johnnycube.poctos.ui.context.ContextBreadcrumb
import io.github.johnnycube.poctos.ui.context.ContextDock
import io.github.johnnycube.poctos.ui.context.ContextRail
import io.github.johnnycube.poctos.ui.context.ContextTags
import io.github.johnnycube.poctos.ui.context.NodeBadge
import io.github.johnnycube.poctos.ui.context.RailState
import io.github.johnnycube.poctos.ui.empty.EmptyPane
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.overlay.Overlay
import io.github.johnnycube.poctos.ui.overlay.OverlayPlacement
import io.github.johnnycube.poctos.ui.status.StatusBadge
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.text.ExpandableUntrustedText
import io.github.johnnycube.poctos.ui.text.UntrustedText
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
        height = 520,
        sizes = listOf(ScreenshotSize.COMPACT),
        themes = ScreenshotTheme.entries,
    ) {
        val colors = PoctosTheme.colors
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                PrimaryButton(onClick = {}) { Text("Import 3 clusters") }
                SecondaryButton(onClick = {}) { Text("Paste") }
                PrimaryButton(onClick = {}, enabled = false) { Text("Review") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TextAction("Start over", onClick = {})
                TextAction("Cancel", onClick = {})
                DestructiveButton(onClick = {}) { Text("Remove") }
            }
            SampleRow("homelab", "192.168.10.11") { RowAction(onClick = {}, label = colors.textMuted) { Text("Remove") } }
            SampleRow("talos-cp-3", "The node cannot be reached.") { RowAction(onClick = {}) { Text("Retry") } }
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

    /**
     * The focus ring on each kind of control, one golden per kind, because only one element has the focus at a time.
     * The ring is the accent ink, outside the control's own edge with a gap, or inside the bounds of a row.
     */
    @Test
    fun focusRing() {
        eachKind("focus") { onNodeWithTag(FOCUSED).performSemanticsAction(SemanticsActions.RequestFocus) }
    }

    /** The pointer on each of them: the theme's faint tint of the content colour, beside every form the control has anyway. */
    @Test
    fun hover() = eachKind("hover") { onNodeWithTag(FOCUSED).performMouseInput { moveTo(center) } }

    private fun eachKind(name: String, interact: DesktopComposeUiTest.() -> Unit) {
        val kinds = listOf("primary", "secondary", "text-action", "row-action", "row", "chip", "icon", "destructive")
        kinds.forEach { kind ->
            ScreenshotMatrix.capture(
                "$name-$kind",
                height = 120,
                sizes = listOf(ScreenshotSize.COMPACT),
                themes = ScreenshotTheme.entries,
                interact = { interact() },
            ) {
                val colors = PoctosTheme.colors
                val focused = Modifier.testTag(FOCUSED)
                Box(Modifier.padding(16.dp)) {
                    when (kind) {
                        "primary" -> PrimaryButton(onClick = {}, modifier = focused) { Text("Import 3 clusters") }
                        "secondary" -> SecondaryButton(onClick = {}, modifier = focused) { Text("Paste") }
                        "text-action" -> TextAction("Start over", onClick = {}, modifier = focused)
                        "row-action" -> SampleRow("homelab", "192.168.10.11") {
                            RowAction(onClick = {}, label = colors.textMuted, modifier = focused) { Text("Remove") }
                        }
                        "row" -> SampleRow("talos-cp-1", "10.20.0.11", rowModifier = focused) {}
                        "chip" -> ContextChip(description = "homelab", onClick = {}, modifier = focused) { Text("homelab", style = PoctosTheme.type.code) }
                        "destructive" -> DestructiveButton(onClick = {}, modifier = focused) { Text("Remove") }
                        else -> IconAction(PoctosIcons.Refresh, "Refresh", onClick = {}, modifier = focused)
                    }
                }
            }
        }
    }

    /** The ring on "Show all" under a folded failure: inside the text's bounds, like a row's. */
    @Test
    fun focusShowAll() = ScreenshotMatrix.capture(
        "focus-show-all",
        height = 160,
        sizes = listOf(ScreenshotSize.COMPACT),
        themes = ScreenshotTheme.entries,
        interact = { onNode(hasText("Show all") and hasClickAction()).performSemanticsAction(SemanticsActions.RequestFocus) },
    ) {
        Box(Modifier.padding(16.dp)) {
            ExpandableUntrustedText(
                "rpc error: code = Unavailable desc = connection error: desc = \"transport: Error while dialing: dial tcp " +
                    "10.20.0.13:50000: connect: connection refused\"; the node did not answer within 10 s",
                collapsedLines = 2,
            )
        }
    }

    /** The ring on a cluster tile of the rail, the selected one beside it. */
    @Test
    fun focusRailTile() = ScreenshotMatrix.capture(
        "focus-rail-tile",
        height = 360,
        sizes = listOf(ScreenshotSize.EXPANDED),
        themes = ScreenshotTheme.entries,
        interact = { onNodeWithTag(ContextTags.railCluster(edge.name)).performSemanticsAction(SemanticsActions.RequestFocus) },
    ) {
        Row(Modifier.fillMaxSize()) {
            ContextRail(bars[0], RailState(listOf(homelab, edge, basement)), ContextBarActions())
        }
    }

    /** A list row as the screens draw one: the row is a target, its action a second one inside it. */
    @Composable
    private fun SampleRow(title: String, detail: String, rowModifier: Modifier = Modifier, action: @Composable () -> Unit) {
        val colors = PoctosTheme.colors
        Row(
            Modifier
                .fillMaxWidth()
                .then(rowModifier)
                .focusRing(colors.accent, RectangleShape, outset = 0.dp)
                .clickable {}
                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = PoctosTheme.type.monoSmall, color = colors.textMuted)
            }
            action()
        }
    }

    /**
     * What a log or a terminal can hold: a powerline prompt, a table in box drawing, block bars, icons from the Nerd Font
     * sets, and the pairs a ligature font would redraw. None of it may come out as a missing-glyph box or from a
     * system font.
     */
    @Test
    fun terminalGlyphs() = ScreenshotMatrix.capture(
        "terminal-glyphs",
        height = 420,
        sizes = listOf(ScreenshotSize.COMPACT),
        themes = ScreenshotTheme.entries,
    ) {
        val colors = PoctosTheme.colors
        val terminal = PoctosTheme.type.terminal
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Log and terminal glyphs", style = MaterialTheme.typography.titleMedium)
            Surface(shape = PoctosShapes.container, color = colors.raised, border = BorderStroke(1.dp, colors.line)) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = colors.canvas, background = colors.text)) { append(" \uF17C talos-cp-1 ") }
                            withStyle(SpanStyle(color = colors.text, background = colors.line)) { append("\uE0B0") }
                            withStyle(SpanStyle(color = colors.text, background = colors.line)) { append(" \uE0A0 main ") }
                            withStyle(SpanStyle(color = colors.line)) { append("\uE0B0") }
                            append(" \uF07B ~/homelab")
                        },
                        style = terminal,
                        softWrap = false,
                    )
                    listOf(
                        "\u276F talosctl -n 10.20.0.11 get members",
                        "\u250C\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u252C\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u252C\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2510",
                        "\u2502 NODE       \u2502 TYPE         \u2502 READY   \u2502",
                        "\u251C\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u253C\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u253C\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2524",
                        "\u2502 talos-cp-1 \u2502 controlplane \u2502 \u2713 true  \u2502",
                        "\u2502 talos-cp-3 \u2502 controlplane \u2502 \u2717 false \u2502",
                        "\u2514\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2534\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2534\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2518",
                        "load \u2581\u2582\u2583\u2584\u2585\u2586\u2587\u2588  mem \u2588\u2588\u2588\u2588\u2588\u2593\u2592\u2591\u2591\u2591 53 %  \u25B2 \u25BC",
                        "     \u2588\u2588\u2588\u2588\u2588\u2588\u2588\u2588      \u256D\u2500\u2500\u2500\u2500\u256E \u2554\u2550\u2550\u2550\u2550\u2557",
                        "     \u2588\u2588\u2588\u2588\u2588\u2588\u2588\u2588      \u2570\u2500\u2500\u2500\u2500\u256F \u255A\u2550\u2550\u2550\u2550\u255D",
                        "\uF17C \uE7B0 \uDB84\uDCFE \uE0A0 \uF07B \uF023 \uF013 \uF017 \uF071 \uF00C \uF233 \uF2DB \uF489 \uF120",
                        "-> != >= <= === => |> www  0O 1lI rnm 8B",
                    ).forEach { Text(it, style = terminal, softWrap = false) }
                }
            }
            Text("E1207 10:00:04.110 kubelet: PLEG is not healthy -> != 0", style = PoctosTheme.type.monoSmall, color = colors.textMuted)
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

    /** The empty state (Q117): icon, title, sentence and one action, in every theme, the shape pock8s has too. */
    @Test
    fun emptyState() = ScreenshotMatrix.capture(
        "empty-state",
        height = 420,
        sizes = listOf(ScreenshotSize.COMPACT),
        themes = ScreenshotTheme.entries,
    ) {
        EmptyPane(PoctosIcons.Search, "No line matches", "No line in the buffer matches the filter. Clear it to see every line.") {
            RowAction(onClick = {}) { Text("Clear the filter") }
        }
    }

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
                PrimaryButton(onClick = {}, enabled = false, busy = true) { ButtonProgress(busy = true) { Text("Import") } }
                RowAction(onClick = {}, enabled = false, busy = true) { ButtonProgress(busy = true) { Text("Retry") } }
                RowAction(onClick = {}) { Text("Retry") }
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

    private companion object {
        const val FOCUSED = "focused"
    }
}
