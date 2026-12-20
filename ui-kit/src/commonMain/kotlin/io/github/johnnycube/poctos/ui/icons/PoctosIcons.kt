package io.github.johnnycube.poctos.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The app's own line icons on a 24 grid with a 1.8 stroke. Drawn here instead of taken from an icon font or the
 * Material icons artifact: the set is small, it never falls back to an emoji on any platform, and the stroke weight
 * matches the Atkinson type. Icons are tinted by `Icon`, so the colour comes from the theme.
 */
object PoctosIcons {
    val Home: ImageVector by lazy { outline("home", "M4 11 L12 4 L20 11", "M6 9.5 V20 H18 V9.5") }
    val Lock: ImageVector by lazy { outline("lock", "M5.5 11 H18.5 V20.5 H5.5 Z", "M8.5 11 V8 A3.5 3.5 0 0 1 15.5 8 V11", "M12 14.5 V17") }
    val LockOpen: ImageVector by lazy { outline("lock-open", "M5.5 11 H18.5 V20.5 H5.5 Z", "M8.5 11 V8 A3.5 3.5 0 0 1 15.2 6.6") }
    val Search: ImageVector by lazy { outline("search", "M10.5 4.5 A6 6 0 1 0 10.5 16.5 A6 6 0 1 0 10.5 4.5 Z", "M15 15 L20 20") }
    val Close: ImageVector by lazy { outline("close", "M6 6 L18 18", "M18 6 L6 18") }
    val Back: ImageVector by lazy { outline("back", "M15 5 L8 12 L15 19") }
    val ChevronRight: ImageVector by lazy { outline("chevron-right", "M9.5 5.5 L16 12 L9.5 18.5") }
    val ChevronDown: ImageVector by lazy { outline("chevron-down", "M6.5 9.5 L12 15 L17.5 9.5") }
    val ChevronUp: ImageVector by lazy { outline("chevron-up", "M6.5 14.5 L12 9 L17.5 14.5") }
    val Star: ImageVector by lazy { outline("star", STAR) }
    val StarFilled: ImageVector by lazy { filled("star-filled", STAR) }
    val History: ImageVector by lazy { outline("history", "M4.6 13 A7.5 7.5 0 1 0 6.7 6.7", "M4.5 4.2 V8.4 H8.7", "M12 8 V12.2 L15 14") }
    val Activity: ImageVector by lazy { outline("activity", "M3 12 H7 L9.5 6 L14 18 L16.5 12 H21") }
    val Settings: ImageVector by lazy { outline("settings", "M4 7 H13", "M17 7 H20", "M15 5 V9", "M4 17 H7", "M11 17 H20", "M9 15 V19") }
    val Insecure: ImageVector by lazy {
        outline("insecure", "M12 3 L19 6 V11.5 C19 16 15.8 19.4 12 21 C8.2 19.4 5 16 5 11.5 V6 Z", "M12 8 V12.5", "M12 15.6 V15.7")
    }
    val Key: ImageVector by lazy {
        outline("key", "M7.5 10 A3.5 3.5 0 1 0 7.5 17 A3.5 3.5 0 1 0 7.5 10 Z", "M11 13.5 H20", "M17 13.5 V16.5", "M20 13.5 V16")
    }
    val Cluster: ImageVector by lazy {
        outline("cluster", "M12 3.5 L20 7.8 L12 12 L4 7.8 Z", "M4 12.2 L12 16.5 L20 12.2", "M4 16.5 L12 20.8 L20 16.5")
    }

    /** A machine: a server with two drive bays. */
    val Node: ImageVector by lazy {
        outline(
            "node",
            "M4.5 4.5 H19.5 V11 H4.5 Z",
            "M4.5 13 H19.5 V19.5 H4.5 Z",
            "M7.5 7.8 V7.9",
            "M7.5 16.2 V16.3",
            "M11 7.8 H16.5",
            "M11 16.2 H16.5",
        )
    }

    /** Paste from the clipboard. */
    val Paste: ImageVector by lazy {
        outline("paste", "M8 5 H6 V20.5 H18 V5 H16", "M9 3.5 H15 V6.5 H9 Z", "M9 11 H15", "M9 14.5 H15", "M9 18 H12.5")
    }

    /** Open a file. */
    val File: ImageVector by lazy { outline("file", "M6 3.5 H14 L18.5 8 V20.5 H6 Z", "M14 3.5 V8 H18.5") }

    /** Scan a QR code: three finder patterns and a few modules. */
    val QrCode: ImageVector by lazy {
        outline(
            "qr-code",
            "M4 4 H10 V10 H4 Z",
            "M14 4 H20 V10 H14 Z",
            "M4 14 H10 V20 H4 Z",
            "M14 14 V16.5",
            "M17.5 14 H20",
            "M20 17.5 V20",
            "M14 20 H16.5",
            "M17 17 V17.1",
        )
    }
    val Refresh: ImageVector by lazy { outline("refresh", "M19.2 12 A7.2 7.2 0 1 1 16.6 6.4", "M17.2 3.2 V7 H13.4") }
    val Add: ImageVector by lazy { outline("add", "M12 5 V19", "M5 12 H19") }
    val Check: ImageVector by lazy { outline("check", "M5 12.5 L10 17.5 L19 7") }

    /** The info zone of a list row: opens the detail. */
    val Info: ImageVector by lazy {
        outline("info", "M12 3.8 A8.2 8.2 0 1 0 12 20.2 A8.2 8.2 0 1 0 12 3.8 Z", "M12 11 V16.5", "M12 7.6 V7.7")
    }
    val Blocked: ImageVector by lazy { outline("blocked", "M12 4 A8 8 0 1 0 12 20 A8 8 0 1 0 12 4 Z", "M6.4 6.4 L17.6 17.6") }

    /**
     * A write whose outcome is unknown: a question mark in a broken circle. Its own form, never one of the six status
     * glyphs, because it is no state of the machine: poctos does not know whether the write happened.
     */
    val OutcomeUnknown: ImageVector by lazy {
        outline(
            "outcome-unknown",
            "M6.86 5.87 A8 8 0 0 1 19.52 14.74",
            "M17.14 18.13 A8 8 0 0 1 4.48 9.26",
            "M9.6 9.6 A2.4 2.4 0 1 1 12 12 V13.6",
            "M12 16.5 V16.6",
        )
    }

    /** A write: the power symbol, for reboot and shutdown alike. */
    val Power: ImageVector by lazy { outline("power", "M12 3.5 V11.5", "M7.4 6.6 A7.5 7.5 0 1 0 16.6 6.6") }

    private const val STAR = "M12 3.5 L14.6 9 L20.5 9.6 L16 13.6 L17.3 19.5 L12 16.5 L6.7 19.5 L8 13.6 L3.5 9.6 L9.4 9 Z"

    private fun outline(name: String, vararg paths: String): ImageVector = build(name) { builder ->
        paths.forEach { data ->
            builder.addPath(
                pathData = addPathNodes(data),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }

    private fun filled(name: String, vararg paths: String): ImageVector = build(name) { builder ->
        paths.forEach { data ->
            builder.addPath(
                pathData = addPathNodes(data),
                fill = SolidColor(Color.Black),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }

    private inline fun build(name: String, block: (ImageVector.Builder) -> Unit): ImageVector {
        val builder = ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        )
        block(builder)
        return builder.build()
    }
}
