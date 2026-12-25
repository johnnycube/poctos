package io.github.johnnycube.poctos.domain.model

/**
 * How high the rows and keys are that a finger taps and that are lower than 48 dp otherwise: the lines of a log. [COMPACT]
 * shows more lines; with [LARGE] each is at least 48 dp high. It is about the hand, not the cluster.
 */
enum class RowSize {
    COMPACT,
    LARGE,
    ;

    companion object {
        val DEFAULT: RowSize = COMPACT
    }
}

/** Settings of the app on this device, not of a cluster. None is a secret. */
data class AppSettings(val rowSize: RowSize = RowSize.DEFAULT)
