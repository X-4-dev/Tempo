package com.cappielloantonio.tempo.smartplaylist

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Test

/** A Navidrome smart playlist in the builder, read-only (spec §10.6). */
class BuilderStateTest {
    private fun rules(text: String): JsonObject = JsonParser.parseString(text).asJsonObject

    private val tangoRules = rules(
        """{"all":[{"any":[{"is":{"genre":"Latin"}},{"is":{"genre":"Tango"}},{"is":{"genre":"Milonga"}}]},
        {"inTheRange":{"year":[1941,1973]}},{"isNot":{"genre":"Electrotango"}},{"isNot":{"artist":"Gotan Project"}}],"sort":"random","limit":200}"""
    )

    private fun shown(rules: JsonObject, owner: String = "plain"): BuilderState {
        val row = SmartPlaylistRow("p1", "Tango", null, false, owner, "", 3, rules)
        val readout = RulesReader.read(rules)
        return BuilderState(row, SmartAccess.of(row, "plain", readout), readout)
    }

    @Test
    fun itsRulesShowAsTheForm() {
        val state = shown(tangoRules)

        assertEquals("Tango", state.name)
        assertEquals(4, state.form.cards.size)
        assertEquals(Access.EDITABLE, state.access)
    }

    @Test
    fun rulesTheFormCantHoldShowNoCards() {
        val state = shown(rules("""{"any":[{"is":{"genre":"A"}},{"is":{"artist":"B"}}]}"""))

        assertEquals(Access.OWN_RULES_LOCKED, state.access)
        assertEquals(0, state.form.cards.size)
    }

    @Test
    fun anotherUsersPlaylistSaysWhose() {
        assertEquals(Access.NOT_OWNER, shown(tangoRules, owner = "admin").access)
    }
}
