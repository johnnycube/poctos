package io.github.johnnycube.poctos.feature.machines

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.johnnycube.poctos.domain.model.CertificateKind
import io.github.johnnycube.poctos.domain.model.CertificateNotice
import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.status.ClusterHealthReport
import io.github.johnnycube.poctos.domain.status.HealthFinding
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.domain.status.VersionShare
import io.github.johnnycube.poctos.feature.machines.resources.Res
import io.github.johnnycube.poctos.feature.machines.resources.health_asking
import io.github.johnnycube.poctos.feature.machines.resources.health_changed
import io.github.johnnycube.poctos.feature.machines.resources.health_etcd_healthy
import io.github.johnnycube.poctos.feature.machines.resources.health_etcd_learner
import io.github.johnnycube.poctos.feature.machines.resources.health_etcd_member_not_seen
import io.github.johnnycube.poctos.feature.machines.resources.health_etcd_members_not_asked
import io.github.johnnycube.poctos.feature.machines.resources.health_etcd_no_leader
import io.github.johnnycube.poctos.feature.machines.resources.health_etcd_no_leader_lasting
import io.github.johnnycube.poctos.feature.machines.resources.health_etcd_not_asked
import io.github.johnnycube.poctos.feature.machines.resources.health_etcd_not_healthy
import io.github.johnnycube.poctos.feature.machines.resources.health_etcd_quorum
import io.github.johnnycube.poctos.feature.machines.resources.health_etcd_quorum_partial
import io.github.johnnycube.poctos.feature.machines.resources.health_etcd_quorum_unknown
import io.github.johnnycube.poctos.feature.machines.resources.health_finding_of
import io.github.johnnycube.poctos.feature.machines.resources.health_finding_of_cluster
import io.github.johnnycube.poctos.feature.machines.resources.health_healthy
import io.github.johnnycube.poctos.feature.machines.resources.health_machine
import io.github.johnnycube.poctos.feature.machines.resources.health_machine_unreachable
import io.github.johnnycube.poctos.feature.machines.resources.health_machines_ready
import io.github.johnnycube.poctos.feature.machines.resources.health_no_control_plane
import io.github.johnnycube.poctos.feature.machines.resources.health_show_all
import io.github.johnnycube.poctos.feature.machines.resources.health_show_all_findings
import io.github.johnnycube.poctos.feature.machines.resources.health_show_fewer
import io.github.johnnycube.poctos.feature.machines.resources.health_show_fewer_findings
import io.github.johnnycube.poctos.feature.machines.resources.health_title
import io.github.johnnycube.poctos.feature.machines.resources.notice_ca_expired
import io.github.johnnycube.poctos.feature.machines.resources.notice_ca_expires
import io.github.johnnycube.poctos.feature.machines.resources.notice_ca_of
import io.github.johnnycube.poctos.feature.machines.resources.notice_certificate_expired
import io.github.johnnycube.poctos.feature.machines.resources.notice_certificate_expires
import io.github.johnnycube.poctos.feature.machines.resources.notice_certificate_of
import io.github.johnnycube.poctos.feature.machines.resources.notice_unusable_entries
import io.github.johnnycube.poctos.feature.machines.resources.notice_unusable_entries_of
import io.github.johnnycube.poctos.feature.machines.resources.notice_version_skew
import io.github.johnnycube.poctos.feature.machines.resources.notice_version_skew_item
import io.github.johnnycube.poctos.feature.machines.resources.notice_version_skew_of
import io.github.johnnycube.poctos.ui.chips.TextAction
import io.github.johnnycube.poctos.ui.chips.focusRing
import io.github.johnnycube.poctos.ui.failure.failureText
import io.github.johnnycube.poctos.ui.failure.machineName
import io.github.johnnycube.poctos.ui.icons.PoctosIcons
import io.github.johnnycube.poctos.ui.keys.focusPlace
import io.github.johnnycube.poctos.ui.spoken.spokenAs
import io.github.johnnycube.poctos.ui.spoken.spokenLine
import io.github.johnnycube.poctos.ui.status.StatusBadge
import io.github.johnnycube.poctos.ui.status.StatusGlyph
import io.github.johnnycube.poctos.ui.status.statusWord
import io.github.johnnycube.poctos.ui.text.ExpandableUntrustedText
import io.github.johnnycube.poctos.ui.text.foldButton
import io.github.johnnycube.poctos.ui.text.scaledLikeText
import io.github.johnnycube.poctos.ui.theme.Dimensions
import io.github.johnnycube.poctos.ui.theme.PoctosTheme
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Instant

object NoticeTags {
    const val NOTICES = "members-notices"
    const val HEALTH = "members-health"
    const val UNUSABLE_ENTRIES = "members-unusable-entries"
    const val SKEW = "members-version-skew"
    const val SHOW_ALL_FINDINGS = "members-health-show-all"

    fun certificate(kind: CertificateKind): String = "members-certificate-${kind.name.lowercase()}"

    /** What every [finding] and its place starts with: they are no rows of the list, but stand in its notices. */
    const val FINDING = "members-health-finding-"

    fun finding(index: Int): String = "$FINDING$index"

    /**
     * What the line of [finding] about the machine [id] is remembered by, [id] the key of its row: findings sort worst first, so after a refresh its index
     * may be another's. A saved name, so it holds no word of the machine.
     */
    internal fun place(finding: HealthFinding, id: String): String = "$FINDING${finding::class.simpleName}-$id"
}

/**
 * A notice folds only past this: our own sentences, such as a certificate's date and what to do, fit it whole even at
 * twice the font size on a 320 dp phone; only a long failure from a node folds.
 */
private const val NOTICE_LINES = 6

/** How many findings show before **Show all**: enough for one machine's trouble, short enough to leave the rows room. */
private const val FINDINGS_SHOWN = 3

/**
 * What the member list says about the cluster above its machines: certificates that expire, unusable nodes, a version skew, the
 * cluster's health and the way to the same cluster in pock8s. Each by glyph and word; every text from the cluster
 * through `UntrustedText`. [onOpen]: a finding of one machine was tapped, with the focus place of its line.
 */
@Composable
internal fun ClusterNotices(
    state: MembersState,
    modifier: Modifier = Modifier,
    onOpenPock8s: () -> Unit = {},
    onOpen: (ClusterMember, String) -> Unit = { _, _ -> },
) {
    val health = state.health
    Column(
        modifier.fillMaxWidth().testTag(NoticeTags.NOTICES).padding(horizontal = Dimensions.ScreenInset, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        state.certificates.forEach { notice ->
            NoticeLine(
                if (notice.expired) HealthState.FAILED else HealthState.WARNING,
                certificateText(notice),
                stringResource(
                    when (notice.kind) {
                        CertificateKind.CLIENT -> Res.string.notice_certificate_of
                        CertificateKind.CA -> Res.string.notice_ca_of
                    },
                ),
                Modifier.testTag(NoticeTags.certificate(notice.kind)),
            )
        }
        if (state.unusableEntries.isNotEmpty()) {
            val entries = state.unusableEntries.joinToString(", ") { "“$it”" }
            NoticeLine(
                HealthState.WARNING,
                stringResource(Res.string.notice_unusable_entries, entries),
                stringResource(Res.string.notice_unusable_entries_of),
                Modifier.testTag(NoticeTags.UNUSABLE_ENTRIES),
            )
        }
        if (state.versionSkew.isNotEmpty()) {
            NoticeLine(
                HealthState.WARNING,
                versionSkewText(state.versionSkew),
                stringResource(Res.string.notice_version_skew_of),
                Modifier.testTag(NoticeTags.SKEW),
            )
        }
        if (health != null) HealthBlock(health, state, onOpen)
        state.shownBridge?.let { Pock8sBridgeBlock(it, onOpenPock8s) }
    }
}

/**
 * A notice: the glyph of its state and its sentence, one stop for a screen reader that says the state too. With [onOpen] it is a
 * button as a machine's row is, with the row's chevron; a notice without one must not look as if it led anywhere. [of] is what a
 * long one's "Show all" belongs to.
 */
@Composable
private fun NoticeLine(state: HealthState, text: String, of: String, modifier: Modifier = Modifier, onOpen: (() -> Unit)? = null) {
    val word = statusWord(state)
    val target = if (onOpen == null) {
        Modifier
    } else {
        Modifier
            .bleed(Dimensions.ScreenInset)
            .focusRing(PoctosTheme.colors.accent, RectangleShape, outset = 0.dp)
            .clickable(role = Role.Button, onClick = onOpen)
            .heightIn(min = Dimensions.MinTouchTarget)
            .padding(horizontal = Dimensions.ScreenInset, vertical = 4.dp)
    }
    Row(
        modifier.fillMaxWidth().then(target).semantics(mergeDescendants = true) { stateDescription = word },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = if (onOpen == null) Alignment.Top else Alignment.CenterVertically,
    ) {
        StatusGlyph(state, Modifier.padding(top = 2.dp))
        ExpandableUntrustedText(
            text,
            modifier = Modifier.weight(1f),
            collapsedLines = NOTICE_LINES,
            of = of,
            style = MaterialTheme.typography.bodyMedium,
            color = PoctosTheme.colors.text,
        )
        if (onOpen != null) {
            Icon(
                PoctosIcons.ChevronRight,
                contentDescription = null,
                tint = PoctosTheme.colors.textMuted,
                modifier = Modifier.size(18.dp.scaledLikeText()),
            )
        }
    }
}

@Composable
private fun machinesReady(health: ClusterHealthReport): String =
    stringResource(Res.string.health_machines_ready, health.ready.toString(), health.machines.toString())

/**
 * What the last answers say of the cluster, for a screen reader that is elsewhere on the screen ([RefreshAnswer]): its
 * state and how many machines are ready. The findings with the machines' own words stay to be read.
 */
@Composable
internal fun healthVerdict(state: MembersState): Verdict {
    state.failure?.let { return failedVerdict(it) }
    val health = state.health ?: return Verdict("", null)
    // With the machines that do not answer and how many are ready: one that goes silent, or answers but is no longer ready,
    // is news also where the cluster warned already.
    val silent = state.rows.filter { it.status is NodeStatus.Failed }.map { it.member.node }.sorted()
    return Verdict(
        "${health.state.name} ${health.ready} $silent",
        stringResource(Res.string.health_changed, statusWord(health.state), machinesReady(health)),
    )
}

@Composable
internal fun HealthBlock(health: ClusterHealthReport, state: MembersState, onOpen: (ClusterMember, String) -> Unit) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().testTag(NoticeTags.HEALTH), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(Res.string.health_title),
            style = MaterialTheme.typography.titleSmall,
            color = PoctosTheme.colors.textMuted,
            modifier = Modifier.semantics { heading() },
        )
        StatusBadge(
            health.state,
            reason = if (health.state == HealthState.HEALTHY) stringResource(Res.string.health_healthy) else null,
            style = MaterialTheme.typography.bodyMedium,
            // The app's own sentence, in a pane of any width: it wraps.
            reasonLines = NOTICE_LINES,
        )
        val counts = listOfNotNull(
            machinesReady(health),
            if (health.etcdHealthy != null && health.etcdVoting != null) {
                stringResource(Res.string.health_etcd_healthy, health.etcdHealthy.toString(), health.etcdVoting.toString())
            } else {
                null
            },
            if (health.asking > 0) stringResource(Res.string.health_asking, health.asking.toString()) else null,
        ).joinToString(" · ")
        Text(
            counts,
            style = MaterialTheme.typography.bodySmall,
            color = PoctosTheme.colors.textMuted,
            modifier = Modifier.spokenAs(spokenLine(counts)),
        )
        val shown = if (showAll) health.findings else health.findings.take(FINDINGS_SHOWN)
        shown.forEachIndexed { index, finding ->
            // Two machines of one name: the finding does not say which, so it opens neither.
            val row = finding.machine?.let { name -> state.rows.indices.filter { state.rows[it].member.hostname == name }.singleOrNull() }
            val tag = NoticeTags.finding(index)
            val of = finding.machine?.let { stringResource(Res.string.health_finding_of, spoken(machineName(it))) }
                ?: stringResource(Res.string.health_finding_of_cluster)
            if (row == null) {
                NoticeLine(finding.state, findingText(finding), of, Modifier.testTag(tag))
            } else {
                val member = state.rows[row].member
                val place = NoticeTags.place(finding, state.rowKeys[row])
                NoticeLine(finding.state, findingText(finding), of, Modifier.focusPlace(tag, key = place)) { onOpen(member, place) }
            }
        }
        if (health.findings.size > FINDINGS_SHOWN) {
            val count = health.findings.size.toString()
            val toggle = { showAll = !showAll }
            val name = if (showAll) {
                stringResource(Res.string.health_show_fewer_findings)
            } else {
                stringResource(Res.string.health_show_all_findings, count)
            }
            TextAction(
                if (showAll) stringResource(Res.string.health_show_fewer) else stringResource(Res.string.health_show_all, count),
                toggle,
                Modifier.testTag(NoticeTags.SHOW_ALL_FINDINGS).foldButton(name, showAll, toggle),
            )
        }
    }
}

@Composable
private fun findingText(finding: HealthFinding): String = when (finding) {
    is HealthFinding.MachineNotReady ->
        stringResource(Res.string.health_machine, machineName(finding.hostname), finding.verdict.reason ?: statusWord(finding.state))
    is HealthFinding.MachineUnreachable -> stringResource(Res.string.health_machine_unreachable, machineName(finding.hostname))
    is HealthFinding.MachineNotAsked -> stringResource(
        Res.string.health_machine,
        machineName(finding.hostname),
        failureText(finding.failure),
    )
    is HealthFinding.EtcdNotHealthy -> finding.verdict.reason?.let {
        stringResource(Res.string.health_etcd_not_healthy, machineName(finding.hostname), it)
    } ?: stringResource(Res.string.health_etcd_learner, machineName(finding.hostname))
    is HealthFinding.EtcdNoLeader -> stringResource(
        if (finding.lasting) Res.string.health_etcd_no_leader_lasting else Res.string.health_etcd_no_leader,
        machineName(finding.hostname),
    )
    is HealthFinding.EtcdMemberNotSeen -> stringResource(Res.string.health_etcd_member_not_seen, finding.name)
    HealthFinding.NoControlPlane -> stringResource(Res.string.health_no_control_plane)
    is HealthFinding.EtcdNotAsked -> stringResource(
        Res.string.health_etcd_not_asked,
        machineName(finding.hostname),
        failureText(finding.failure),
    )
    is HealthFinding.EtcdMembersNotAsked ->
        stringResource(Res.string.health_etcd_members_not_asked, machineName(finding.hostname), failureText(finding.failure))
    is HealthFinding.EtcdQuorumLost -> if (finding.notAnswered > 0) {
        stringResource(Res.string.health_etcd_quorum_partial, finding.answered.toString(), finding.notAnswered.toString())
    } else {
        stringResource(Res.string.health_etcd_quorum, finding.answered.toString())
    }
    is HealthFinding.EtcdQuorumUnknown ->
        stringResource(Res.string.health_etcd_quorum_unknown, finding.notAnswered.toString(), finding.controlPlanes.toString())
}

@Composable
private fun certificateText(notice: CertificateNotice): String = stringResource(
    when (notice.kind) {
        CertificateKind.CLIENT -> if (notice.expired) Res.string.notice_certificate_expired else Res.string.notice_certificate_expires
        CertificateKind.CA -> if (notice.expired) Res.string.notice_ca_expired else Res.string.notice_ca_expires
    },
    isoDate(notice.notAfter),
)

@Composable
private fun versionSkewText(shares: List<VersionShare>): String = stringResource(
    Res.string.notice_version_skew,
    shares.map { stringResource(Res.string.notice_version_skew_item, it.version, it.members.toString()) }.joinToString(", "),
)

/** ISO date in UTC, as Home shows it: unambiguous in every locale, and what talosctl and openssl show. */
internal fun isoDate(instant: Instant): String = instant.toString().take(10)
