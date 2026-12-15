package io.github.johnnycube.poctos.ui.text

/** Longer than any role Talos has; what is cut shows as "…". */
private const val ROLE_NAME_MAX = 64

/**
 * The roles of a certificate in one line, for the sentences and fields that name them. The certificate may say anything
 * in their place, so each name is prepared as [UntrustedString]: it cannot turn the sentence around it, hide in it or
 * fill the screen.
 */
fun roleNamesText(names: List<String>): String = names.joinToString(", ") { name ->
    val prepared = UntrustedString.of(name, ROLE_NAME_MAX)
    if (prepared.omitted > 0) prepared.visibleText + "…" else prepared.visibleText
}
