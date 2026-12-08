package io.github.johnnycube.poctos.feature.shell.licences

/**
 * The list of the Licences screen. [selected] is the id of the entry whose text is open beside the list on an expanded
 * window; it comes from the drill stack, so the list keeps nothing of its own.
 */
data class LicencesState(val list: LicenceList = LicenceList.Loading, val selected: String? = null)

sealed interface LicenceList {
    data object Loading : LicenceList

    /** The package has no readable index. A damaged package, not something the user can fix; Retry reads it again. */
    data object Unavailable : LicenceList

    data class Ready(val sections: List<LicenceSection>) : LicenceList
}

sealed interface LicencesIntent {
    /** Opens the text of the entry: one level deeper, or in place of the text already open beside the list. */
    data class Open(val id: String) : LicencesIntent

    /** Back follows the drill stack. */
    data object Back : LicencesIntent

    data object Retry : LicencesIntent
}

/** The texts of one entry. */
sealed interface LicenceTextState {
    data object Loading : LicenceTextState

    /** Each body whose file the package cannot hand out has a null text and is shown as missing. */
    data class Ready(val entry: LicenceEntry, val bodies: List<LicenceBody>) : LicenceTextState

    /** The index has no entry with the id of the route, for instance a restored route of an older version. */
    data object Unknown : LicenceTextState

    data object Unavailable : LicenceTextState
}

sealed interface LicenceTextIntent {
    data object Back : LicenceTextIntent

    data object Retry : LicenceTextIntent
}
