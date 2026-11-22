package com.cappielloantonio.tempo.smartplaylist

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** Rules read back into the builder's form, or only outlined when they don't fit it (spec §5–6). */
class RulesReaderTest {
    private fun f(key: String) = SmartFields.byKey(key)!!

    private fun rules(text: String): JsonObject = JsonParser.parseString(text).asJsonObject

    private fun form(vararg cards: Card) = RulesForm(cards.toList(), Order.SERVER, null, Refresh.DEFAULT)

    private val tango = RulesForm(
        listOf(
            Card(f("genre"), Match.IS_ANY_OF, CardValue.Texts(listOf("Latin", "Tango", "Milonga"))),
            Card(f("year"), Match.BETWEEN, CardValue.Range(1941, 1973)),
            Card(f("genre"), Match.IS_NONE_OF, CardValue.Texts(listOf("Electrotango"))),
            Card(f("artist"), Match.IS_NONE_OF, CardValue.Texts(listOf("Gotan Project"))),
        ),
        Order.RANDOM, 200, Refresh.DEFAULT,
    )

    @Test
    fun theTangoExampleReadsBackAsItsFourCards() {
        assertEquals(tango, RulesReader.read(RulesWriter.write(tango)).form)
    }

    /** A value for each kind of input, chosen so a wrong offset or a swapped bound shows. */
    private fun sample(kind: ValueKind): CardValue = when (kind) {
        ValueKind.TEXT -> CardValue.Text("Uno")
        ValueKind.CHIPS -> CardValue.Texts(listOf("A", "B"))
        ValueKind.NUMBER -> CardValue.Number(7)
        ValueKind.RANGE -> CardValue.Range(1950, 1960)
        ValueKind.DAYS -> CardValue.Number(30)
        ValueKind.DATE -> CardValue.Date(LocalDate.of(2026, 1, 5))
        ValueKind.STARS -> CardValue.Number(4)
        ValueKind.BOOLEAN -> CardValue.Bool(true)
        ValueKind.DURATION -> CardValue.Number(330)
        ValueKind.DURATION_RANGE -> CardValue.Range(60, 300)
    }

    @Test
    fun everyRowOfTheMappingTableRoundTrips() {
        SmartFields.ALL.forEach { field ->
            field.matches.forEach { match ->
                val original = form(Card(field, match, sample(field.kinds.getValue(match))))
                assertEquals("$field $match", original, RulesReader.read(RulesWriter.write(original)).form)
            }
        }
        // One chip is written as a plain "is" and must still come back as "is any of"
        val single = form(Card(f("genre"), Match.IS_ANY_OF, CardValue.Texts(listOf("Tango"))))
        assertEquals(single, RulesReader.read(RulesWriter.write(single)).form)
    }

    @Test
    fun isNotEntriesOnOneFieldMergeIntoOneCardWhereTheFirstWas() {
        val read = RulesReader.read(rules("""{"all":[{"isNot":{"genre":"A"}},{"inTheRange":{"year":[1950,1960]}},{"isNot":{"genre":"B"}}]}"""))

        assertEquals(
            form(
                Card(f("genre"), Match.IS_NONE_OF, CardValue.Texts(listOf("A", "B"))),
                Card(f("year"), Match.BETWEEN, CardValue.Range(1950, 1960)),
            ),
            read.form,
        )
    }

    @Test
    fun anAnyOfDifferentFieldsIsNotAForm() {
        val read = RulesReader.read(rules("""{"all":[{"any":[{"is":{"genre":"A"}},{"is":{"artist":"B"}}]}]}"""))

        assertNull(read.form)
        assertEquals("any", read.outline[1].group)
    }

    @Test
    fun aTopLevelAnyIsNotAForm() {
        assertNull(RulesReader.read(rules("""{"any":[{"is":{"genre":"A"}}]}""")).form)
    }

    @Test
    fun limitPercentIsNotAForm() {
        assertNull(RulesReader.read(rules("""{"all":[{"is":{"genre":"A"}}],"sort":"random","limitPercent":10}""")).form)
    }

    @Test
    fun anUnknownFieldIsNotAForm() {
        assertNull(RulesReader.read(rules("""{"all":[{"is":{"catalognumber":"X"}}]}""")).form)
    }

    @Test
    fun sortWithTwoKeysIsNotAForm() {
        assertNull(RulesReader.read(rules("""{"all":[{"is":{"genre":"A"}}],"sort":"year,-rating"}""")).form)
    }

    @Test
    fun orderDescFlipsTheSortItIsReadWith() {
        assertEquals(Order.YEAR_NEWEST, RulesReader.read(rules("""{"all":[{"is":{"genre":"A"}}],"sort":"year","order":"desc"}""")).form!!.order)
        assertEquals(Order.YEAR_OLDEST, RulesReader.read(rules("""{"all":[{"is":{"genre":"A"}}],"sort":"-year","order":"desc"}""")).form!!.order)
    }

    @Test
    fun noSortReadsAsServerOrder() {
        assertEquals(Order.SERVER, RulesReader.read(rules("""{"all":[{"is":{"genre":"A"}}]}""")).form!!.order)
    }

    @Test
    fun anOddRefreshDelayIsKept() {
        assertEquals(Refresh("12h"), RulesReader.read(rules("""{"all":[{"is":{"genre":"A"}}],"refreshDelay":"12h"}""")).form!!.refresh)
    }

    @Test
    fun theOutlineOfANestedRuleKeepsItsDepth() {
        val outline = RulesReader.read(rules("""{"all":[{"any":[{"is":{"genre":"A"}},{"is":{"genre":"B"}}]}]}""")).outline

        assertEquals(
            listOf(
                OutlineLine(0, "all", null, null, null),
                OutlineLine(1, "any", null, null, null),
                OutlineLine(2, null, "genre", "is", "A"),
                OutlineLine(2, null, "genre", "is", "B"),
            ),
            outline,
        )
    }

    @Test
    fun aStringWhereANumberBelongsIsNotAForm() {
        assertNull(RulesReader.read(rules("""{"all":[{"gt":{"year":"1950"}}]}""")).form)
    }

    @Test
    fun keysTheFormDoesntShowAreKeptWithTheOriginalSortAndOrder() {
        val kept = RulesReader.read(rules("""{"all":[{"is":{"genre":"A"}}],"sort":"year","order":"desc","offset":5,"limit":9}""")).kept

        assertEquals(rules("""{"sort":"year","order":"desc","offset":5}"""), kept)
    }

    @Test
    fun noRulesReadAsAnEmptyForm() {
        assertNotNull(RulesReader.read(null).form)
    }

    @Test
    fun vocalsRuleReadsBack() {
        assertEquals(
            form(Card(f("vocals"), Match.IS_ANY_OF, CardValue.Texts(listOf("Female")))),
            RulesReader.read(rules("""{"all":[{"is":{"vocals":"Female"}}]}""")).form,
        )
        assertEquals(
            form(Card(f("vocals"), Match.IS_ANY_OF, CardValue.Texts(listOf("Female", "Instrumental")))),
            RulesReader.read(rules("""{"all":[{"any":[{"is":{"vocals":"Female"}},{"is":{"vocals":"Instrumental"}}]}]}""")).form,
        )
    }

    @Test
    fun vocalsSitsInTheSoundGroupAfterBpm() {
        val sound = SmartFields.ALL.filter { it.group == FieldGroup.SOUND }.map { it.key }
        // Instruments after vocals (spec 2026-11-22 G2)
        assertEquals(listOf("duration", "bpm", "vocals", "instrument"), sound)
        assertEquals(listOf(Match.IS_ANY_OF), f("vocals").matches)
    }
}
