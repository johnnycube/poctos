package io.github.johnnycube.poctos.domain.status

import io.github.johnnycube.poctos.domain.model.ClusterMember

/** One Talos version of a cluster and how many of its members run it. Untrusted text from discovery. */
data class VersionShare(val version: String, val members: Int)

/**
 * Members on different Talos versions (P3-6), from what discovery already says about each member (its operating
 * system, `Talos (v1.14.7)`), so nothing more is asked. Every difference counts, a patch release too: Talos upgrades
 * one machine at a time, and a cluster left halfway is what the warning is for. A skew between Talos and Kubernetes is
 * not judged; poctos does not read Kubernetes.
 */
object VersionSkew {
    /** The versions when there is more than one, oldest first; empty for a cluster on one version. */
    fun of(members: List<ClusterMember>): List<VersionShare> {
        val versions = members.map { versionOf(it.operatingSystem) }.filter { it.isNotBlank() }
        val shares = versions.groupingBy { it }.eachCount().map { (version, count) -> VersionShare(version, count) }
        return if (shares.size > 1) shares.sortedWith { a, b -> compareVersions(a.version, b.version) } else emptyList()
    }

    /** `v1.14.7` of `Talos (v1.14.7)`; the whole text when it has another form. */
    fun versionOf(operatingSystem: String): String {
        val text = operatingSystem.trim()
        val open = text.lastIndexOf('(')
        return if (open >= 0 && text.endsWith(")")) text.substring(open + 1, text.length - 1).trim() else text
    }

    /** Numbers by their value, so `v1.9.2` comes before `v1.14.0`. */
    private fun compareVersions(a: String, b: String): Int {
        val left = parts(a)
        val right = parts(b)
        for (i in 0 until minOf(left.size, right.size)) {
            val x = left[i]
            val y = right[i]
            val order = if (x is Long && y is Long) x.compareTo(y) else x.toString().compareTo(y.toString())
            if (order != 0) return order
        }
        return left.size.compareTo(right.size)
    }

    private fun parts(version: String): List<Comparable<*>> =
        Regex("\\d+|\\D+").findAll(version).map { it.value.toLongOrNull() ?: it.value }.toList()
}
