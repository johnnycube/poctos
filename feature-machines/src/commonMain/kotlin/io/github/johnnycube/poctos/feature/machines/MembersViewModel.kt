package io.github.johnnycube.poctos.feature.machines

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.johnnycube.poctos.domain.model.CertificateNotice
import io.github.johnnycube.poctos.domain.model.ClusterId
import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.EtcdMember
import io.github.johnnycube.poctos.domain.model.EtcdMemberStatus
import io.github.johnnycube.poctos.domain.model.KubernetesApi
import io.github.johnnycube.poctos.domain.model.ListSort
import io.github.johnnycube.poctos.domain.model.Outcome
import io.github.johnnycube.poctos.domain.model.SortedList
import io.github.johnnycube.poctos.domain.model.TalosFailure
import io.github.johnnycube.poctos.domain.status.ClusterHealth
import io.github.johnnycube.poctos.domain.status.ClusterHealthReport
import io.github.johnnycube.poctos.domain.status.HealthState
import io.github.johnnycube.poctos.domain.status.HealthVerdict
import io.github.johnnycube.poctos.domain.status.NoLeaderWatch
import io.github.johnnycube.poctos.domain.status.TalosHealth
import io.github.johnnycube.poctos.domain.status.VersionShare
import io.github.johnnycube.poctos.domain.status.VersionSkew
import io.github.johnnycube.poctos.navigation.Navigator
import io.github.johnnycube.poctos.navigation.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.ComparableTimeMark
import kotlin.time.TimeSource

/** The status of one machine in the list: still asked, answered, or failed on its own. */
@Immutable
sealed interface NodeStatus {
    data object Loading : NodeStatus

    data class Known(val verdict: HealthVerdict) : NodeStatus

    data class Failed(val failure: TalosFailure) : NodeStatus

    /** The state its glyph shows: a node that cannot be reached is unknown, one that refused is failed. None while asked. */
    val shownState: HealthState?
        get() = when (this) {
            Loading -> null
            is Known -> verdict.state
            is Failed -> if (failure.gaveNoAnswer) HealthState.UNKNOWN else HealthState.FAILED
        }

    /** Whether the machine said something; a refusal is an answer too. */
    val isAnswer: Boolean get() = this is Known || (this is Failed && !failure.gaveNoAnswer)
}

/** [outdated]: a refresh of the list failed since [status] came, and this machine has not answered again. */
@Immutable
data class MemberRow(val member: ClusterMember, val status: NodeStatus, val outdated: Boolean = false)

@Immutable
data class MembersState(
    /** No answer yet: the skeleton shows. */
    val loading: Boolean = true,
    /** A refresh runs over a list already shown: the list stays as it is. */
    val refreshing: Boolean = false,
    /** How many refreshes ended, with an answer or a failure: which one the screen shows. */
    val answers: Int = 0,
    val rows: List<MemberRow> = emptyList(),
    /** The member list itself failed. Each machine's own status failure stays on its row. */
    val failure: TalosFailure? = null,
    /** The machine open beside the list on wide windows. */
    val selectedNode: String? = null,
    /** The order of [rows], chosen in the table's header or the sort control. */
    val sort: MemberSort = MemberSort(),
    /** "Every 30 s": the screen refreshes by itself while it is shown. */
    val autoRefresh: Boolean = false,
    /** The etcd status of each control plane node by its node, for the cluster's health; a node not in it is asked. */
    val etcd: Map<String, Outcome<EtcdMemberStatus>> = emptyMap(),
    /** The etcd member list and the control plane node it came from; null while asked or without a control plane. */
    val etcdMembers: Pair<ClusterMember, Outcome<List<EtcdMember>>>? = null,
    /** The control plane nodes whose etcd status in [etcd] came in this poll; the others' are from the poll before. */
    val etcdFresh: Set<String> = emptySet(),
    /** Whether no etcd member has had a leader for longer than an election takes, judged on fresh answers only. */
    val noLeader: NoLeaderWatch = NoLeaderWatch(),
    /** The client certificate or the CA of the talosconfig inside the warning period or expired. */
    val certificates: List<CertificateNotice> = emptyList(),
    /** Entries of the stored talosconfig's `endpoints` and `nodes` that name no machine, which an older import let through. Untrusted text. */
    val unusableEntries: List<String> = emptyList(),
    /**
     * How old the answers on the screen are: when the list came of which every machine and etcd answered or failed since, so
     * no status without a mark of its own ([MemberRow.outdated]) is older. Null before the first list.
     */
    val answeredAt: ComparableTimeMark? = null,
    /** The way to the same cluster in pock8s; null until the device and the cluster have been asked, and for the demo cluster. */
    val bridge: Pock8sBridge? = null,
) {
    /** Whether [row] shows an answer from before a refresh that failed, which must not read as the state of now. */
    fun isOutdated(row: MemberRow): Boolean = row.outdated || failure != null

    /** [bridge] above machines only: a list without any says why it is empty, and has no cluster to open. */
    val shownBridge: Pock8sBridge? get() = bridge?.takeIf { rows.isNotEmpty() }

    /**
     * The cluster's health from the answers so far. A machine still asked, also one whose answer is from before a refresh
     * that failed ([MemberRow.outdated]), counts as neither healthy nor a finding, so one machine out of reach never holds back the others. Null while there are no rows, and while the
     * member list itself failed: the rows are then the last answer, and a verdict on them would say the cluster is as
     * it was. Worked out once per state, when first read: the screen reads only the newest of many quick updates.
     */
    val health: ClusterHealthReport? by lazy(LazyThreadSafetyMode.PUBLICATION) { judge() }

    /**
     * What each of [rows] is known by in the list and as the place the focus comes back to. The id is a node's text: it may be there
     * twice, or be the name of another item of the list. Two machines of one id are told apart by what opens them, not by their
     * order, which a refresh or the sort changes.
     */
    val rowKeys: List<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val ids = rows.groupingBy { it.member.id }.eachCount()
        uniqueKeys(rows) { (member) ->
            "member:${member.id}" + if (ids.getValue(member.id) > 1) "/${member.node}/${member.hostname}" else ""
        }
    }

    /** The Talos versions when the members run more than one, from what discovery says of each. Once, as [health]. */
    val versionSkew: List<VersionShare> by lazy(LazyThreadSafetyMode.PUBLICATION) { VersionSkew.of(rows.map { it.member }) }

    private fun judge(): ClusterHealthReport? = if (rows.isEmpty() || failure != null) {
        null
    } else {
        ClusterHealth.of(
            members = rows.map { it.member },
            machines = rows.mapNotNull { row ->
                when (val status = row.status.takeUnless { row.outdated }) {
                    null, NodeStatus.Loading -> null
                    is NodeStatus.Known -> row.member.node to Outcome.Success(status.verdict)
                    is NodeStatus.Failed -> row.member.node to Outcome.Failure(status.failure)
                }
            }.toMap(),
            etcd = etcd,
            etcdMembers = etcdMembers,
            noLeaderLasting = noLeader.lasting,
        )
    }

    /**
     * Whether "Every 30 s" asks again now: it polls on through failures of the connection, since a node that
     * reboots comes back, and pauses only when the list failed with what asking again repeats until something changes
     * ([TalosFailure.repeatsUntilFixed]): every endpoint refused for the TLS version, every endpoint's certificate lacks
     * its name, or the node refused the client certificate. A refresh by hand always asks.
     */
    val polls: Boolean get() = autoRefresh && failure?.repeatsUntilFixed != true

    /** The choice is on, but the screen does not ask now: it says so. */
    val autoRefreshPaused: Boolean get() = autoRefresh && !polls
}

sealed interface MembersIntent {
    data object Refresh : MembersIntent

    /** "Every 30 s" asking again: not while the last load still runs ([ScreenLoad]), and never where the Kubernetes API is. */
    data object Poll : MembersIntent

    data class Open(val member: ClusterMember) : MembersIntent

    /** Sort by [column]; the column it is already sorted by turns around. */
    data class SortBy(val column: MemberColumn) : MembersIntent

    data class AutoRefresh(val on: Boolean) : MembersIntent

    /** The failure's own action: local network access. */
    data object Resolve : MembersIntent

    /** Open pock8s, at this cluster when its address is known. */
    data object OpenInPock8s : MembersIntent
}

/**
 * The machines of one cluster. The list comes from discovery, on the first node that answers; then every machine is
 * asked for its own status, all at once, each answer on its own row, and every control plane node for its etcd status,
 * for the cluster's health, with the etcd member list of the first one that answers it. A node that does not answer
 * shows its failure on its row and nothing else is held back. The certificate notices and the version skew need no
 * call of their own.
 *
 * Loads again by itself after an unlock or a granted permission (the sessions' revision), while the list is on the
 * stack ([loadOnReloads]). The sort and the auto refresh choice are kept in [savedState], so rotation, resizing and
 * process death keep them, and a lock too: the lock removes the screen, not this ViewModel. The sort is also stored per
 * cluster, so a restart of the app opens the list in the order last chosen; the saved state, when there is one,
 * is the newer of the two. The selection is the machine on the drill stack.
 *
 * Where the cluster's Kubernetes API is, for the link to pock8s, is asked once a visit: the cluster's endpoint
 * hardly ever changes, and a refresh every 30 seconds need not ask for it. A visit starts with the screen, with its return
 * to the stack and after an unlock; a manual refresh asks again only while no address was found. What pock8s the device
 * has is looked up at every load, which costs no call, before the rows show.
 */
class MembersViewModel(
    val cluster: ClusterId,
    private val useCases: MachineUseCases,
    private val navigator: Navigator,
    private val savedState: SavedStateHandle = SavedStateHandle(),
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    /** Monotonic, for how long no etcd member has had a leader ([NoLeaderWatch]); the user's clock may jump. */
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
    /** For the age of the answers: a clock that counts deep sleep, as a phone left in a pocket does not stop the cluster. */
    private val ageSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) : ViewModel(scope) {
    private val mutableState = MutableStateFlow(MembersState(autoRefresh = savedState.get<Boolean>(AUTO_REFRESH) == true))
    private val sort = MutableStateFlow(restoreSort() ?: MemberSort())
    private val loads = ScreenLoad(viewModelScope, ::load)

    /** Set by the user's first choice, so a stored order that arrives later never replaces it. */
    private var chosen = false

    /** The last store of the order: each waits for the one before, so quick taps reach the database in their order. */
    private var storeJob: Job? = null

    /** This visit still has to ask where the Kubernetes API is: set by its start, and kept by a list that fails. */
    private var addressDue = true
    private var openJob: Job? = null

    val state: StateFlow<MembersState> = combine(mutableState, sort, navigator.stack) { state, sort, stack ->
        state.copy(
            rows = sort.sorted(state.rows),
            sort = sort,
            selectedNode = (stack.top as? Route.Machine)?.takeIf { it.cluster == cluster }?.node,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, mutableState.value.copy(sort = sort.value))

    init {
        if (savedState.get<String>(SORT_COLUMN) == null) viewModelScope.launch { restoreStoredSort() }
        viewModelScope.launch { loadOnReloads(useCases.observeReloads(), navigator.stack, Route.Members(cluster)) { visit() } }
    }

    fun onIntent(intent: MembersIntent) {
        when (intent) {
            MembersIntent.Refresh -> {
                // Asked again only while nothing was found: an API server that stands in is an answer.
                if (mutableState.value.bridge?.api == KubernetesApi.Unknown) addressDue = true
                loads.restart()
            }
            MembersIntent.Poll -> loads.poll()
            is MembersIntent.Open -> open(intent.member)
            is MembersIntent.SortBy -> {
                chosen = true
                sort.update { it.by(intent.column) }
                saveSort()
                val stored = ListSort(sort.value.column.name, sort.value.descending)
                val before = storeJob
                storeJob = viewModelScope.launch {
                    before?.join()
                    useCases.saveListSort(cluster, SortedList.MEMBERS, stored)
                }
            }
            is MembersIntent.AutoRefresh -> {
                savedState[AUTO_REFRESH] = intent.on
                mutableState.update { it.copy(autoRefresh = intent.on) }
            }
            MembersIntent.Resolve -> viewModelScope.launch { useCases.requestLocalNetworkAccess() }
            MembersIntent.OpenInPock8s -> openInPock8s()
        }
    }

    private fun visit() {
        addressDue = true
        loads.restart()
    }

    /** What the device turned out to have replaces what the row said, so a pock8s removed meanwhile is seen at the tap. */
    private fun openInPock8s() {
        val api = mutableState.value.bridge?.api ?: return
        if (openJob?.isActive == true) return
        openJob = viewModelScope.launch {
            val found = useCases.openInPock8s(api.server) ?: return@launch
            mutableState.update { it.copy(bridge = it.bridge?.copy(app = found)) }
        }
    }

    private fun restoreSort(): MemberSort? =
        MemberSort.of(savedState.get<String>(SORT_COLUMN), savedState.get<Boolean>(SORT_DESCENDING) == true)

    /** The order stored for this cluster; nothing stored, a column this build does not know or a failed read keep the default. */
    private suspend fun restoreStoredSort() {
        val stored = useCases.loadListSort(cluster, SortedList.MEMBERS) ?: return
        val restored = MemberSort.of(stored.column, stored.descending) ?: return
        if (chosen) return
        sort.value = restored
        saveSort()
    }

    private fun saveSort() {
        savedState[SORT_COLUMN] = sort.value.column.name
        savedState[SORT_DESCENDING] = sort.value.descending
    }

    private fun open(member: ClusterMember) {
        val route = Route.Machine(cluster, member.node, member.hostname, member.machineType.isControlPlane)
        if (navigator.stack.value.top is Route.Machine) navigator.replaceTop(route) else navigator.drill(route)
    }

    /** Within [MachineUseCases.whileUnlocked]: a lock cancels the load with its rows, and nothing of it lands after. */
    private suspend fun load() {
        useCases.whileUnlocked {
            val certificates = useCases.loadCertificateNotices(cluster)
            val unusable = useCases.loadUnusableEntries(cluster)
            // Also with no rows: Refresh and Retry on an empty or refused list show that they ask.
            mutableState.update { it.copy(refreshing = !it.loading, certificates = certificates, unusableEntries = unusable) }
            when (val members = useCases.loadMembers(cluster)) {
                is Outcome.Failure -> mutableState.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        answers = it.answers + 1,
                        failure = members.failure,
                        rows = it.rows.map { row -> row.copy(outdated = true) },
                    )
                }
                is Outcome.Success -> {
                    // A refresh keeps each machine's last status until its new one arrives, so rows do not flicker; one from
                    // before a refresh that failed goes on saying that it is old.
                    val listed = ageSource.markNow()
                    val previous = mutableState.value.rows.associateBy { it.member.node }
                    val nodes = members.value.map { it.node }.toSet()
                    val controlPlanes = members.value.filter { it.machineType.isControlPlane }
                    // Known before the rows show, so the block above them comes with them and pushes nothing down.
                    // The demo has no Kubernetes behind it, so its list says nothing of pock8s.
                    val app = if (members.value.isNotEmpty() && !cluster.isDemo) useCases.checkPock8s() else null
                    mutableState.update { state ->
                        state.copy(
                            loading = false,
                            failure = null,
                            // The rows begin with the statuses from before, which stay as old as they are.
                            answeredAt = state.answeredAt ?: listed,
                            rows = members.value.map { previous[it.node]?.copy(member = it) ?: MemberRow(it, NodeStatus.Loading) },
                            etcdFresh = emptySet(),
                            etcd = state.etcd.filterKeys { it in nodes },
                            etcdMembers = state.etcdMembers?.takeIf { (from, _) -> from.node in nodes },
                            bridge = app?.let { Pock8sBridge(it, state.bridge?.api) } ?: state.bridge,
                        )
                    }
                    coroutineScope {
                        launch {
                            coroutineScope {
                                members.value.forEach { member -> launch { status(member) } }
                                controlPlanes.forEach { member -> launch { etcdStatus(member, controlPlanes) } }
                                if (controlPlanes.isNotEmpty()) launch { etcdMembers(controlPlanes) }
                            }
                            // Not when this was cancelled: then some of them are still from before.
                            mutableState.update { it.copy(answeredAt = listed) }
                        }
                        if (app != null && (addressDue || mutableState.value.bridge?.api == null)) launch { address(members.value) }
                    }
                    mutableState.update { it.copy(refreshing = false, answers = it.answers + 1) }
                }
            }
        }
    }

    /**
     * One control plane node's etcd status. A voting member's fresh answer with a leader ends a [NoLeaderWatch] at once;
     * a learner's does not, since a learner never campaigns and keeps an outdated leader id for as long as no leader
     * reaches it. The last of a poll's answers tells the watch whether this poll found no leader anywhere. Answers kept
     * from the poll before never do.
     */
    private suspend fun etcdStatus(member: ClusterMember, controlPlanes: List<ClusterMember>) {
        val answer = useCases.loadEtcdStatus(cluster, member.node)
        val now = timeSource.markNow()
        mutableState.update { state ->
            val etcd = state.etcd + (member.node to answer)
            val fresh = state.etcdFresh + member.node
            val noLeader = when {
                (answer as? Outcome.Success)?.value?.let { it.leaderId != 0UL && !it.isLearner } == true ->
                    state.noLeader.leaderSeen()
                controlPlanes.all { it.node in fresh } ->
                    state.noLeader.polled(ClusterHealth.noMemberHasALeader(controlPlanes, etcd), now)
                else -> state.noLeader
            }
            state.copy(etcd = etcd, etcdFresh = fresh, noLeader = noLeader)
        }
    }

    /**
     * The member list as the first control plane node that answers it sees it, asked in discovery's order: enough to
     * count the quorum, and one node out of reach does not keep it from being counted. Asked one after the other, not
     * all at once, so a healthy cluster costs one call. When none answers, the last failure stands for all.
     */
    private suspend fun etcdMembers(controlPlanes: List<ClusterMember>) {
        var answer: Pair<ClusterMember, Outcome<List<EtcdMember>>>? = null
        for (member in controlPlanes) {
            answer = member to useCases.loadEtcdMembers(cluster, member.node)
            if (answer.second is Outcome.Success) break
        }
        mutableState.update { it.copy(etcdMembers = answer) }
    }

    /** A load that a lock or the next refresh cancelled leaves the address due. Until it is read the last one stays. */
    private suspend fun address(members: List<ClusterMember>) {
        val api = useCases.findKubernetesApi(cluster, members)
        addressDue = false
        mutableState.update { it.copy(bridge = it.bridge?.copy(api = api)) }
    }

    private suspend fun status(member: ClusterMember) {
        val status = when (val answer = useCases.loadMachineStatus(cluster, member.node)) {
            is Outcome.Failure -> NodeStatus.Failed(answer.failure)
            is Outcome.Success -> NodeStatus.Known(TalosHealth.of(answer.value))
        }
        mutableState.update { state ->
            state.copy(rows = state.rows.map { if (it.member.node == member.node) it.copy(status = status, outdated = false) else it })
        }
    }
}

private const val SORT_COLUMN = "members.sort.column"
private const val SORT_DESCENDING = "members.sort.descending"
private const val AUTO_REFRESH = "members.autoRefresh"
