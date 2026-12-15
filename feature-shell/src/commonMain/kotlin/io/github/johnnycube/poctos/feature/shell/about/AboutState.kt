package io.github.johnnycube.poctos.feature.shell.about

import io.github.johnnycube.poctos.domain.model.WebLink

/**
 * The About screen. [version] is the one of the installed build. [notOpened] is the link whose last tap opened nothing,
 * for want of a browser or because Android refused the start: the screen says so under it.
 */
data class AboutState(val version: String, val notOpened: WebLink? = null)

sealed interface AboutIntent {
    /** Opens the address in the browser; one of the fixed ones, so no intent can carry another. */
    data class OpenLink(val link: WebLink) : AboutIntent

    data object OpenLicences : AboutIntent

    /** Back follows the drill stack. */
    data object Back : AboutIntent
}
