package io.github.johnnycube.poctos.domain.model

/**
 * The lists whose order the user chooses and poctos keeps across restarts (Q117), one stored order per cluster each.
 * The stored name of an entry is part of the database's CHECK on `list_sort.list`. SQLite cannot change a CHECK in
 * place, so a new list adds an entry and a migration that rebuilds the table: a new table with the wider CHECK, the rows
 * copied, the old one dropped and the new one renamed.
 */
enum class SortedList {
    MEMBERS,
}

/**
 * A list's order as stored: the column by its name and the direction. The domain does not know a screen's columns, so
 * the screen that owns the list reads the name back and falls back to its default for a name it does not know.
 */
data class ListSort(val column: String, val descending: Boolean) {
    init {
        require(isColumnName(column)) { "A sort column is an upper-case name of at most $MAX_COLUMN_LENGTH characters" }
    }

    companion object {
        const val MAX_COLUMN_LENGTH = 32

        /** The names of enum entries: what a screen stores, and all the store accepts. */
        fun isColumnName(name: String): Boolean =
            name.length in 1..MAX_COLUMN_LENGTH && name.first() in 'A'..'Z' && name.all { it in 'A'..'Z' || it == '_' || it in '0'..'9' }
    }
}
