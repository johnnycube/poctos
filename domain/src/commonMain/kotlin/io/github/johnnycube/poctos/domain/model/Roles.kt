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
        /** The role written exactly [text]. */
        fun of(text: String): TalosRole? = entries.firstOrNull { it.wire == text }

        /** The role Talos reads in a certificate's [organization]: it trims blanks around the name first. */
        fun asTalosReads(organization: String): TalosRole? = of(trimmedAsTalosDoes(organization))
    }
}

/**
 * [organization] without the blanks that `role.Parse` takes off with Go's `strings.TrimSpace` (Talos 1.12 to 1.15).
 * Kotlin's `trim` is another set: it leaves U+0085 and takes U+001C to U+001F, so it would read a role where Talos reads
 * none, and none where Talos gives `os:admin`.
 */
private fun trimmedAsTalosDoes(organization: String): String = organization.trim { it in GO_WHITE_SPACE }

/** Go's `unicode.IsSpace`: Unicode's White_Space. */
private val GO_WHITE_SPACE: Set<Char> =
    (
        ('\u0009'..'\u000D') + '\u0020' + '\u0085' + '\u00A0' + '\u1680' + ('\u2000'..'\u200A') +
            '\u2028' + '\u2029' + '\u202F' + '\u205F' + '\u3000'
        )
        .toSet()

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

/**
 * The roles of one client certificate, as its subject organizations name them. Unknown organizations are kept for display.
 *
 * [padded] holds the organizations that are a role of Talos only once the blanks around it are gone, as the certificate
 * writes them. Talos trims, so such a certificate has the role, and [advice] and [mayRead] say so. poctos's own write
 * check ([allows]) asks [known] alone: no role of Talos is issued with a blank, and a name that needs reading twice opens
 * no write. The spelling is kept, in the database too, so that a cluster read back is no different.
 */
data class TalosRoles(
    val known: Set<TalosRole>,
    val unknown: List<String> = emptyList(),
    val padded: List<String> = emptyList(),
) {
    /** What Talos gives this certificate. */
    private val given: Set<TalosRole> get() = known + padded.mapNotNull(TalosRole::asTalosReads)

    val advice: RoleAdvice
        get() {
            val given = given
            return when {
                TalosRole.ADMIN in given || TalosRole.IMPERSONATOR in given -> RoleAdvice.ADMIN
                given.any { it in MORE_THAN_READ } -> RoleAdvice.MORE_THAN_READ
                // Beside os:reader any organization poctos does not know speaks against "read only". Alone, only one that is
                // named like a Talos role may be one; another, as Kubernetes' system:masters, gives nothing in Talos.
                (unknown.isNotEmpty() && TalosRole.READER in given) || unknown.any { it.startsWith(ROLE_PREFIX) } ->
                    RoleAdvice.UNKNOWN_ROLE
                TalosRole.READER in given -> RoleAdvice.READ_ONLY
                else -> RoleAdvice.NO_ROLE
            }
        }

    /**
     * Whether Talos answers the calls poctos reads a machine with: `os:reader`, `os:operator` and `os:admin` may make
     * them all (`machined.go`, 1.12 to 1.15). The roles that only write, and `os:impersonator` by itself, may not.
     */
    val mayRead: Boolean get() = given.any { it in READING }

    /** Every role as written in the certificate, the ones Talos knows first in a fixed order, for display and the database. */
    val names: List<String> get() = TalosRole.entries.filter { it in known }.map { it.wire } + padded + unknown

    companion object {
        /** `Prefix` in Talos's `role.go`: every role it has ever had starts with it. */
        private const val ROLE_PREFIX = "os:"

        private val MORE_THAN_READ =
            setOf(TalosRole.OPERATOR, TalosRole.ETCD_BACKUP, TalosRole.META_WRITER, TalosRole.CONTENT_LIBRARY_WRITER)

        private val READING = setOf(TalosRole.READER, TalosRole.OPERATOR, TalosRole.ADMIN)

        /**
         * The characters of an organization that poctos cannot keep: the database holds the roles as lines, and a null
         * character may end a text early. The import refuses a certificate with one (`ImportIssue.BAD_ROLE_NAME`).
         */
        fun storable(organization: String): Boolean = organization.none { it == '\n' || it == '\u0000' }

        /**
         * The roles of a certificate whose subject has [organizations]. Of several spellings of one role the exact one
         * counts, else the first: the same role again says nothing new.
         */
        fun fromOrganizations(organizations: List<String>): TalosRoles {
            val known = organizations.mapNotNull(TalosRole::of).toSet()
            val padded = organizations
                .filter { name -> TalosRole.asTalosReads(name).let { it != null && it !in known } }
                .distinctBy(TalosRole::asTalosReads)
            val unknown = organizations
                .filter { TalosRole.asTalosReads(it) == null }
                .map(::trimmedAsTalosDoes)
                .filter { it.isNotEmpty() }
                .distinct()
            return TalosRoles(known, unknown, padded)
        }
    }
}
