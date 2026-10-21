package com.cappielloantonio.tempo.smartplaylist

/**
 * A Navidrome smart playlist as the builder shows it, read-only (spec §10.6): its name, its rules as
 * the form (or, when they don't fit, only the [readout]'s outline), and the user's [access], which
 * says why it can't be edited. Generators use [GeneratorBuilderState].
 */
class BuilderState(val row: SmartPlaylistRow, val access: Access, private val readout: RulesReadout) {
    val name: String = row.name
    val form: RulesForm = readout.form ?: RulesForm.NEW
}
