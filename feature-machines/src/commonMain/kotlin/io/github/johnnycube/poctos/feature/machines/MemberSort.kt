package io.github.johnnycube.poctos.feature.machines

import io.github.johnnycube.poctos.domain.model.ClusterMember
import io.github.johnnycube.poctos.domain.model.MachineType
import io.github.johnnycube.poctos.domain.status.HealthState

/** The columns of the member table, in the order they are drawn. Each one also sorts the list. */
enum class MemberColumn {
    STATUS,
    HOSTNAME,
    ROLE,
    ADDRESSES,
    VERSION,
}

/**
 * How the member list is sorted. The default, role ascending, is Talos's own order: control plane first, then the
 * workers, each by hostname. Ascending status puts the machines that need attention first, as the services of a
 * machine are sorted.
 */
data class MemberSort(val column: MemberColumn = MemberColumn.ROLE, val descending: Boolean = false) {
    /** The same column again turns the direction around; another column starts ascending, as in pock8s. */
    fun by(column: MemberColumn): MemberSort = if (column == this.column) copy(descending = !descending) else MemberSort(column)

    fun sorted(rows: List<MemberRow>): List<MemberRow> {
        val primary = comparatorOf(column).let { if (descending) it.reversed() else it }
        return rows.sortedWith(primary.then(DefaultOrder))
    }

    companion object {
        /** The sort a saved or stored column name stands for; null for a name this build does not know. */
        fun of(column: String?, descending: Boolean): MemberSort? =
            MemberColumn.entries.firstOrNull { it.name == column }?.let { MemberSort(it, descending) }

        /** Ties keep the default order, whichever way the column runs. */
        private val DefaultOrder: Comparator<MemberRow> = compareBy<MemberRow> { roleRank(it.member.machineType) }
            .then { a, b -> NaturalOrder.compare(a.member.hostname, b.member.hostname) }

        private fun comparatorOf(column: MemberColumn): Comparator<MemberRow> = when (column) {
            MemberColumn.STATUS -> compareBy { attentionRank(it.status) }
            MemberColumn.HOSTNAME -> Comparator { a, b -> NaturalOrder.compare(a.member.hostname, b.member.hostname) }
            MemberColumn.ROLE -> compareBy { roleRank(it.member.machineType) }
            MemberColumn.ADDRESSES -> Comparator { a, b -> NaturalOrder.compare(a.member.firstAddress, b.member.firstAddress) }
            MemberColumn.VERSION -> Comparator { a, b -> NaturalOrder.compare(a.member.operatingSystem, b.member.operatingSystem) }
        }

        private fun roleRank(type: MachineType): Int = when (type) {
            MachineType.INIT, MachineType.CONTROL_PLANE -> 0
            MachineType.WORKER -> 1
            MachineType.UNKNOWN -> 2
        }

        /** Worst first; a machine that has not answered yet comes last, it has nothing to say so far. */
        private fun attentionRank(status: NodeStatus): Int = when (status) {
            NodeStatus.Loading -> Int.MAX_VALUE
            else -> -(status.shownState ?: HealthState.UNKNOWN).severity
        }

        private val ClusterMember.firstAddress: String get() = addresses.firstOrNull().orEmpty()
    }
}

/**
 * Compares runs of digits by their value and everything else by character, so `10.20.0.9` comes before `10.20.0.11`
 * and `talos-worker-2` before `talos-worker-10`.
 */
internal object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (a[i].isDigit() && b[j].isDigit()) {
                val endA = a.digitsEnd(i)
                val endB = b.digitsEnd(j)
                val numberA = a.substring(i, endA).trimStart('0')
                val numberB = b.substring(j, endB).trimStart('0')
                val byValue = compareValuesBy(numberA, numberB, { it.length }, { it })
                if (byValue != 0) return byValue
                i = endA
                j = endB
            } else {
                val byChar = a[i].compareTo(b[j])
                if (byChar != 0) return byChar
                i++
                j++
            }
        }
        return (a.length - i).compareTo(b.length - j)
    }

    private fun String.digitsEnd(from: Int): Int {
        var end = from
        while (end < length && this[end].isDigit()) end++
        return end
    }
}
