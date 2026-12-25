package io.github.johnnycube.poctos.feature.shell

import io.github.johnnycube.poctos.domain.usecase.cluster.AcknowledgeClusterListLoss
import io.github.johnnycube.poctos.domain.usecase.cluster.AddDemoCluster
import io.github.johnnycube.poctos.domain.usecase.cluster.CheckCertificates
import io.github.johnnycube.poctos.domain.usecase.cluster.ObserveClusterListLoss
import io.github.johnnycube.poctos.domain.usecase.cluster.ObserveClusters
import io.github.johnnycube.poctos.domain.usecase.cluster.RemoveCluster
import io.github.johnnycube.poctos.domain.usecase.write.ObserveWriteWindows

/** The use cases behind the shell and Home. One holder, so the composition root passes them in one go. */
class ShellUseCases(
    val observeClusters: ObserveClusters,
    val removeCluster: RemoveCluster,
    val checkCertificates: CheckCertificates,
    val observeWriteWindows: ObserveWriteWindows,
    val observeClusterListLoss: ObserveClusterListLoss,
    val acknowledgeClusterListLoss: AcknowledgeClusterListLoss,
    val addDemoCluster: AddDemoCluster,
)
