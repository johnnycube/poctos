package io.github.johnnycube.poctos.domain.port

import io.github.johnnycube.poctos.domain.model.WebLink

/** The browser of the device. poctos itself requests nothing of a [WebLink]. */
fun interface WebBrowser {
    /** Hands [link]'s address over and nothing else. False when no app of the device takes it, or Android refuses the start. */
    fun open(link: WebLink): Boolean
}
