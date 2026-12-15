package io.github.johnnycube.poctos.domain.usecase.about

import dev.zacsweers.metro.Inject
import io.github.johnnycube.poctos.domain.model.WebLink
import io.github.johnnycube.poctos.domain.port.ClusterSessions
import io.github.johnnycube.poctos.domain.port.WebBrowser

/**
 * Opens [WebLink] in the browser. Only while poctos is unlocked, as every way out of the app: a tap that raced the lock
 * brings no other app in front of the lock screen. Null then, else whether a browser took the address.
 */
@Inject
class OpenWebLink(private val browser: WebBrowser, private val sessions: ClusterSessions) {
    suspend operator fun invoke(link: WebLink): Boolean? {
        var opened: Boolean? = null
        sessions.whileUnlocked { opened = browser.open(link) }
        return opened
    }
}
