package io.github.johnnycube.poctos.ui.write

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.RoleAdvice
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.domain.write.WriteFriction
import io.github.johnnycube.poctos.ui.context.ClusterBadge
import io.github.johnnycube.poctos.ui.context.ContextBarActions
import io.github.johnnycube.poctos.ui.context.ContextBarState
import io.github.johnnycube.poctos.ui.context.ContextBreadcrumb
import io.github.johnnycube.poctos.ui.context.ContextDock
import io.github.johnnycube.poctos.ui.context.NodeBadge
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.layout.LayoutClass
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** The design system's part of a write: the two confirmations, the open window on the cluster chip, the unknown glyph. */
@OptIn(ExperimentalTestApi::class)
class WriteScreenshotTest {
    private val open = ClusterBadge(ClusterId("edge"), "edge-admin", RoleAdvice.ADMIN, listOf("os:admin"), writeWindowLeft = 9.minutes + 41.seconds)
    private val ending = ClusterBadge(ClusterId("lab"), "basement-operator", RoleAdvice.MORE_THAN_READ, listOf("os:operator"), writeWindowLeft = 4.seconds)
    private val node = NodeBadge("10.40.0.21", "edge-worker-1", controlPlane = false)

    @Test
    fun confirmations() = ScreenshotMatrix.capture("write-confirmation", height = 420) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            WriteConfirmation(WriteFriction.Hold, "Reboot talos-worker-2", "Keep running", onConfirm = {}, onCancel = {})
            WriteConfirmation(WriteFriction.TypedHostname("talos-worker-2"), "Shut down talos-worker-2", "Keep running", onConfirm = {}, onCancel = {})
        }
    }

    @Test
    fun confirmationsAtTwiceTheFontSize() = ScreenshotMatrix.capture(
        "write-confirmation-large-font",
        sizes = listOf(ScreenshotSize.COMPACT),
        height = 900,
        width = 360,
        fontScale = 2f,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            WriteConfirmation(WriteFriction.Hold, "Reboot talos-worker-2", "Keep running", onConfirm = {}, onCancel = {})
            WriteConfirmation(WriteFriction.TypedHostname("talos-worker-2"), "Shut down talos-worker-2", "Keep running", onConfirm = {}, onCancel = {})
        }
    }

    /** Held for its second: the button is full and says what to do. At twice the font size too. */
    @Test
    fun aHoldToLetGo() {
        for ((name, scale) in listOf("write-hold-ready" to 1f, "write-hold-ready-large-font" to 2f)) {
            ScreenshotMatrix.capture(
                name,
                sizes = listOf(ScreenshotSize.COMPACT),
                height = 200,
                width = 360,
                fontScale = scale,
                interact = {
                    mainClock.autoAdvance = false
                    onNodeWithContentDescription("Reboot talos-worker-2").performTouchInput { down(center) }
                    mainClock.advanceTimeBy(1_200)
                },
            ) {
                Column(Modifier.padding(16.dp)) {
                    WriteConfirmation(WriteFriction.Hold, "Reboot talos-worker-2", "Keep running", onConfirm = {}, onCancel = {})
                }
            }
        }
    }

    /** The time left takes the role marker's place on the chip, in the warning colour and with the power symbol. */
    @Test
    fun openWindowOnTheChip() = ScreenshotMatrix.capture("write-window-chip", height = 260) { variant ->
        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(ContextBarState(open, node), ContextBarState(ending)).forEach { bar ->
                if (variant.layoutClass == LayoutClass.EXPANDED) ContextBreadcrumb(bar, ContextBarActions()) else ContextDock(bar, ContextBarActions())
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(PoctosIcons.OutcomeUnknown, contentDescription = null, Modifier.size(22.dp), tint = PoctosTheme.colors.status(HealthState.WARNING))
                Text("Outcome unknown")
            }
        }
    }
}
