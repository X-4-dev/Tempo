package com.cappielloantonio.tempo.smartplaylist

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Test

/** The line under a smart playlist's name: its fields, then how many exclusions (spec §1). */
class RulesSummaryTest {
    private fun of(text: String) = RulesSummary.of(JsonParser.parseString(text).asJsonObject)

    @Test
    fun theTangoExampleIsGenreAndYearWithTwoExclusions() {
        assertEquals(
            Summary(listOf("genre", "year"), 2),
            of(
                """{"all":[{"any":[{"is":{"genre":"Latin"}},{"is":{"genre":"Tango"}},{"is":{"genre":"Milonga"}}]},
                {"inTheRange":{"year":[1941,1973]}},{"isNot":{"genre":"Electrotango"}},{"isNot":{"artist":"Gotan Project"}}],"sort":"random"}"""
            ),
        )
    }

    @Test
    fun aFieldIsNamedOnce() {
        assertEquals(Summary(listOf("genre"), 0), of("""{"all":[{"is":{"genre":"A"}},{"contains":{"genre":"B"}}]}"""))
    }

    @Test
    fun notContainsCountsAsAnExclusion() {
        assertEquals(Summary(listOf("loved"), 1), of("""{"all":[{"is":{"loved":true}},{"notContains":{"title":"live"}}]}"""))
    }
}
