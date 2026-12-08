package io.github.johnnycube.poctos.feature.shell

import io.github.johnnycube.poctos.domain.usecase.cluster.CheckCertificates
import io.github.johnnycube.poctos.domain.usecase.cluster.ObserveClusters
import io.github.johnnycube.poctos.domain.usecase.cluster.RemoveCluster

/** The use cases behind the shell and Home. One holder, so the composition root passes them in one go. */
class ShellUseCases(
    val observeClusters: ObserveClusters,
    val removeCluster: RemoveCluster,
    val checkCertificates: CheckCertificates,
)
