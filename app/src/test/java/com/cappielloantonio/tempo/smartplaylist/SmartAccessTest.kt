package com.cappielloantonio.tempo.smartplaylist

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Test

/** Who may change a smart playlist, and how much of it (spec §6). */
class SmartAccessTest {
    private val fits = JsonParser.parseString("""{"all":[{"is":{"genre":"Tango"}}]}""").asJsonObject
    private val doesntFit = JsonParser.parseString("""{"any":[{"is":{"genre":"Tango"}}]}""").asJsonObject

    private fun row(owner: String, path: String = "", rules: com.google.gson.JsonObject = fits) =
        SmartPlaylistRow("p1", "Tango", null, false, owner, path, 0, rules)

    private fun access(row: SmartPlaylistRow, user: String) = SmartAccess.of(row, user, RulesReader.read(row.rules))

    @Test
    fun anotherUsersPlaylistIsNotOwner() {
        assertEquals(Access.NOT_OWNER, access(row("admin"), "plain"))
    }

    @Test
    fun aPlaylistWithAPathIsFromFileEvenForItsOwner() {
        assertEquals(Access.FROM_FILE, access(row("plain", path = "/music/playlists/tango.nsp"), "plain"))
    }

    @Test
    fun ownRulesThatDontFitAreOwnRulesLocked() {
        assertEquals(Access.OWN_RULES_LOCKED, access(row("plain", rules = doesntFit), "plain"))
    }

    @Test
    fun ownRulesThatFitAreEditable() {
        assertEquals(Access.EDITABLE, access(row("plain"), "plain"))
    }

    @Test
    fun theOwnerIsMatchedWhateverTheCase() {
        // Navidrome user names don't depend on case at login
        assertEquals(Access.EDITABLE, access(row("Plain"), "plain"))
    }
}
