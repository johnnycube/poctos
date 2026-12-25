package io.github.johnnycube.poctos.ui.text

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import io.github.johnnycube.poctos.ui.testing.ScreenshotVariant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A controller message can be far longer than a row (a cert-manager order error runs to several hundred characters).
 * Rows show a few lines of it; "Show all" opens the rest in place, "Show less" folds it again. Short texts get no button.
 */
class ExpandableUntrustedTextTest {
    private val variant = ScreenshotVariant(ScreenshotSize.COMPACT, ScreenshotTheme.DARK)

    @Test
    fun `a long message offers show all and then shows every line`() = ScreenshotMatrix.render(variant, content = {
        Column(Modifier.padding(16.dp)) { ExpandableUntrustedText(LONG, collapsedLines = 2, of = "the message", modifier = Modifier) }
    }) {
        val text = onNodeWithTag(EXPANDABLE_TEXT_TAG)
        val collapsed = text.fetchSemanticsNode().layoutInfo.height
        onNodeWithText(SHOW_ALL).performClick()
        waitForIdle()
        val expanded = text.fetchSemanticsNode().layoutInfo.height
        assertTrue(expanded > collapsed * 2, "expanded $expanded, collapsed $collapsed")
        onNodeWithText(SHOW_LESS).performClick()
        waitForIdle()
        assertEquals(collapsed, text.fetchSemanticsNode().layoutInfo.height)
        onAllNodesWithText(SHOW_ALL).assertCountEquals(1)
    }

    @Test
    fun `a short message has no button`() = ScreenshotMatrix.render(variant, content = {
        Column(Modifier.padding(16.dp)) {
            ExpandableUntrustedText("Deployment has minimum availability.", collapsedLines = 2, of = "the message")
        }
    }) {
        waitForIdle()
        onAllNodesWithText(SHOW_ALL).assertCountEquals(0)
        onAllNodesWithText(SHOW_LESS).assertCountEquals(0)
    }

    @Test
    fun `screen readers hear the whole message even while it is folded`() = ScreenshotMatrix.render(variant, content = {
        Column(Modifier.padding(16.dp)) { ExpandableUntrustedText(LONG, collapsedLines = 2, of = "the message") }
    }) {
        val spoken = onNodeWithTag(EXPANDABLE_TEXT_TAG).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("")
        assertEquals(LONG, spoken)
    }

    /** Several can stand on one screen: the button says of what, in the words it shows, and whether the text is open. */
    @Test
    fun `the button says what it opens and whether it is open`() = ScreenshotMatrix.render(variant, content = {
        Column(Modifier.padding(16.dp)) { ExpandableUntrustedText(LONG, collapsedLines = 2, of = "the message of kubelet") }
    }) {
        fun button() = onNode(hasClickAction()).fetchSemanticsNode().config
        assertEquals(listOf("Show all of the message of kubelet"), button().getOrNull(SemanticsProperties.ContentDescription))
        assertNotNull(button().getOrNull(SemanticsActions.Expand))
        assertNull(button().getOrNull(SemanticsActions.Collapse))

        onNode(hasClickAction()).performSemanticsAction(SemanticsActions.Expand)
        waitForIdle()
        assertEquals(listOf("Show less of the message of kubelet"), button().getOrNull(SemanticsProperties.ContentDescription))
        assertNull(button().getOrNull(SemanticsActions.Expand))
        assertNotNull(button().getOrNull(SemanticsActions.Collapse))
    }

    @Test
    fun screenshots() = ScreenshotMatrix.capture("expandable-text", height = 600, sizes = listOf(ScreenshotSize.COMPACT)) {
        Column(Modifier.padding(16.dp)) {
            ExpandableUntrustedText(LONG, collapsedLines = 3, of = "the message")
            ExpandableUntrustedText(
                LONG,
                collapsedLines = 3,
                of = "the message",
                initiallyExpanded = true,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }

    private companion object {
        const val SHOW_ALL = "Show all"
        const val SHOW_LESS = "Show less"
        const val LONG = "The certificate request has failed to complete and will be retried: Failed to wait for order resource " +
            "\"wildcard-internal-example-tls-8-898649572\" to become ready: order is in \"errored\" state: Failed to create Order: " +
            "400 urn:ietf:params:acme:error:malformed: Error creating new order :: Domain name \"vault.internal.example.com\" is " +
            "redundant with a wildcard domain in the same request. Remove one or the other from the certificate request."
    }
}
