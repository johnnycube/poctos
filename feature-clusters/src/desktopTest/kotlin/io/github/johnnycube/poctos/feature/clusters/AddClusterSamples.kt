package io.github.johnnycube.poctos.feature.clusters

import io.github.johnnycube.poctos.domain.model.ImportIssue
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosRoles
import io.github.johnnycube.poctos.domain.testing.Fixtures

internal object AddClusterSamples {
    private val homelab = Fixtures.context("homelab", endpoints = listOf("192.168.10.11", "192.168.10.12", "192.168.10.13"))
    private val admin = Fixtures.context(
        "garage-admin",
        roles = Fixtures.roles(TalosRole.ADMIN),
        endpoints = listOf("garage.example.invalid"),
    )
    private val operator = Fixtures.context(
        "basement",
        roles = Fixtures.roles(TalosRole.OPERATOR, TalosRole.READER),
        issues = listOf(ImportIssue.CERTIFICATE_EXPIRED, ImportIssue.ALREADY_IMPORTED),
    )
    private val broken = Fixtures.context("old-laptop", issues = listOf(ImportIssue.KEY_MISMATCH))
    private val noRole = Fixtures.context("custom", roles = TalosRoles(emptySet(), listOf("system:masters")))
    private val libraryWriter = Fixtures.context(
        "library",
        roles = Fixtures.roles(TalosRole.READER, TalosRole.CONTENT_LIBRARY_WRITER),
    )
    private val unknownRole = Fixtures.context(
        "newer-talos",
        roles = TalosRoles(setOf(TalosRole.READER), listOf("os:future:writer")),
    )

    val source = AddClusterState()
    val sourceFailed = AddClusterState(failure = TalosFailure.InvalidTalosconfig("expected a mapping at line 1"))

    /** What a lock left of an import of three. */
    val importCutSome = AddClusterState(importCut = ImportCut(stored = listOf("homelab", "garage-admin"), notStored = listOf("basement")))
    val importCutNone = AddClusterState(importCut = ImportCut(stored = emptyList(), notStored = listOf("homelab")))
    val importCutAll = AddClusterState(importCut = ImportCut(stored = listOf("homelab"), notStored = emptyList()))

    /** Each reason a scan gives no talosconfig. */
    fun scanRefused(notice: ScanNotice) = AddClusterState(scanNotice = notice)

    /** The contexts of a scanned talosconfig, with the reminder to close the QR code. */
    val contextsScanned = AddClusterState(
        step = AddClusterStep.CONTEXTS,
        contexts = listOf(homelab),
        selected = setOf("homelab"),
        scanned = true,
    )
    val contexts = AddClusterState(
        step = AddClusterStep.CONTEXTS,
        contexts = listOf(admin, homelab, broken, operator),
        selected = setOf("homelab"),
    )

    /** Two addresses in one entry of `nodes`, as `talosctl -n` takes them. */
    val contextsBadNode = AddClusterState(
        step = AddClusterStep.CONTEXTS,
        contexts = listOf(
            Fixtures.context("basement", issues = listOf(ImportIssue.BAD_ENDPOINT)).copy(badEntries = listOf("10.0.0.2,10.0.0.3")),
            homelab,
        ),
        selected = setOf("homelab"),
    )

    /** An Omni talosconfig with a context that has a client certificate beside it. */
    val contextsOmni = AddClusterState(
        step = AddClusterStep.CONTEXTS,
        contexts = listOf(Fixtures.omniContext(), homelab),
        selected = setOf("homelab"),
    )
    val reviewReader = AddClusterState(step = AddClusterStep.REVIEW, contexts = listOf(homelab), selected = setOf("homelab"))

    /** Endpoints written as URLs, one without a port (443) and one with apid's, beside a plain one. */
    val reviewUrlEndpoint = Fixtures.context(
        "behind-proxy",
        endpoints = listOf("https://talos.example.invalid", "https://[2001:db8:20::11]:50000/", "192.168.10.11"),
    ).let { AddClusterState(step = AddClusterStep.REVIEW, contexts = listOf(it), selected = setOf(it.name)) }
    val reviewMixed = AddClusterState(
        step = AddClusterStep.REVIEW,
        contexts = listOf(admin, operator, noRole),
        selected = setOf("garage-admin", "basement", "custom"),
    )

    /** A role of Talos 1.15 that may write, and one poctos does not know, each beside os:reader. */
    val contextsRoles = AddClusterState(
        step = AddClusterStep.CONTEXTS,
        contexts = listOf(homelab, libraryWriter, unknownRole, noRole),
        selected = setOf("homelab"),
    )
    val reviewRoles = AddClusterState(
        step = AddClusterStep.REVIEW,
        contexts = listOf(libraryWriter, unknownRole),
        selected = setOf("library", "newer-talos"),
    )

    /**
     * A certificate made by hand: a role with a line break (refused), an admin role behind a blank beside names that
     * look like others, and a role that writes and reads nothing.
     */
    private val lineBreak = Fixtures.context(
        "line-break",
        roles = TalosRoles(setOf(TalosRole.READER), listOf("custom\nos:admin")),
        issues = listOf(ImportIssue.BAD_ROLE_NAME),
    )
    private val disguised = Fixtures.context(
        "disguised",
        roles = TalosRoles.fromOrganizations(
            listOf(" os:admin", "custom, os:reader", "\u2800") + List(2) { "x".repeat(64) + it } + List(40) { "team-$it" },
        ),
    )
    private val metaWriter = Fixtures.context("meta", roles = Fixtures.roles(TalosRole.META_WRITER))
    val contextsHandMade = AddClusterState(
        step = AddClusterStep.CONTEXTS,
        contexts = listOf(lineBreak, disguised, metaWriter),
        selected = setOf("disguised"),
    )
    val reviewHandMade = AddClusterState(
        step = AddClusterStep.REVIEW,
        contexts = listOf(disguised, metaWriter),
        selected = setOf("disguised", "meta"),
    )
}
