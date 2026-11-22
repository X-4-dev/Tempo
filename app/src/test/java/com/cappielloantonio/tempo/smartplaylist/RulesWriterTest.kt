package com.cappielloantonio.tempo.smartplaylist

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The builder's form written as Navidrome smart playlist rules (spec §5), values derived by hand. */
class RulesWriterTest {
    private fun f(key: String) = SmartFields.byKey(key)!!

    private fun json(text: String) = JsonParser.parseString(text)

    private fun one(card: Card): JsonObject = RulesWriter.write(RulesForm(listOf(card), Order.SERVER, null, Refresh.DEFAULT))

    @Test
    fun theOwnersTangoExampleIsWrittenExactlyAsTheSpecShowsIt() {
        val form = RulesForm(
            listOf(
                Card(f("genre"), Match.IS_ANY_OF, CardValue.Texts(listOf("Latin", "Tango", "Milonga"))),
                Card(f("year"), Match.BETWEEN, CardValue.Range(1941, 1973)),
                Card(f("genre"), Match.IS_NONE_OF, CardValue.Texts(listOf("Electrotango"))),
                Card(f("artist"), Match.IS_NONE_OF, CardValue.Texts(listOf("Gotan Project"))),
            ),
            Order.RANDOM, 200, Refresh.DEFAULT,
        )

        assertEquals(
            json(
                """{"all":[{"any":[{"is":{"genre":"Latin"}},{"is":{"genre":"Tango"}},{"is":{"genre":"Milonga"}}]},
                {"inTheRange":{"year":[1941,1973]}},{"isNot":{"genre":"Electrotango"}},{"isNot":{"artist":"Gotan Project"}}],
                "sort":"random","limit":200}"""
            ),
            RulesWriter.write(form),
        )
    }

    @Test
    fun anyOfWithOneValueIsAPlainIs() {
        assertEquals(json("""{"all":[{"is":{"genre":"Tango"}}]}"""), one(Card(f("genre"), Match.IS_ANY_OF, CardValue.Texts(listOf("Tango")))))
    }

    @Test
    fun noneOfWithThreeValuesIsThreeIsNotEntries() {
        assertEquals(
            json("""{"all":[{"isNot":{"artist":"C"}},{"isNot":{"artist":"A"}},{"isNot":{"artist":"B"}}]}"""),
            one(Card(f("artist"), Match.IS_NONE_OF, CardValue.Texts(listOf("C", "A", "B")))),
        )
    }

    @Test
    fun atLeastFourStarsIsGreaterThanThree() {
        assertEquals(json("""{"all":[{"gt":{"rating":3}}]}"""), one(Card(f("rating"), Match.AT_LEAST, CardValue.Number(4))))
    }

    @Test
    fun atMostTwoStarsIsLessThanThree() {
        assertEquals(json("""{"all":[{"lt":{"rating":3}}]}"""), one(Card(f("rating"), Match.AT_MOST, CardValue.Number(2))))
    }

    @Test
    fun lovedIsAnUnquotedBoolean() {
        val rules = one(Card(f("loved"), Match.IS, CardValue.Bool(true)))

        assertEquals(json("""{"all":[{"is":{"loved":true}}]}"""), rules)
        assertTrue(rules["all"].asJsonArray[0].asJsonObject["is"].asJsonObject["loved"].asJsonPrimitive.isBoolean)
    }

    @Test
    fun lengthIsSentInSeconds() {
        assertEquals(json("""{"all":[{"gt":{"duration":330}}]}"""), one(Card(f("duration"), Match.LONGER_THAN, CardValue.Number(330))))
    }

    @Test
    fun datesAreWrittenAsIsoDays() {
        assertEquals(
            json("""{"all":[{"after":{"dateadded":"2026-01-05"}}]}"""),
            one(Card(f("dateadded"), Match.AFTER_DATE, CardValue.Date(LocalDate.of(2026, 1, 5)))),
        )
    }

    @Test
    fun lastThirtyDaysIsInTheLast() {
        assertEquals(json("""{"all":[{"inTheLast":{"lastplayed":30}}]}"""), one(Card(f("lastplayed"), Match.IN_THE_LAST, CardValue.Number(30))))
    }

    @Test
    fun aReversedRangeIsSwapped() {
        assertEquals(json("""{"all":[{"inTheRange":{"year":[1941,1973]}}]}"""), one(Card(f("year"), Match.BETWEEN, CardValue.Range(1973, 1941))))
    }

    @Test
    fun chipValuesAreTrimmedAndDeduplicated() {
        assertEquals(
            json("""{"all":[{"any":[{"is":{"genre":"Tango"}},{"is":{"genre":"Latin"}}]}]}"""),
            one(Card(f("genre"), Match.IS_ANY_OF, CardValue.Texts(listOf("Tango ", "Tango", " ", "Latin")))),
        )
    }

    @Test
    fun valuesDifferingOnlyInCaseAreKept() {
        assertEquals(
            json("""{"all":[{"any":[{"is":{"genre":"Tango"}},{"is":{"genre":"tango"}}]}]}"""),
            one(Card(f("genre"), Match.IS_ANY_OF, CardValue.Texts(listOf("Tango", "tango")))),
        )
    }

    @Test
    fun noLimitAndServerOrderWriteNeitherKey() {
        val rules = one(Card(f("loved"), Match.IS, CardValue.Bool(true)))

        assertFalse(rules.has("limit"))
        assertFalse(rules.has("sort"))
    }

    @Test
    fun dailyRefreshWritesRefreshDelay() {
        val card = Card(f("loved"), Match.IS, CardValue.Bool(true))

        assertEquals("1d", RulesWriter.write(RulesForm(listOf(card), Order.SERVER, null, Refresh.DAILY))["refreshDelay"].asString)
        assertFalse(RulesWriter.write(RulesForm(listOf(card), Order.SERVER, null, Refresh.DEFAULT)).has("refreshDelay"))
    }

    @Test
    fun keysTempoDoesntControlAreCopiedFromKept() {
        val kept = json("""{"offset":5,"sort":"x","order":"desc","all":[{"is":{"title":"gone"}}]}""").asJsonObject
        val form = RulesForm(listOf(Card(f("loved"), Match.IS, CardValue.Bool(true))), Order.RECENTLY_ADDED, null, Refresh.DEFAULT)

        assertEquals(json("""{"all":[{"is":{"loved":true}}],"sort":"-dateadded","offset":5}"""), RulesWriter.write(form, kept))
    }

    @Test
    fun aCardWithoutAValueIsLeftOut() {
        val form = RulesForm(
            listOf(Card(f("genre"), Match.IS_ANY_OF, null), Card(f("genre"), Match.IS_NONE_OF, CardValue.Texts(listOf(" "))), Card(f("loved"), Match.IS, CardValue.Bool(false))),
            Order.SERVER, null, Refresh.DEFAULT,
        )

        assertEquals(json("""{"all":[{"is":{"loved":false}}]}"""), RulesWriter.write(form))
    }

    @Test
    fun everyFieldOffersExactlyTheSpecsMatches() {
        val expected = linkedMapOf(
            "title" to "CONTAINS NOT_CONTAINS STARTS_WITH IS",
            "artist" to "IS_ANY_OF IS_NONE_OF CONTAINS",
            "albumartist" to "IS_ANY_OF IS_NONE_OF CONTAINS",
            "album" to "IS_ANY_OF CONTAINS",
            "genre" to "IS_ANY_OF IS_NONE_OF CONTAINS",
            "mood" to "IS_ANY_OF IS_NONE_OF CONTAINS",
            "releasetype" to "IS_ANY_OF IS_NONE_OF",
            "compilation" to "IS",
            "year" to "IS BETWEEN AFTER BEFORE",
            "originalyear" to "IS BETWEEN AFTER BEFORE",
            "dateadded" to "IN_THE_LAST NOT_IN_THE_LAST AFTER_DATE BEFORE_DATE",
            "rating" to "IS AT_LEAST AT_MOST",
            "loved" to "IS",
            "playcount" to "IS MORE_THAN FEWER_THAN",
            "lastplayed" to "IN_THE_LAST NOT_IN_THE_LAST",
            "dateloved" to "IN_THE_LAST",
            "albumrating" to "AT_LEAST AT_MOST",
            "artistloved" to "IS",
            "duration" to "LONGER_THAN SHORTER_THAN BETWEEN",
            "bpm" to "IS BETWEEN MORE_THAN FEWER_THAN",
            "vocals" to "IS_ANY_OF",
            "instrument" to "IS_ANY_OF IS_NONE_OF",
        )

        assertEquals(expected.keys.toList(), SmartFields.ALL.map { it.key })
        expected.forEach { (key, matches) -> assertEquals(key, matches, f(key).matches.joinToString(" ")) }
        assertEquals(
            listOf("rating", "loved", "playcount", "lastplayed", "dateloved", "albumrating", "artistloved"),
            SmartFields.ALL.filter { it.personal }.map { it.key },
        )
        assertEquals(ValueKind.RANGE, f("year").kinds[Match.BETWEEN])
        assertEquals(ValueKind.DAYS, f("dateadded").kinds[Match.IN_THE_LAST])
        assertEquals(ValueKind.DATE, f("dateadded").kinds[Match.AFTER_DATE])
        assertEquals(ValueKind.DURATION_RANGE, f("duration").kinds[Match.BETWEEN])
        assertEquals(ValueKind.CHIPS, f("genre").kinds[Match.IS_ANY_OF])
        assertEquals(ValueKind.TEXT, f("genre").kinds[Match.CONTAINS])
        assertEquals(ValueKind.STARS, f("rating").kinds[Match.IS])
        assertEquals(ValueKind.BOOLEAN, f("compilation").kinds[Match.IS])
    }

    @Test
    fun vocalsRuleWritesNavidromeForm() {
        assertEquals(json("""{"all":[{"is":{"vocals":"Female"}}]}"""), one(Card(f("vocals"), Match.IS_ANY_OF, CardValue.Texts(listOf("Female")))))
        assertEquals(
            json("""{"all":[{"any":[{"is":{"vocals":"Female"}},{"is":{"vocals":"Male"}}]}]}"""),
            one(Card(f("vocals"), Match.IS_ANY_OF, CardValue.Texts(listOf("Female", "Male")))),
        )
    }
}
