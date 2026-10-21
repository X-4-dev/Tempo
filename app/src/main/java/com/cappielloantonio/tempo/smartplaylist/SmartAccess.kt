package com.cappielloantonio.tempo.smartplaylist

/** How much of a smart playlist the user may change (spec §6). */
enum class Access {
    /** Theirs, and the form shows all of its rules. */
    EDITABLE,

    /** Theirs, but its rules don't fit the form: name, visibility and delete only. */
    OWN_RULES_LOCKED,

    /** Another user's. */
    NOT_OWNER,

    /** Made from an `.nsp` file: the next scan would undo any change. */
    FROM_FILE,
}

object SmartAccess {
    /** Navidrome user names are matched without regard to case at login, so the owner is too. */
    @JvmStatic
    fun of(row: SmartPlaylistRow, user: String?, readout: RulesReadout): Access = when {
        user == null || !user.equals(row.ownerName, ignoreCase = true) -> Access.NOT_OWNER
        !row.path.isNullOrEmpty() -> Access.FROM_FILE
        readout.form == null -> Access.OWN_RULES_LOCKED
        else -> Access.EDITABLE
    }
}
