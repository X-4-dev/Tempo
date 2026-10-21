package com.cappielloantonio.tempo.smartplaylist

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The builder's rules: when it may save, when leaving asks first, and what a save sends (spec §4, §6). */
class BuilderStateTest {
    private fun f(key: String) = SmartFields.byKey(key)!!

    private fun rules(text: String): JsonObject = JsonParser.parseString(text).asJsonObject

    private val tangoRules = rules(
        """{"all":[{"any":[{"is":{"genre":"Latin"}},{"is":{"genre":"Tango"}},{"is":{"genre":"Milonga"}}]},
        {"inTheRange":{"year":[1941,1973]}},{"isNot":{"genre":"Electrotango"}},{"isNot":{"artist":"Gotan Project"}}],"sort":"random","limit":200}"""
    )

    private fun editing(rules: JsonObject, public: Boolean = false): BuilderState {
        val row = SmartPlaylistRow("p1", "Tango", null, public, "plain", "", 3, rules)
        val readout = RulesReader.read(rules)
        return BuilderState(row, SmartAccess.of(row, "plain", readout), readout)
    }

    @Test
    fun aNewPlaylistCanSaveOnceItHasANameAndEveryCardHasAValue() {
        val state = BuilderState(null, Access.EDITABLE, null)
        assertFalse(state.canSave())

        state.name = "Tango"
        assertFalse(state.canSave()) // no condition yet

        state.form = state.form.copy(cards = listOf(Card(f("genre"), Match.IS_ANY_OF, null)))
        assertFalse(state.canSave()) // a card without a value

        state.form = state.form.copy(cards = listOf(Card(f("genre"), Match.IS_ANY_OF, CardValue.Texts(listOf("Tango")))))
        assertTrue(state.canSave())

        state.name = "  "
        assertFalse(state.canSave())
    }

    @Test
    fun anUntouchedPlaylistIsNotDirtyAndChangesNothing() {
        val state = editing(tangoRules)

        assertFalse(state.isDirty())
        assertTrue(state.changes().isEmpty())
    }

    @Test
    fun renamingSendsOnlyTheName() {
        val state = editing(tangoRules)
        state.name = "Tango clásico"

        assertTrue(state.isDirty())
        assertEquals(PlaylistChanges(name = "Tango clásico"), state.changes())
    }

    @Test
    fun changingOneChipSendsTheRules() {
        val state = editing(tangoRules)
        val cards = state.form.cards.toMutableList()
        cards[0] = cards[0].copy(value = CardValue.Texts(listOf("Latin", "Tango")))
        state.form = state.form.copy(cards = cards)

        val changes = state.changes()
        assertNull(changes.name)
        assertNull(changes.public)
        assertEquals(
            rules(
                """{"all":[{"any":[{"is":{"genre":"Latin"}},{"is":{"genre":"Tango"}}]},
                {"inTheRange":{"year":[1941,1973]}},{"isNot":{"genre":"Electrotango"}},{"isNot":{"artist":"Gotan Project"}}],"sort":"random","limit":200}"""
            ),
            changes.rules,
        )
    }

    @Test
    fun anUnchangedOrderWritesSortAndOrderBackAsTheyWere() {
        val state = editing(rules("""{"all":[{"is":{"genre":"A"}}],"sort":"year","order":"desc"}"""))
        state.form = state.form.copy(cards = listOf(Card(f("genre"), Match.IS_ANY_OF, CardValue.Texts(listOf("B")))))

        assertEquals(rules("""{"all":[{"is":{"genre":"B"}}],"sort":"year","order":"desc"}"""), state.changes().rules)
    }

    @Test
    fun aChangedOrderDropsOrder() {
        val state = editing(rules("""{"all":[{"is":{"genre":"A"}}],"sort":"year","order":"desc"}"""))
        state.form = state.form.copy(order = Order.RANDOM)

        assertEquals(rules("""{"all":[{"is":{"genre":"A"}}],"sort":"random"}"""), state.changes().rules)
    }

    @Test
    fun aPublicPlaylistUsingRatingShowsThePrivacyNote() {
        val state = editing(rules("""{"all":[{"gt":{"rating":3}}]}"""))
        assertFalse(state.showsPrivacyNote())

        state.public = true
        assertTrue(state.showsPrivacyNote())

        state.form = state.form.copy(cards = listOf(Card(f("genre"), Match.IS_ANY_OF, CardValue.Texts(listOf("A")))))
        assertFalse(state.showsPrivacyNote())
    }

    @Test
    fun ownRulesLockedCanStillRenameButNeverSendsRules() {
        val state = editing(rules("""{"any":[{"is":{"genre":"A"}},{"is":{"artist":"B"}}]}"""))
        assertEquals(Access.OWN_RULES_LOCKED, state.access)

        state.name = "Renamed"
        state.public = true

        assertTrue(state.canSave())
        assertEquals(PlaylistChanges(name = "Renamed", public = true), state.changes())
    }

    @Test
    fun aPlaylistSomeoneElseOwnsCanNeverSave() {
        val row = SmartPlaylistRow("p1", "Tango", null, true, "admin", "", 3, tangoRules)
        val readout = RulesReader.read(tangoRules)
        val state = BuilderState(row, SmartAccess.of(row, "plain", readout), readout)
        state.name = "Mine now"

        assertFalse(state.canSave())
    }
}
