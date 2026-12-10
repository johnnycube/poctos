package io.github.johnnycube.poctos.domain.model

/**
 * The Talos API roles. Talos authorizes a client by the organizations of its certificate's subject: `os:reader` may only
 * read, `os:operator` may also reboot and restart, `os:admin` may do everything including resetting a machine.
 */
enum class TalosRole(val wire: String) {
    READER("os:reader"),
    ETCD_BACKUP("os:etcd:backup"),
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
    /** Only `os:reader`: exactly what browsing needs, and no write. Recommended. */
    READ_ONLY,

    /** More than reading (`os:operator`, `os:etcd:backup`): works, but the phone holds a key that can change machines. */
    MORE_THAN_READ,

    /** `os:admin` or `os:impersonator`: a lost phone would hold a key that can reset the cluster. Warned, not blocked. */
    ADMIN,

    /** No Talos role in the certificate. Talos is likely to refuse every call. */
    NO_ROLE,
}

/** The roles of one client certificate, as its subject organizations name them. Unknown organizations are kept for display. */
data class TalosRoles(val known: Set<TalosRole>, val unknown: List<String> = emptyList()) {
    val advice: RoleAdvice
        get() = when {
            TalosRole.ADMIN in known || TalosRole.IMPERSONATOR in known -> RoleAdvice.ADMIN
            TalosRole.OPERATOR in known || TalosRole.ETCD_BACKUP in known -> RoleAdvice.MORE_THAN_READ
            TalosRole.READER in known -> RoleAdvice.READ_ONLY
            else -> RoleAdvice.NO_ROLE
        }

    /** Every role as written in the certificate, known ones first in a fixed order, for display. */
    val names: List<String> get() = TalosRole.entries.filter { it in known }.map { it.wire } + unknown

    companion object {
        /** The roles of a certificate whose subject has [organizations]. */
        fun fromOrganizations(organizations: List<String>): TalosRoles {
            val known = organizations.mapNotNull(TalosRole::of).toSet()
            val unknown = organizations.map { it.trim() }.filter { it.isNotEmpty() && TalosRole.of(it) == null }.distinct()
            return TalosRoles(known, unknown)
        }
    }
}
