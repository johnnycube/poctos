package io.github.johnnycube.poctos.data.talos

import io.github.johnnycube.poctos.domain.model.ReportedServer

// The two YAML specs that say where the Kubernetes API is served (spec, "Open in pock8s"). talos-kmp hands them over
// undecoded. Read as strictly as `HostnameStatus`: a shape Talos does not write is no answer, never a guess.

internal const val KUBERNETES_NAMESPACE = "k8s"
internal const val KUBERNETES_ENDPOINTS_TYPE = "KubePrismEndpoints.kubernetes.talos.dev"
internal const val KUBERNETES_ENDPOINTS_ID = "k8s-cluster"

internal const val MEMBERS_NAMESPACE = "cluster"
internal const val MEMBERS_TYPE = "Members.cluster.talos.dev"

/** A line with a host is at most this long; the longest DNS name has 253 characters. */
private const val MAX_LINE = 300

private val FIRST_ITEM = Regex("""^( *)- (.+)$""")

/**
 * The first entry of `endpoints` in the spec of `KubePrismEndpoints`. Talos writes the cluster's endpoint first, then
 * `localhost` on a control plane node and the API servers of discovery, and neither sorts nor removes doubles; so only the
 * first entry is read, as it stands.
 */
internal fun firstEndpointOf(spec: String): ReportedServer? {
    val lines = spec.after("endpoints:").iterator()
    val item = lines.nextOrNull()?.let(FIRST_ITEM::matchEntire) ?: return null
    val indent = " ".repeat(item.groupValues[1].length + 2)
    val fields = mutableMapOf<String, String>()
    var line: String? = item.groupValues[2]
    while (line != null) {
        val (name, value) = yamlField(line) ?: return null
        if (fields.put(name, value) != null) return null
        line = lines.nextOrNull()?.takeIf { it.startsWith(indent) }?.substring(indent.length)
    }
    return ReportedServer(fields["host"] ?: return null, port(fields["port"]) ?: return null)
}

/** `controlPlane.port` in the spec of a discovery `Member`: the port of that machine's API server. */
internal fun apiServerPortOf(spec: String): Long? {
    val line = spec.after("controlPlane:").firstOrNull()?.takeIf { it.startsWith(" ") } ?: return null
    val (name, value) = yamlField(line.trimStart()) ?: return null
    return if (name == "port") port(value) else null
}

/** The lines below the top-level [key], none of them longer than [MAX_LINE]: a longer one ends them. */
private fun String.after(key: String): Sequence<String> =
    lineSequence().dropWhile { it != key }.drop(1).takeWhile { it.length <= MAX_LINE }

private fun port(text: String?): Long? = text?.takeIf { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }?.toLongOrNull()

private fun <T> Iterator<T>.nextOrNull(): T? = if (hasNext()) next() else null
