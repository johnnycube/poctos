package io.github.johnnycube.poctos.domain.model

/**
 * The Talos API roles. Talos authorizes a client by the organizations of its certificate's subject: `os:reader` may only
 * read, `os:operator` may also reboot and restart, `os:admin` may do everything including resetting a machine. The
 * smaller roles are each for a call or two, in `machined.go`. The list is the one of Talos 1.12 to 1.14 and v1.15.0-rc.0
 * (`pkg/machinery/role/role.go`); a role that is not in it is kept as [TalosRoles.unknown].
 */
enum class TalosRole(val wire: String) {
    READER("os:reader"),

    /** Since 1.13: may ask a machine to verify an image, which `os:reader` may too. Reads nothing else. */
    IMAGE_VERIFIER("os:image:verifier"),

    /** Since 1.15: may list the content libraries, which `os:reader` may too. Reads nothing else. */
    CONTENT_LIBRARY_READER("os:content-library:reader"),
    ETCD_BACKUP("os:etcd:backup"),

    /** Since 1.13: may write and delete a machine's META values. */
    META_WRITER("os:meta:writer"),

    /** Since 1.15: may upload to the content libraries and delete from them. */
    CONTENT_LIBRARY_WRITER("os:content-library:writer"),
    OPERATOR("os:operator"),
    ADMIN("os:admin"),

    /** Lets apid act for other roles on behalf of a client; admin-level for this app's purposes. */
    IMPERSONATOR("os:impersonator"),
    ;

    companion object {
        fun of(text: String): TalosRole? = entries.firstOrNull { it.wire == text.trim() }
    }
}

/** What poctos recommends about a certificate's roles, from best to worst for everyday browsing. */
enum class RoleAdvice {
    /** `os:reader`, and no role that may do more: exactly what browsing needs, and no write. Recommended. */
    READ_ONLY,

    /**
     * More than reading (`os:operator`, `os:etcd:backup`, `os:meta:writer`, `os:content-library:writer`): works, but the
     * phone holds a key that can change machines.
     */
    MORE_THAN_READ,

    /**
     * A role poctos does not know, from a newer Talos or made up: poctos cannot say what it may do, so never read-only.
     * The stronger known roles above it are the plainer warning and win.
     */
    UNKNOWN_ROLE,

    /** `os:admin` or `os:impersonator`: a lost phone would hold a key that can reset the cluster. Warned, not blocked. */
    ADMIN,

    /** No role that may read a machine: none at all, or only one for a single other call. Talos refuses what poctos asks. */
    NO_ROLE,
}

/** The roles of one client certificate, as its subject organizations name them. Unknown organizations are kept for display. */
data class TalosRoles(val known: Set<TalosRole>, val unknown: List<String> = emptyList()) {
    val advice: RoleAdvice
        get() = when {
            TalosRole.ADMIN in known || TalosRole.IMPERSONATOR in known -> RoleAdvice.ADMIN
            known.any { it in MORE_THAN_READ } -> RoleAdvice.MORE_THAN_READ
            // Beside os:reader any organization poctos does not know speaks against "read only". Alone, only one that is
            // named like a Talos role may be one; another, as Kubernetes' system:masters, gives nothing in Talos.
            unknown.isNotEmpty() && TalosRole.READER in known || unknown.any { it.startsWith(ROLE_PREFIX) } -> RoleAdvice.UNKNOWN_ROLE
            TalosRole.READER in known -> RoleAdvice.READ_ONLY
            else -> RoleAdvice.NO_ROLE
        }

    /** Every role as written in the certificate, known ones first in a fixed order, for display. */
    val names: List<String> get() = TalosRole.entries.filter { it in known }.map { it.wire } + unknown

    companion object {
        /** `Prefix` in Talos's `role.go`: every role it has ever had starts with it. */
        private const val ROLE_PREFIX = "os:"

        private val MORE_THAN_READ =
            setOf(TalosRole.OPERATOR, TalosRole.ETCD_BACKUP, TalosRole.META_WRITER, TalosRole.CONTENT_LIBRARY_WRITER)

        /** The roles of a certificate whose subject has [organizations]. */
        fun fromOrganizations(organizations: List<String>): TalosRoles {
            val known = organizations.mapNotNull(TalosRole::of).toSet()
            val unknown = organizations.map { it.trim() }.filter { it.isNotEmpty() && TalosRole.of(it) == null }.distinct()
            return TalosRoles(known, unknown)
        }
    }
}
