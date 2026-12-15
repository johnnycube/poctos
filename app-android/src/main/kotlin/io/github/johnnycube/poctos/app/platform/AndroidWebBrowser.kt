package io.github.johnnycube.poctos.app.platform

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.johnnycube.poctos.domain.model.WebLink
import io.github.johnnycube.poctos.domain.port.WebBrowser

/**
 * The only code that sends a web address out of the app (`WebLinkArchitectureTest`). The intent carries the address and
 * nothing else: no extra, no referrer, no result asked for. Android picks the browser, or the app that the user lets open
 * such addresses; poctos asks nothing about it, so the manifest needs no `<queries>` entry.
 */
class AndroidWebBrowser(private val context: Context) : WebBrowser {
    override fun open(link: WebLink): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link.url))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            // Something answers web addresses but may not be started by poctos, a work profile's policy for one.
            false
        }
    }
}
