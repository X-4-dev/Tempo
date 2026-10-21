package com.cappielloantonio.tempo.smartplaylist

import com.google.gson.JsonObject

/**
 * The builder's state and rules (spec §4, §6): when it may save, when leaving asks first, and what a save
 * sends. [row] and [readout] are null for a new playlist.
 */
class BuilderState(val row: SmartPlaylistRow?, val access: Access, private val readout: RulesReadout?) {
    var name: String = row?.name ?: ""
    var public: Boolean = row?.public ?: false
    var form: RulesForm = readout?.form ?: RulesForm.NEW

    private val original = form

    fun canSave(): Boolean = when (access) {
        Access.NOT_OWNER, Access.FROM_FILE -> false
        Access.OWN_RULES_LOCKED -> name.isNotBlank()
        // No conditions: only one made elsewhere that way, unchanged (its rules aren't sent). How
        // Navidrome plays an empty "all" isn't checked yet, so Tempo doesn't write one (final review, finding 5)
        Access.EDITABLE -> name.isNotBlank() && form.cards.all(::isComplete) && (form.cards.isNotEmpty() || (row != null && form == original))
    }

    fun isDirty(): Boolean = name.trim() != (row?.name ?: "") || public != (row?.public ?: false) || form != original

    /** Navidrome evaluates loves, ratings and plays for the owner, so other users see the owner's picks. */
    fun showsPrivacyNote(): Boolean = public && form.cards.any { it.field.personal }

    fun rulesToCreate(): JsonObject = RulesWriter.write(form)

    /** For an existing playlist: only what changed. Rules are sent only when the form shows them and they changed. */
    fun changes(): PlaylistChanges {
        val row = row ?: return PlaylistChanges()
        val newName = name.trim().takeIf { it != row.name }
        val newPublic = public.takeIf { it != row.public }
        val rules = if (access == Access.EDITABLE && form != original) rulesForSave() else null
        return PlaylistChanges(newName, newPublic, rules)
    }

    /** An unchanged order writes the playlist's own `sort` and `order` back, as they were. */
    private fun rulesForSave(): JsonObject {
        val kept = readout?.kept
        val rules = RulesWriter.write(form, kept)
        if (kept != null && form.order == original.order) {
            rules.remove("sort")
            rules.remove("order")
            kept["sort"]?.let { rules.add("sort", it.deepCopy()) }
            kept["order"]?.let { rules.add("order", it.deepCopy()) }
        }
        return rules
    }

    private fun isComplete(card: Card): Boolean = when (val value = card.value) {
        null -> false
        is CardValue.Texts -> RulesWriter.clean(value.values).isNotEmpty()
        is CardValue.Text -> value.value.isNotBlank()
        else -> true
    }
}
