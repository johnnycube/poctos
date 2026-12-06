package io.github.johnnycube.poctos.app

import io.github.johnnycube.poctos.domain.port.ClusterSessionFactory

/**
 * What the release build adds to the graph: nothing: the gateway's session factory is used as it is. No demo clusters and
 * no fakes; `domain-testing` is not on this classpath, and build-logic fails any release configuration that reaches it.
 * The debug build's counterpart in `src/debug` has the same members.
 */
internal object BuildVariant {
    fun clusterSessionFactory(gateway: ClusterSessionFactory): ClusterSessionFactory = gateway

    fun onCreate(application: PoctosApplication) = Unit
}
