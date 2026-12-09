package io.github.johnnycube.poctos.data.db

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import io.github.johnnycube.poctos.domain.model.ActionLogEntry
import io.github.johnnycube.poctos.domain.model.ActionOutcome
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.MachineActionKind
import io.github.johnnycube.poctos.domain.port.ActionLog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import kotlin.time.Instant

/**
 * The action log on the append-only `action_log` table. The schema refuses updates; the oldest rows beyond [RETENTION]
 * are trimmed on write, so a loop of writes cannot fill the disk. The schema refuses to delete any of the newest
 * [RETENTION] rows, so the limit is fixed here rather than a parameter.
 */
class SqlActionLog(
    database: PoctosDatabase,
    private val context: CoroutineContext,
) : ActionLog {
    private val queries = database.actionLogQueries

    override suspend fun append(entry: ActionLogEntry): Unit = withContext(context) {
        queries.transaction {
            queries.insert(
                at = Codecs.nanos(entry.at),
                attempt = entry.attempt,
                cluster_id = entry.cluster.value,
                cluster_name = entry.clusterName,
                roles = Codecs.list(entry.roles),
                node = entry.node,
                hostname = entry.hostname,
                action = entry.action.name,
                // The column of the upgrade's image stays in the schema of 0.6's migration; nothing writes it since Q66.
                image = null,
                outcome = entry.outcome.name,
                detail = entry.detail,
            )
            queries.trim(RETENTION.toLong())
        }
    }

    override fun observeLatestSent(cluster: ClusterId, node: String): Flow<List<ActionLogEntry>> =
        queries.selectLatestSent(cluster.value, node).asFlow().mapToList(context).map { rows -> rows.mapNotNull(::entry) }

    override suspend fun sentSince(cluster: ClusterId, node: String, since: Instant): List<ActionLogEntry> = withContext(context) {
        queries.selectSentSince(cluster.value, node, Codecs.nanos(since)).executeAsList().mapNotNull(::entry)
    }

    /** Every row, oldest first: for tests and a later export. */
    suspend fun all(): List<ActionLogEntry> = withContext(context) { queries.selectAll().executeAsList().mapNotNull(::entry) }

    /**
     * An unknown outcome reads as UNKNOWN: an odd row never looks safer than what happened. A row of an action poctos no
     * longer makes is left out: the schema of 0.6's migration still allows `UPGRADE`, which only a development build
     * before the owner took the upgrade out (Q66, 8 December 2026) wrote; no release has the action log.
     */
    private fun entry(row: Action_log): ActionLogEntry? = ActionLogEntry(
        at = Codecs.instant(row.at),
        attempt = row.attempt,
        cluster = ClusterId(row.cluster_id),
        clusterName = row.cluster_name,
        roles = Codecs.list(row.roles),
        node = row.node,
        hostname = row.hostname,
        action = MachineActionKind.entries.firstOrNull { it.name == row.action } ?: return null,
        outcome = Codecs.enumOr(row.outcome, ActionOutcome.UNKNOWN),
        detail = row.detail,
    )

    companion object {
        /** Years of normal use, as in pock8s. The trigger `action_log_keeps_recent` repeats it. */
        const val RETENTION: Int = 5_000
    }
}
