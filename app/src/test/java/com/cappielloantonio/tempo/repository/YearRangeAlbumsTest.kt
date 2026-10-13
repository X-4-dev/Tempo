package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.AlbumList2
import com.cappielloantonio.tempo.testing.FakeCall
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.util.Preferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Random

/** Random albums of a year range, from byYear album lists: the range's count first, then random offsets. */
class YearRangeAlbumsTest {
    private lateinit var server: FakeSubsonic
    private lateinit var random: Random
    private val repository = YearRangeAlbums()

    private var answer: List<AlbumID3>? = null
    private var failed = false

    @Before
    fun setUp() {
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
        Preferences.setServerId("server")
        YearRangeAlbums.forgetCounts()
        random = YearRangeAlbums.random
    }

    @After
    fun tearDown() {
        YearRangeAlbums.random = random
        YearRangeAlbums.forgetCounts()
        server.close()
    }

    private fun ask(count: Int, shown: Set<String> = emptySet()) {
        answer = null
        failed = false
        repository.getRandomAlbums(2000, 2009, count, shown, { answer = it }, { failed = true })
    }

    private fun FakeCall.size() = arg<Int>(1)
    private fun FakeCall.offset() = arg<Int>(2)

    private fun unanswered() = server.calls("getAlbumList2").filterNot { it in answered }
    private val answered = mutableSetOf<FakeCall>()

    /** Answers every list sent so far as a range of {@code total} albums would, until none is left. */
    private fun answerAsARangeOf(total: Int): Int {
        var rounds = 0
        while (unanswered().isNotEmpty()) {
            rounds++
            for (call in unanswered()) {
                answered.add(call)
                val albums = (call.offset() until minOf(total, call.offset() + call.size())).map { AlbumID3().apply { id = "al$it" } }
                // A list past the end comes back without "album"
                call.reply { it.albumList2 = AlbumList2().apply { this.albums = albums.ifEmpty { null } } }
            }
        }
        return rounds
    }

    @Test
    fun everyListAsksForTheRangeByYear() {
        ask(5)

        val first = server.calls("getAlbumList2")[0]
        assertEquals("byYear", first.arg<String>(0))
        assertEquals(500, first.size())
        assertEquals(0, first.offset())
        assertEquals(2000, first.arg<Int>(3))
        assertEquals(2009, first.arg<Int>(4))
    }

    @Test
    fun aSmallRangeIsPickedFromItsFirstList() {
        ask(5, shown = setOf("al0", "al1"))

        answerAsARangeOf(30)

        assertEquals(5, answer?.size)
        assertTrue(answer!!.all { it.id!!.removePrefix("al").toInt() in 2 until 30 })
        assertEquals(5, answer!!.map { it.id }.toSet().size)
        // The first list and the first probes, sent together; nothing more was needed
        assertEquals(1 + YearRangeAlbums.FIRST_PROBES.size, server.count("getAlbumList2"))
    }

    @Test
    fun aSmallRangeRunsOutOfAlbums() {
        ask(5, shown = (0 until 28).map { "al$it" }.toSet())

        answerAsARangeOf(30)

        assertEquals(setOf("al28", "al29"), answer?.map { it.id }?.toSet())
    }

    @Test
    fun aLargeRangeIsMeasuredToWithinTwoPercentInAFewRounds() {
        // Always the last offset there is, so the pick shows the count that was measured
        YearRangeAlbums.random = object : Random() {
            override fun nextInt(bound: Int) = bound - 1
        }
        ask(3)

        val rounds = answerAsARangeOf(61_234)

        // The first round, at most three to narrow the count, then the pick
        assertTrue("rounds: $rounds", rounds <= 5)
        val pick = server.calls("getAlbumList2").last()
        assertEquals(YearRangeAlbums.ALBUMS_PER_OFFSET, pick.size())
        assertTrue("picked at ${pick.offset()}", pick.offset() < 61_234)
        assertTrue("picked at ${pick.offset()}", pick.offset() > 61_234 * 0.98 - YearRangeAlbums.ALBUMS_PER_OFFSET)
        assertEquals(3, answer?.size)
    }

    @Test
    fun aLargeRangeIsPickedAtRandomOffsetsAFewAlbumsEach() {
        YearRangeAlbums.random = Random(7)
        ask(12)
        answerAsARangeOf(61_234)
        val perOffset = YearRangeAlbums.ALBUMS_PER_OFFSET
        val sentBeforePick = server.calls("getAlbumList2").size - (12 + perOffset - 1) / perOffset

        val picks = server.calls("getAlbumList2").drop(sentBeforePick)
        assertTrue(picks.all { it.size() == YearRangeAlbums.ALBUMS_PER_OFFSET })
        assertEquals(12, answer?.size)
        assertEquals(12, answer!!.map { it.id }.toSet().size)
    }

    @Test
    fun theCountIsRememberedForTheNextPage() {
        ask(6)
        answerAsARangeOf(61_234)
        val sent = server.count("getAlbumList2")

        ask(6, shown = answer!!.map { it.id!! }.toSet())
        answerAsARangeOf(61_234)

        // Only the pick: a few albums at each of a few offsets
        val perOffset = YearRangeAlbums.ALBUMS_PER_OFFSET
        assertEquals(sent + (6 + perOffset - 1) / perOffset, server.count("getAlbumList2"))
        assertEquals(6, answer?.size)
    }

    @Test
    fun anotherLibraryIsMeasuredAgain() {
        ask(6)
        answerAsARangeOf(30)
        val sent = server.count("getAlbumList2")

        Preferences.setActiveMusicFolderId("2")
        ask(6)

        assertEquals(sent + 1 + YearRangeAlbums.FIRST_PROBES.size, server.count("getAlbumList2"))
    }

    @Test
    fun aListWithoutAReplyFailsTheWholeAnswer() {
        ask(5)

        val lists = server.calls("getAlbumList2")
        lists.drop(1).forEach { answered.add(it); it.reply { r -> r.albumList2 = AlbumList2() } }
        answered.add(lists[0])
        lists[0].fail()

        assertTrue(failed)
        assertNull(answer)
    }

    @Test
    fun aRefusedListFailsTheWholeAnswer() {
        ask(5)

        val lists = server.calls("getAlbumList2")
        lists.drop(1).forEach { answered.add(it); it.httpError(504) }
        answered.add(lists[0])
        lists[0].refuse(0, "error")

        assertTrue(failed)
        assertNull(answer)
    }

    @Test
    fun anEmptyRangeHasNoAlbums() {
        ask(5)

        answerAsARangeOf(0)

        assertEquals(emptyList<AlbumID3>(), answer)
        assertFalse(failed)
    }
}
