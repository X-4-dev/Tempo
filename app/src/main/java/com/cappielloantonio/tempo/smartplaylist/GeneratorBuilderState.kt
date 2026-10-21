package com.cappielloantonio.tempo.smartplaylist

import com.cappielloantonio.tempo.model.GeneratorRow

/**
 * The generator builder's state (spec §10.4): when it may save, when leaving asks first, and whether
 * a save regenerates. [generator] is null for a new one. Navidrome smart playlists keep [BuilderState].
 */
class GeneratorBuilderState(val generator: GeneratorRow?, form: RulesForm, refresh: GeneratorRefresh) {
    var name: String = generator?.name ?: ""
    var form: RulesForm = form
    var refresh: GeneratorRefresh = refresh

    private val originalForm = form
    private val originalRefresh = refresh

    /** A name, at least one condition, and every condition filled in. */
    fun canSave(): Boolean = name.isNotBlank() && form.cards.isNotEmpty() && form.cards.all(::isComplete)

    fun isDirty(): Boolean = name.trim() != (generator?.name ?: "") || refresh != originalRefresh || form != originalForm

    /** Only a rules change regenerates; a new name or refresh setting is just stored. */
    fun rulesChanged(): Boolean = form != originalForm

    fun rulesJson(): String = GeneratorRules.write(form)

    private fun isComplete(card: Card): Boolean = when (val value = card.value) {
        null -> false
        is CardValue.Texts -> RulesWriter.clean(value.values).isNotEmpty()
        is CardValue.Text -> value.value.isNotBlank()
        else -> true
    }
}
