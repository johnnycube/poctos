package io.github.johnnycube.poctos.domain.model

/** Where the encrypted database stands. Screens that read from it show only while it is [Open]. */
sealed interface DatabaseState {
    /** Not opened yet in this process. */
    data object Closed : DatabaseState

    data object Opening : DatabaseState

    /** [generation] counts the openings, so what observed a database that was deleted since looks at the new one. */
    data class Open(val generation: Int) : DatabaseState

    /**
     * Nothing was deleted. [mayPass] says that the next try can work as it is: the Keystore or the storage gave no answer.
     * Otherwise the file is damaged, belongs to another key or could not be converted to this version of the app, or
     * [softwareKeys]: the device has no secure hardware for the key, which a new database would need as well.
     */
    data class Failed(val mayPass: Boolean, val softwareKeys: Boolean = false) : DatabaseState

    /** The user started over: there are no clusters until it is opened again. */
    data object Deleted : DatabaseState
}
