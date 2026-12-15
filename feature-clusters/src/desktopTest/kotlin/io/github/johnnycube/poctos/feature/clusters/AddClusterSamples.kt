package io.github.johnnycube.poctos.feature.clusters

import io.github.johnnycube.poctos.domain.model.ImportIssue
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.model.TalosRole
import io.github.johnnycube.poctos.domain.model.TalosRoles
import io.github.johnnycube.poctos.domain.testing.Fixtures

internal object AddClusterSamples {
    private val homelab = Fixtures.context("homelab", endpoints = listOf("192.168.10.11", "192.168.10.12", "192.168.10.13"))
    private val admin = Fixtures.context("edge-admin", roles = Fixtures.roles(TalosRole.ADMIN), endpoints = listOf("edge.example.invalid"))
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

    /** P2-4: each reason a scan gives no talosconfig. */
    fun scanRefused(notice: ScanNotice) = AddClusterState(scanNotice = notice)

    /** P2-4: the contexts of a scanned talosconfig, with the reminder to close the QR code. */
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
    /** P2-11: an Omni talosconfig with a context that has a client certificate beside it. */
    val contextsOmni = AddClusterState(
        step = AddClusterStep.CONTEXTS,
        contexts = listOf(Fixtures.omniContext(), homelab),
        selected = setOf("homelab"),
    )
    val reviewReader = AddClusterState(step = AddClusterStep.REVIEW, contexts = listOf(homelab), selected = setOf("homelab"))
    /** P2-11, Q145: endpoints written as URLs, one without a port (443) and one with apid's, beside a plain one. */
    val reviewUrlEndpoint = Fixtures.context(
        "behind-proxy",
        endpoints = listOf("https://talos.example.invalid", "https://[2001:db8:20::11]:50000/", "192.168.10.11"),
    ).let { AddClusterState(step = AddClusterStep.REVIEW, contexts = listOf(it), selected = setOf(it.name)) }
    val reviewMixed = AddClusterState(
        step = AddClusterStep.REVIEW,
        contexts = listOf(admin, operator, noRole),
        selected = setOf("edge-admin", "basement", "custom"),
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
}
