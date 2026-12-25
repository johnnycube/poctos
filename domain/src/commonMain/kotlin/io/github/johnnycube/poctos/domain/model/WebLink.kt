package io.github.johnnycube.poctos.domain.model

/**
 * Every web address the app can open, and there is no other way to name one: an address from a machine, a talosconfig or
 * a saved state never becomes one of these (spec, "About and its links"). No query and no fragment, so nothing is sent
 * along.
 */
enum class WebLink(val url: String) {
    WEBSITE("https://poctos.johanneskueber.com"),
    PRIVACY("https://poctos.johanneskueber.com/privacy/"),
    SOURCE("https://github.com/johnnycube/poctos"),
    LIBRARY("https://github.com/johnnycube/talos-kmp"),
    AUTHOR("https://johanneskueber.com"),
    ;

    /** As the screen shows it: the whole address but for the scheme, which is always https. */
    val address: String get() = url.removePrefix("https://")
}
