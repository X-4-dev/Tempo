package com.cappielloantonio.tempo.smartplaylist

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.library.db.SongValueRow
import com.cappielloantonio.tempo.search.SearchFilters
import com.cappielloantonio.tempo.search.SearchRules
import com.cappielloantonio.tempo.search.SearchSpec
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.google.gson.JsonParser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/**
 * "Genre" in smart playlists is AudioMuse's sound genre once the library has switched (spec
 * 2026-11-22 §5.4): Navidrome's `audiogenre` field; and AudioMuse's instruments as their own field.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SoundGenreRulesTest {
    private val library = InMemoryLibrary()
    private val db get() = library.db

    @After
    fun tearDown() = library.close()

    private fun card(key: String, match: Match, vararg values: String) = Card(SmartFields.byKey(key)!!, match, CardValue.Texts(values.toList()))
    private fun form(vararg cards: Card) = RulesForm(cards.toList(), Order.SERVER, 200, Refresh.DEFAULT)
    private fun json(text: String) = JsonParser.parseString(text).asJsonObject

    @Test
    fun aGenreRuleIsSentAsAudioGenreAfterTheSwitch() {
        library.seed { soundSource() }

        val rules = RulesWriter.write(form(card("genre", Match.IS_ANY_OF, "Techno"), card("genre", Match.IS_NONE_OF, "Hip-Hop")))

        assertEquals(json("""{"all":[{"is":{"audiogenre":"Techno"}},{"isNot":{"audiogenre":"Hip-Hop"}}],"limit":200}"""), rules)
    }

    @Test
    fun beforeTheSwitchAGenreRuleIsTheFileGenre() {
        val rules = RulesWriter.write(form(card("genre", Match.IS_ANY_OF, "Jazz")))

        assertEquals(json("""{"all":[{"is":{"genre":"Jazz"}}],"limit":200}"""), rules)
    }

    @Test
    fun anAudioGenreRuleReadsAsGenre() {
        val form = RulesReader.read(json("""{"all":[{"any":[{"is":{"audiogenre":"Techno"}},{"is":{"audiogenre":"House"}}]},{"isNot":{"audiogenre":"Hip-Hop"}}]}""")).form!!

        assertEquals(listOf("genre" to Match.IS_ANY_OF, "genre" to Match.IS_NONE_OF), form.cards.map { it.field.key to it.match })
        assertEquals(CardValue.Texts(listOf("Techno", "House")), form.cards[0].value)
    }

    @Test
    fun anOldGenreRuleIsSavedBackAsAudioGenreAfterTheSwitch() {
        // The owner's test playlist (spec 2026-11-22 §6): its file-genre rule switches on the next save
        library.seed { soundSource() }
        val form = RulesReader.read(json("""{"all":[{"is":{"genre":"Jazz"}}]}""")).form!!

        assertEquals(json("""{"all":[{"is":{"audiogenre":"Jazz"}}]}"""), RulesWriter.write(form))
    }

    @Test
    fun instrumentsAreAField() {
        val rules = RulesWriter.write(form(card("instrument", Match.IS_ANY_OF, "Piano", "Trumpet"), card("instrument", Match.IS_NONE_OF, "Drum Machine")))

        assertEquals(
            json("""{"all":[{"any":[{"is":{"instrument":"Piano"}},{"is":{"instrument":"Trumpet"}}]},{"isNot":{"instrument":"Drum Machine"}}],"limit":200}"""),
            rules,
        )
        val read = RulesReader.read(rules).form!!
        assertEquals(listOf("instrument" to Match.IS_ANY_OF, "instrument" to Match.IS_NONE_OF), read.cards.map { it.field.key to it.match })
    }

    private fun seedSongs() = library.seed {
        album(AlbumRow(id = "al", name = "Al"))
        song(SongRow(id = "minimal", albumId = "al", title = "Minimal", sortTitle = "minimal"))
        song(SongRow(id = "bebop", albumId = "al", title = "Bebop", sortTitle = "bebop"))
        soundGenres("minimal", "Electronic", "Techno", "Minimal Techno")
        soundGenres("bebop", "Jazz", "Bebop")
        value("minimal", SongValueRow.KIND_INSTRUMENT, "drum machine")
        value("bebop", SongValueRow.KIND_INSTRUMENT, "trumpet")
        value("bebop", SongValueRow.KIND_INSTRUMENT, "piano")
        soundSource()
    }

    private fun songs(vararg cards: Card): List<String> =
        Generator.songs(db, form(*cards), null, 0L).map { it.id }

    @Test
    fun anUpperGenreFindsItsSubgenresSongsAndExcludesThem() {
        seedSongs()

        assertEquals(listOf("minimal"), songs(card("genre", Match.IS_ANY_OF, "Electronic")))
        assertEquals(listOf("bebop"), songs(card("genre", Match.IS_NONE_OF, "Electronic")))
    }

    @Test
    fun instrumentIsAnyOfAndIsNot() {
        seedSongs()

        assertEquals(listOf("bebop"), songs(card("instrument", Match.IS_ANY_OF, "Piano")))
        assertEquals(listOf("minimal"), songs(card("instrument", Match.IS_NONE_OF, "Trumpet")))
    }

    @Test
    fun saveAsSmartPlaylistCarriesInstruments() {
        val result = SearchRules.from(SearchSpec(filters = SearchFilters(instruments = setOf("piano", "trumpet"), genres = setOf("Techno"))), null)
        val cards = result.form.cards.associate { it.field.key to (it.match to it.value) }

        assertEquals(Match.IS_ANY_OF to CardValue.Texts(listOf("piano", "trumpet")), cards["instrument"])
        assertEquals(Match.IS_ANY_OF to CardValue.Texts(listOf("Techno")), cards["genre"])
        assertTrue(result.leftOut.isEmpty())
    }
}
