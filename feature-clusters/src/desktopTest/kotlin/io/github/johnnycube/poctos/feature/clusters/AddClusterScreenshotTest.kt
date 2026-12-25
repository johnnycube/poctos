package io.github.johnnycube.poctos.feature.clusters

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import io.github.johnnycube.poctos.ui.testing.ScreenshotMatrix
import io.github.johnnycube.poctos.ui.testing.ScreenshotSize
import io.github.johnnycube.poctos.ui.testing.ScreenshotTheme
import kotlin.test.Test

class AddClusterScreenshotTest {
    @Test
    fun source() = ScreenshotMatrix.capture("add-source") { AddClusterScreen(AddClusterSamples.source, {}, {}, {}, demo = DemoOffer()) }

    /** The end of the step, where the demo cluster is offered. */
    @Test
    fun sourceDemo() {
        ScreenshotMatrix.capture("add-source-demo", listOf(ScreenshotSize.COMPACT), height = 1100) {
            AddClusterScreen(AddClusterSamples.source, {}, {}, {}, demo = DemoOffer(failed = true))
        }
        ScreenshotMatrix.captureSideways("add-source-demo", interact = { onNodeWithTag(AddClusterTags.DEMO).performScrollTo() }) {
            AddClusterScreen(AddClusterSamples.source, {}, {}, {}, demo = DemoOffer())
        }
    }

    @Test
    fun sourceFailed() = ScreenshotMatrix.capture("add-source-failed") { AddClusterScreen(AddClusterSamples.sourceFailed, {}, {}, {}) }

    @Test
    fun contexts() = ScreenshotMatrix.capture("add-contexts", height = 1100) { AddClusterScreen(AddClusterSamples.contexts, {}, {}, {}) }

    /** An Omni context refused with its one reason, beside a context that imports. */
    @Test
    fun contextsOmni() = ScreenshotMatrix.capture("add-contexts-omni", height = 1000) {
        AddClusterScreen(AddClusterSamples.contextsOmni, {}, {}, {})
    }

    /** The focus ring on a context choice, a container: 4 dp outside its 8 dp corner. */
    @Test
    fun focusContextChoice() = ScreenshotMatrix.capture(
        "focus-context-choice",
        height = 640,
        sizes = listOf(ScreenshotSize.COMPACT),
        themes = ScreenshotTheme.entries,
        interact = { onNodeWithTag(AddClusterTags.context("homelab")).performSemanticsAction(SemanticsActions.RequestFocus) },
    ) { AddClusterScreen(AddClusterSamples.contexts, {}, {}, {}) }

    @Test
    fun reviewReader() = ScreenshotMatrix.capture("add-review-reader") { AddClusterScreen(AddClusterSamples.reviewReader, {}, {}, {}) }

    @Test
    fun reviewSideways() = ScreenshotMatrix.captureSideways("add-review-reader") {
        AddClusterScreen(AddClusterSamples.reviewReader, {}, {}, {})
    }

    /** The review says where an endpoint written as a URL goes, 443 when it names no port. */
    @Test
    fun reviewUrlEndpoint() = ScreenshotMatrix.capture("add-review-url-endpoint", height = 1100) {
        AddClusterScreen(AddClusterSamples.reviewUrlEndpoint, {}, {}, {})
    }

    /**
     * The CA fingerprint on the narrowest common phone, 320 dp, at the normal and at twice the font size: two halves of
     * eight groups, a half wrapping between groups where it must, never inside one.
     */
    @Test
    fun reviewOnANarrowPhone() {
        val phone = listOf(ScreenshotSize.COMPACT)
        ScreenshotMatrix.capture("add-review-narrow", phone, ScreenshotTheme.entries, height = 760, width = 320) {
            AddClusterScreen(AddClusterSamples.reviewReader, {}, {}, {})
        }
        ScreenshotMatrix.capture("add-review-narrow-large-font", phone, height = 1500, width = 320, fontScale = 2f) {
            AddClusterScreen(AddClusterSamples.reviewReader, {}, {}, {})
        }
    }

    /**
     * The source step at twice the font size on a 320 dp phone: the button icons and the lock grow with their labels. Tall
     * enough for all three sources and the camera notice with its Open settings.
     */
    @Test
    fun sourceOnANarrowPhoneAtALargeFont() = ScreenshotMatrix.capture(
        "add-source-large-font",
        listOf(ScreenshotSize.COMPACT),
        height = 3200,
        width = 320,
        fontScale = 2f,
    ) { AddClusterScreen(AddClusterSamples.scanRefused(ScanNotice.CAMERA_SETTINGS), {}, {}, {}, demo = DemoOffer()) }

    /** The contexts at twice the font size on a 320 dp phone: names and endpoints whole, Start over below Review. */
    @Test
    fun contextsOnANarrowPhoneAtALargeFont() = ScreenshotMatrix.capture(
        "add-contexts-large-font",
        listOf(ScreenshotSize.COMPACT),
        height = 2400,
        width = 320,
        fontScale = 2f,
    ) { AddClusterScreen(AddClusterSamples.contexts, {}, {}, {}) }

    /** The admin warning, an operator with non-blocking issues, and a certificate without any Talos role. */
    @Test
    fun reviewMixed() = ScreenshotMatrix.capture("add-review-mixed", height = 2000) {
        AddClusterScreen(AddClusterSamples.reviewMixed, {}, {}, {})
    }

    @Test
    fun contextsRoles() = ScreenshotMatrix.capture("add-contexts-roles", height = 1100) {
        AddClusterScreen(AddClusterSamples.contextsRoles, {}, {}, {})
    }

    @Test
    fun reviewRoles() = ScreenshotMatrix.capture("add-review-roles", height = 1500) {
        AddClusterScreen(AddClusterSamples.reviewRoles, {}, {}, {})
    }

    /** Each reason a scan gives no talosconfig, under the three sources; Open settings once Android stopped asking. */
    @Test
    fun sourceCameraDenied() = ScreenshotMatrix.capture("add-source-camera-denied", height = 1100) {
        AddClusterScreen(AddClusterSamples.scanRefused(ScanNotice.CAMERA_DENIED), {}, {}, {})
    }

    @Test
    fun sourceCameraSettings() = ScreenshotMatrix.capture("add-source-camera-settings", height = 1100) {
        AddClusterScreen(AddClusterSamples.scanRefused(ScanNotice.CAMERA_SETTINGS), {}, {}, {})
    }

    @Test
    fun sourceNoCamera() = ScreenshotMatrix.capture("add-source-no-camera", height = 1100) {
        AddClusterScreen(AddClusterSamples.scanRefused(ScanNotice.NO_CAMERA), {}, {}, {})
    }

    @Test
    fun sourceScanTooLarge() = ScreenshotMatrix.capture("add-source-scan-too-large", height = 1100) {
        AddClusterScreen(AddClusterSamples.scanRefused(ScanNotice.TOO_LARGE), {}, {}, {})
    }

    @Test
    fun sourceScanNotATalosconfig() = ScreenshotMatrix.capture("add-source-scan-not-a-talosconfig", height = 1100) {
        AddClusterScreen(AddClusterSamples.scanRefused(ScanNotice.NOT_A_TALOSCONFIG), {}, {}, {})
    }

    /** After a scan the contexts step says first to close the QR code. */
    @Test
    fun contextsScanned() = ScreenshotMatrix.capture("add-contexts-scanned") {
        AddClusterScreen(AddClusterSamples.contextsScanned, {}, {}, {})
    }

    /** After the unlock, what a lock left of the import. */
    @Test
    fun sourceImportCut() = ScreenshotMatrix.capture("add-source-import-cut", height = 1200) {
        AddClusterScreen(AddClusterSamples.importCutSome, {}, {}, {})
    }

    @Test
    fun sourceImportCutOnANarrowPhoneAtALargeFont() = ScreenshotMatrix.capture(
        "add-source-import-cut-large-font",
        listOf(ScreenshotSize.COMPACT),
        height = 2700,
        width = 320,
        fontScale = 2f,
    ) { AddClusterScreen(AddClusterSamples.importCutSome, {}, {}, {}) }

    /** Certificates made by hand: a name poctos does not store, names in disguise, a role that cannot read. */
    @Test
    fun contextsHandMade() = ScreenshotMatrix.capture("add-contexts-hand-made", height = 900) {
        AddClusterScreen(AddClusterSamples.contextsHandMade, {}, {}, {})
    }

    @Test
    fun reviewHandMade() = ScreenshotMatrix.capture("add-review-hand-made", height = 1900) {
        AddClusterScreen(AddClusterSamples.reviewHandMade, {}, {}, {})
    }

    /** An entry of nodes that names two machines: which one, and what to write instead. */
    @Test
    fun contextsBadNode() = ScreenshotMatrix.capture("add-contexts-bad-node", sizes = listOf(ScreenshotSize.COMPACT)) {
        AddClusterScreen(AddClusterSamples.contextsBadNode, {}, {}, {})
    }
}
