package io.github.johnnycube.poctos.feature.logs

import io.github.johnnycube.poctos.domain.usecase.cluster.RequestLocalNetworkAccess
import io.github.johnnycube.poctos.domain.usecase.lock.WhileUnlocked
import io.github.johnnycube.poctos.domain.usecase.logs.FollowLog
import io.github.johnnycube.poctos.domain.usecase.machine.ObserveReloads

/** The use cases behind the log viewer. One holder, so the composition root passes them at once. */
class LogsUseCases(
    val followLog: FollowLog,
    val observeReloads: ObserveReloads,
    val requestLocalNetworkAccess: RequestLocalNetworkAccess,
    val whileUnlocked: WhileUnlocked,
)
