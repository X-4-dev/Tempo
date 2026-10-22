package com.cappielloantonio.tempo.smartplaylist

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A generator's rules: Navidrome's shape without its server settings, the limit capped (spec §10.4–10.5). */
class GeneratorRulesTest {
    private fun card(key: String, match: Match, value: CardValue?) = Card(SmartFields.byKey(key)!!, match, value)

    private val tango = card("genre", Match.IS_ANY_OF, CardValue.Texts(listOf("Tango")))

    private fun json(text: String) = JsonParser.parseString(text).asJsonObject

    @Test
    fun aGeneratorsRulesHaveNoRefreshDelay() {
        val written = json(GeneratorRules.write(RulesForm(listOf(tango), Order.RANDOM, 200, Refresh.WEEKLY)))

        assertFalse(written.has("refreshDelay"))
        assertEquals(200, written["limit"].asInt)
        assertEquals("random", written["sort"].asString)
    }

    @Test
    fun noLimitIsWrittenAs5000() {
        val written = json(GeneratorRules.write(RulesForm(listOf(tango), Order.RANDOM, null, Refresh.DEFAULT)))

        assertEquals(MAX_LIMIT, written["limit"].asInt)
        assertEquals(5000, MAX_LIMIT)
    }

    @Test
    fun aLimitAbove5000IsWrittenAs5000() {
        assertEquals(5000, json(GeneratorRules.write(RulesForm(listOf(tango), Order.RANDOM, 9_000, Refresh.DEFAULT)))["limit"].asInt)
    }

    @Test
    fun aLimitAbove5000ReadsAs5000() {
        val form = RulesReader.readGenerator("""{"all":[{"is":{"genre":"Tango"}}],"sort":"random","limit":9000,"refreshDelay":"1d"}""")

        assertEquals(5000, form.limit)
        assertEquals(Refresh.DEFAULT, form.refresh)
        assertEquals(listOf(tango), form.cards)
    }

    @Test
    fun whatTheBuilderWritesReadsBackTheSame() {
        val form = RulesForm(listOf(tango, card("year", Match.BETWEEN, CardValue.Range(1941, 1973))), Order.TITLE, 100, Refresh.DEFAULT)

        assertEquals(form, RulesReader.readGenerator(GeneratorRules.write(form)))
    }

    @Test
    fun aCorruptedRowReadsAsANewForm() {
        assertEquals(RulesForm.NEW, RulesReader.readGenerator("""{"any":[{"is":{"genre":"x"}}]}"""))
        assertEquals(RulesForm.NEW, RulesReader.readGenerator("not json"))
    }

    @Test
    fun listeningDataIsAListeningConditionOrAnOrderByPlaysRatingsOrLastPlayed() {
        assertTrue(RulesForm(listOf(tango, card("loved", Match.IS, CardValue.Bool(true))), Order.RANDOM, 200, Refresh.DEFAULT).usesListening())
        assertTrue(RulesForm(listOf(tango), Order.RECENTLY_PLAYED, 200, Refresh.DEFAULT).usesListening())
        assertFalse(RulesForm(listOf(tango, card("bpm", Match.MORE_THAN, CardValue.Number(100))), Order.RANDOM, 200, Refresh.DEFAULT).usesListening())
        assertFalse(RulesForm(listOf(tango), Order.RECENTLY_ADDED, 200, Refresh.DEFAULT).usesListening())
    }

    // Only these need the listening check's daily ratings pass (FOLLOWUPS 1.13, 2 review)
    @Test
    fun sortingByRatingUsesRatings() {
        assertTrue(RulesForm(listOf(tango), Order.HIGHEST_RATED, 200, Refresh.DEFAULT).usesRatings())
        assertFalse(RulesForm(listOf(tango), Order.MOST_PLAYED, 200, Refresh.DEFAULT).usesRatings())
        assertFalse(RulesForm(listOf(tango), Order.RANDOM, 200, Refresh.DEFAULT).usesRatings())
    }

    @Test
    fun aRatingConditionUsesRatings() {
        assertTrue(RulesForm(listOf(tango, card("rating", Match.AT_LEAST, CardValue.Number(4))), Order.RANDOM, 200, Refresh.DEFAULT).usesRatings())
        assertFalse(RulesForm(listOf(tango, card("loved", Match.IS, CardValue.Bool(true))), Order.RANDOM, 200, Refresh.DEFAULT).usesRatings())
    }

    @Test
    fun theBuilderStatesRulesAreTheGeneratorsRules() {
        val state = GeneratorBuilderState(null, RulesForm(listOf(tango), Order.RANDOM, null, Refresh.WEEKLY), GeneratorRefresh.START)

        assertNull(json(state.rulesJson())["refreshDelay"])
        assertEquals(5000, json(state.rulesJson())["limit"].asInt)
    }
}
