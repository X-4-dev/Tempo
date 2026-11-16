package com.cappielloantonio.tempo.sonic

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.LibraryRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.SonicMatch
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.Sonic
import com.cappielloantonio.tempo.util.NetworkUtil
import com.cappielloantonio.tempo.util.Preferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.robolectric.annotation.SQLiteMode
import java.util.concurrent.TimeUnit

/** AudioMuse's mixes through Navidrome: one answer, songs or unavailable, never a local stand-in (spec 2026-11-09 T3). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SonicRepositoryTest {
    private lateinit var server: FakeSubsonic
    private lateinit var library: InMemoryLibrary
    private lateinit var network: MockedStatic<NetworkUtil>
    private var offline = false
    private val repository = SonicRepository()

    /** Records the one answer; a second fails the test. */
    private class Recorder : SonicAnswer {
        var songs: List<String>? = null
        var unavailable = false
        private var answers = 0

        override fun onSongs(songs: List<Child>) {
            if (++answers > 1) fail("answered twice")
            this.songs = songs.map { it.id }
        }

        override fun onUnavailable() {
            if (++answers > 1) fail("answered twice")
            unavailable = true
        }
    }

    @Before
    fun setUp() {
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
        network = mockStatic(NetworkUtil::class.java)
        network.`when`<Boolean> { NetworkUtil.isOffline() }.thenAnswer { offline }
        library = InMemoryLibrary()
        library.seed {
            album(AlbumRow(id = "a1", name = "Album"))
            for (i in 0..6) song(SongRow(id = "t$i", albumId = "a1", title = "T$i", track = i + 1))
            album(AlbumRow(id = "empty", name = "Nothing synced"))
            album(AlbumRow(id = "single", name = "Single"))
            song(SongRow(id = "only", albumId = "single", title = "Only", track = 1))
        }
        Sonic.advertise("sonicSimilarity", "audioMuseRadio")
    }

    @After
    fun tearDown() {
        library.close()
        network.close()
        server.close()
    }

    private fun seed() = Child(id = "s1").apply { title = "One" }

    private fun similar(count: Int = 20) = Recorder().also { repository.similarTracks("s1", count, it); library.idle() }

    @Test
    fun offlineIsUnavailableWithoutARequest() {
        offline = true
        assertEquals(true, similar().unavailable)
        assertEquals(0, server.count("getSonicSimilarTracks"))
    }

    @Test
    fun withoutTheExtensionIsUnavailableWithoutARequest() {
        Sonic.advertise()
        assertEquals(true, similar().unavailable)
        assertEquals(0, server.count("getSonicSimilarTracks"))

        Sonic.advertise("sonicSimilarity")
        val radio = Recorder()
        repository.artistRadio("ar1", 50, radio)
        library.idle()
        assertEquals(true, radio.unavailable)
        assertEquals(0, server.count("getSonicArtistRadio"))
    }

    @Test
    fun withoutAnExtensionListAtAllIsUnavailable() {
        Preferences.setOpenSubsonic(false)
        assertEquals(true, similar().unavailable)
        assertEquals(0, server.count("getSonicSimilarTracks"))
    }

    @Test
    fun aRefusalIsUnavailable() {
        val r = Recorder()
        repository.similarTracks("s1", 20, r)
        server.only("getSonicSimilarTracks").refuse(0, "AudioMuse is down")
        library.idle()
        assertEquals(true, r.unavailable)
    }

    @Test
    fun anHttpErrorOrNoReplyIsUnavailable() {
        val a = Recorder()
        repository.similarTracks("s1", 20, a)
        server.last("getSonicSimilarTracks").httpError(502)
        val b = Recorder()
        repository.similarTracks("s1", 20, b)
        server.last("getSonicSimilarTracks").fail()
        library.idle()
        assertEquals(true, a.unavailable)
        assertEquals(true, b.unavailable)
    }

    @Test
    fun similarTracksAsksForTheCountAndDropsTheSeed() {
        val r = Recorder()
        repository.similarTracks("s1", 20, r)
        val call = server.only("getSonicSimilarTracks")
        assertEquals("s1", call.arg<String>(0))
        assertEquals(20, call.arg<Int>(1))
        Sonic.answer(call, "s2", "s1", "s3")
        library.idle()
        assertEquals(listOf("s2", "s3"), r.songs)
    }

    @Test
    fun anOkAnswerWithNothingIsEmptyNotUnavailable() {
        val r = Recorder()
        repository.similarTracks("s1", 20, r)
        server.only("getSonicSimilarTracks").reply { }
        library.idle()
        assertEquals(emptyList<String>(), r.songs)
    }

    private fun albumMix(count: Int = 20) = Recorder().also { repository.albumMix("a1", count, it); library.idle() }

    @Test
    fun albumMixSeedsFromFirstMiddleAndLast() {
        albumMix()
        val calls = server.calls("getSonicSimilarTracks")
        assertEquals(listOf("t0", "t3", "t6"), calls.map { it.arg<String>(0) })
        assertEquals(listOf(11, 11, 11), calls.map { it.arg<Int>(1) })
    }

    @Test
    fun albumMixInterleavesAndDropsTheAlbumAndRepeats() {
        val r = albumMix()
        val calls = server.calls("getSonicSimilarTracks")
        Sonic.answer(calls[0], "x1", "t2", "x2")
        Sonic.answer(calls[1], "x3", "x1")
        Sonic.answer(calls[2], "x4")
        library.idle()
        assertEquals(listOf("x1", "x3", "x4", "x2"), r.songs)
    }

    @Test
    fun albumMixIsCutToTheCount() {
        val r = albumMix(count = 3)
        val calls = server.calls("getSonicSimilarTracks")
        assertEquals(listOf(6, 6, 6), calls.map { it.arg<Int>(1) })
        Sonic.answer(calls[0], "x1", "x2")
        Sonic.answer(calls[1], "x3", "x4")
        Sonic.answer(calls[2], "x5")
        library.idle()
        assertEquals(listOf("x1", "x3", "x5"), r.songs)
    }

    // One seed has to answer for the whole mix: a third of it left a single with 11 songs of 20
    @Test
    fun aOneTrackAlbumAsksItsOnlySeedForTheWholeMix() {
        repository.albumMix("single", 20, Recorder())
        library.idle()
        val calls = server.calls("getSonicSimilarTracks")
        assertEquals(listOf("only"), calls.map { it.arg<String>(0) })
        assertEquals(listOf(25), calls.map { it.arg<Int>(1) })
    }

    @Test
    fun albumMixUsesWhatAnsweredWhenOneSeedFails() {
        val r = albumMix()
        val calls = server.calls("getSonicSimilarTracks")
        Sonic.answer(calls[0], "x1")
        calls[1].refuse(0, "down")
        Sonic.answer(calls[2], "x4")
        library.idle()
        assertEquals(listOf("x1", "x4"), r.songs)
    }

    @Test
    fun albumMixIsUnavailableWhenEverySeedFails() {
        val r = albumMix()
        server.calls("getSonicSimilarTracks").forEach { it.fail() }
        library.idle()
        assertEquals(true, r.unavailable)
    }

    @Test
    fun anAlbumWithoutSyncedTracksIsEmptyWithoutARequest() {
        val r = Recorder()
        repository.albumMix("empty", 20, r)
        library.idle()
        assertEquals(emptyList<String>(), r.songs)
        assertEquals(0, server.count("getSonicSimilarTracks"))
    }

    @Test
    fun artistRadioAsksForTheArtist() {
        val r = Recorder()
        repository.artistRadio("ar1", 50, r)
        val call = server.only("getSonicArtistRadio")
        assertEquals("ar1", call.arg<String>(0))
        assertEquals(50, call.arg<Int>(1))
        Sonic.answer(call, "s3", "s1")
        library.idle()
        assertEquals(listOf("s3", "s1"), r.songs)
    }

    // The local read fails (here: its database closed meanwhile)
    private fun answerThenFailTheLocalRead(switchAccount: Boolean): Recorder {
        library.holdReads()
        val r = Recorder()
        repository.similarTracks("s1", 20, r)
        Sonic.answer(server.only("getSonicSimilarTracks"), "x2")
        if (switchAccount) com.cappielloantonio.tempo.util.AccountScope.switched()
        library.db.close()
        library.runHeldRead()
        return r
    }

    @Test
    fun aFailedLocalReadStillPlaysNavidromesEntries() {
        assertEquals(listOf("x2"), answerThenFailTheLocalRead(switchAccount = false).songs)
    }

    @Test
    fun aFailedLocalReadAfterAnAccountSwitchIsUnavailable() {
        // Navidrome's entries are the old server's songs then: never queued against the new account
        val r = answerThenFailTheLocalRead(switchAccount = true)
        assertEquals(null, r.songs)
        assertEquals(true, r.unavailable)
    }

    @Test
    fun pathAsksFromAndToAndKeepsBothEnds() {
        val r = Recorder()
        repository.path(seed(), Child(id = "s9"), 25, r)
        val call = server.only("findSonicPath")
        assertEquals(listOf<Any>("s1", "s9", 25), listOf<Any>(call.arg<String>(0), call.arg<String>(1), call.arg<Int>(2)))
        Sonic.answer(call, "s1", "s5", "s9")
        library.idle()
        assertEquals(listOf("s1", "s5", "s9"), r.songs)
    }

    // ---- Warm-up (plan 3, T4) and Song Alchemy's raw answer ----

    /** Records the one raw answer; a second fails the test. */
    private class Matches : SonicMatches {
        var ids: List<String?>? = null
        var unavailable = false
        var answers = 0

        override fun onMatches(matches: List<SonicMatch>) {
            if (++answers > 1) fail("answered twice")
            ids = matches.map { it.entry?.id }
        }

        override fun onUnavailable() {
            if (++answers > 1) fail("answered twice")
            unavailable = true
        }
    }

    private fun clap() = Sonic.advertise("sonicSimilarity", "audioMuseClap")

    @Test
    fun warmupIsSentOnceAndItsReplyIgnored() {
        clap()
        repository.warmupText()
        server.only("warmupSonicText").refuse(0, "AudioMuse isn't available")
        library.idle()
        assertEquals(1, server.count("warmupSonicText"))
    }

    @Test
    fun warmupWithoutTheExtensionSendsNothing() {
        repository.warmupText()
        assertEquals(0, server.count("warmupSonicText"))
    }

    // ---- Song Alchemy (plan 4, T5) ----

    private fun alchemyOn() = Sonic.advertise("sonicSimilarity", "audioMuseAlchemy")

    private fun item(kind: BlendItem.Kind, id: String) = BlendItem(kind, id, id)

    private fun blend(): SonicBlend = SonicBlend()
        .with(item(BlendItem.Kind.SONG, "s1"), BlendSide.ADD)!!
        .with(item(BlendItem.Kind.ARTIST, "a1"), BlendSide.ADD)!!
        .with(item(BlendItem.Kind.SONG, "s2"), BlendSide.ADD)!!
        .with(item(BlendItem.Kind.ARTIST, "a2"), BlendSide.SUBTRACT)!!

    @Test
    fun alchemySendsEachIdInItsList() {
        alchemyOn()
        repository.alchemy(blend(), 50, Matches())
        val call = server.only("createSonicAlchemy")
        assertEquals(listOf("s1", "s2"), call.arg<List<String>>(0))
        assertEquals(listOf("a1"), call.arg<List<String>>(1))
        assertEquals(emptyList<String>(), call.arg<List<String>>(2))
        assertEquals(listOf("a2"), call.arg<List<String>>(3))
        assertEquals(50, call.arg<Int>(4))
        assertEquals(1.0, call.arg<Double>(5), 1e-9)
    }

    @Test
    fun alchemyReturnsTheRawMatchesInOrder() {
        alchemyOn()
        val m = Matches()
        repository.alchemy(blend(), 50, m)
        Sonic.answer(server.only("createSonicAlchemy"), "s9", "x1", "s3")
        library.idle()
        assertEquals(listOf("s9", "x1", "s3"), m.ids)
    }

    @Test
    fun alchemyWithoutTheExtensionSendsNothing() {
        val m = Matches()
        repository.alchemy(blend(), 50, m)
        library.idle()
        assertEquals(true, m.unavailable)
        assertEquals(0, server.count("createSonicAlchemy"))
    }

    @Test
    fun alchemyOfflineSendsNothing() {
        alchemyOn()
        offline = true
        val m = Matches()
        repository.alchemy(blend(), 50, m)
        library.idle()
        assertEquals(true, m.unavailable)
        assertEquals(0, server.count("createSonicAlchemy"))
    }

    @Test
    fun alchemyWithNoAddSendsNothing() {
        alchemyOn()
        val m = Matches()
        repository.alchemy(SonicBlend().with(item(BlendItem.Kind.ARTIST, "a2"), BlendSide.SUBTRACT)!!, 50, m)
        library.idle()
        assertEquals(true, m.unavailable)
        assertEquals(0, server.count("createSonicAlchemy"))
    }

    @Test
    fun aRefusedOrFailedAlchemyIsUnavailable() {
        alchemyOn()
        val answers = List(4) { Matches() }
        repository.alchemy(blend(), 50, answers[0])
        server.last("createSonicAlchemy").refuse(0, "AudioMuse isn't available: timeout")
        repository.alchemy(blend(), 50, answers[1])
        server.last("createSonicAlchemy").refuse(70, "not found")
        repository.alchemy(blend(), 50, answers[2])
        server.last("createSonicAlchemy").httpError(502)
        repository.alchemy(blend(), 50, answers[3])
        server.last("createSonicAlchemy").fail()
        library.idle()
        assertEquals(listOf(true, true, true, true), answers.map { it.unavailable })
    }

    @Test
    fun aCancelledAlchemyNeverAnswers() {
        alchemyOn()
        val m = Matches()
        repository.alchemy(blend(), 50, m).cancel()
        val call = server.only("createSonicAlchemy")
        assertEquals(true, call.isCanceled)
        Sonic.answer(call, "s1")
        library.idle()
        assertEquals(0, m.answers)
    }

    // ---- AudioMuse's LLM: Describe and Ask (plan 5, T4/T6) ----

    /** Records the one answer to a prompt; a second fails the test. */
    private class Prompted : SonicPrompted {
        var name: String? = null
        var ids: List<String?>? = null
        var unavailable = false
        var answers = 0

        override fun onAnswer(name: String?, matches: List<SonicMatch>) {
            if (++answers > 1) fail("answered twice")
            this.name = name
            ids = matches.map { it.entry?.id }
        }

        override fun onUnavailable() {
            if (++answers > 1) fail("answered twice")
            unavailable = true
        }
    }

    private fun llm() = Sonic.advertise("sonicSimilarity", "audioMuseClap", "audioMuseLlm")

    @Test
    fun promptSendsThePromptAndCount() {
        llm()
        repository.prompt("upbeat guitar", 200, Prompted())
        val call = server.only("createPromptPlaylist")
        assertEquals("upbeat guitar", call.arg<String>(0))
        assertEquals(200, call.arg<Int>(1))
    }

    @Test
    fun aPromptWithSymbolsIsOneParameter() {
        llm()
        repository.prompt("rock & roll #1 \uD83C\uDFB8", 200, Prompted())
        repository.prompt("ήρεμη μουσική", 200, Prompted())
        assertEquals(listOf("rock & roll #1 \uD83C\uDFB8", "ήρεμη μουσική"), server.calls("createPromptPlaylist").map { it.arg<String>(0) })
    }

    @Test
    fun promptAnswersTheNameAndTheMatchesInOrder() {
        llm()
        val p = Prompted()
        repository.prompt("drive", 200, p)
        server.only("createPromptPlaylist").reply { r ->
            r.name = "Drive"
            r.sonicMatch = listOf("s9", "x1", "s3").map { id -> SonicMatch().apply { entry = Child(id = id); similarity = -1.0 } }
        }
        library.idle()
        assertEquals("Drive", p.name)
        assertEquals(listOf("s9", "x1", "s3"), p.ids)
    }

    @Test
    fun aPromptAnswerWithoutANameGivesNull() {
        llm()
        val p = Prompted()
        repository.prompt("drive", 200, p)
        Sonic.answer(server.only("createPromptPlaylist"), "s1")
        library.idle()
        assertEquals(1, p.answers)
        assertEquals(null, p.name)
        assertEquals(listOf("s1"), p.ids)
    }

    @Test
    fun promptSendsWithoutTheLlmAdvertised() {
        // No CLAP fallback in Tempo and no hiding for the LLM: an LLM that's off answers code 0
        Sonic.advertise("audioMuseClap")
        repository.prompt("drive", 200, Prompted())
        assertEquals(1, server.count("createPromptPlaylist"))
    }

    @Test
    fun thePromptCallWaitsPastTwoMinutes() {
        llm()
        repository.prompt("drive", 200, Prompted())
        assertEquals(TimeUnit.SECONDS.toNanos(150), server.only("createPromptPlaylist").timeout().timeoutNanos())
        alchemyOn()
        repository.alchemy(blend(), 50, Matches())
        assertEquals(0L, server.only("createSonicAlchemy").timeout().timeoutNanos())
    }

    @Test
    fun promptOfflineOrBlankSendsNothing() {
        llm()
        val blank = Prompted()
        repository.prompt("   ", 200, blank)
        offline = true
        val away = Prompted()
        repository.prompt("drive", 200, away)
        library.idle()
        assertEquals(listOf(true, true), listOf(blank.unavailable, away.unavailable))
        assertEquals(0, server.count("createPromptPlaylist"))
    }

    @Test
    fun aRefusedOrFailedPromptIsUnavailable() {
        llm()
        val answers = List(4) { Prompted() }
        repository.prompt("drive", 200, answers[0])
        server.last("createPromptPlaylist").refuse(0, "AudioMuse isn't available: the prompt playlist is off")
        repository.prompt("drive", 200, answers[1])
        server.last("createPromptPlaylist").httpError(502)
        repository.prompt("drive", 200, answers[2])
        server.last("createPromptPlaylist").fail()
        repository.prompt("drive", 200, answers[3])
        server.last("createPromptPlaylist").timeOut()
        library.idle()
        assertEquals(listOf(true, true, true, true), answers.map { it.unavailable })
    }

    @Test
    fun aCancelledPromptNeverAnswers() {
        llm()
        val p = Prompted()
        repository.prompt("drive", 200, p).cancel()
        val call = server.only("createPromptPlaylist")
        assertEquals(true, call.isCanceled)
        Sonic.answer(call, "s1")
        library.idle()
        assertEquals(0, p.answers)
    }

    @Test
    fun thePromptLimitsAreShared() {
        assertEquals(200, SonicRepository.PROMPT_COUNT)
        assertEquals(300, SonicRepository.PROMPT_MAX)
    }

    // ---- Same-audio repeats (plan 7, T8) ----

    @Test
    fun similarTracksDropsCopiesOfTheSeedAndOfEachOther() {
        library.seed { sameAudio("s1", "s2"); sameAudio("s3", "s4") }
        val r = Recorder()
        repository.similarTracks("s1", 20, r)
        Sonic.answer(server.only("getSonicSimilarTracks"), "s2", "s3", "s4", "s5")
        library.idle()
        assertEquals(listOf("s3", "s5"), r.songs)
    }

    @Test
    fun albumMixDropsCopiesOfTheAlbumsTracks() {
        library.seed { sameAudio("t2", "x2") }
        val r = albumMix()
        val calls = server.calls("getSonicSimilarTracks")
        Sonic.answer(calls[0], "x1", "x2")
        Sonic.answer(calls[1], "x3")
        Sonic.answer(calls[2], "x4")
        library.idle()
        assertEquals(listOf("x1", "x3", "x4"), r.songs)
    }

    @Test
    fun albumMixKeepsItsCountWhenRepeatsAreDropped() {
        library.seed { sameAudio("x1", "x3") }
        val r = albumMix(count = 3)
        val calls = server.calls("getSonicSimilarTracks")
        Sonic.answer(calls[0], "x1", "x2")
        Sonic.answer(calls[1], "x3", "x5")
        Sonic.answer(calls[2], "x4")
        library.idle()
        // Interleaved x1 x3 x4 x2 x5; x3 goes, then the first three
        assertEquals(listOf("x1", "x4", "x2"), r.songs)
    }

    @Test
    fun albumMixKeepsItsCountWhenSongsOutsideTheFolderGo() {
        library.db.syncDao().replaceLibraries(listOf(LibraryRow(1, "Music"), LibraryRow(2, "Other")))
        library.seed {
            // Library 1 needs an album of its own to be chosen
            album(AlbumRow(id = "mine", name = "Here", libraryId = 1))
            album(AlbumRow(id = "other", name = "Elsewhere", libraryId = 2))
            song(SongRow(id = "x1", albumId = "other", title = "X1", libraryId = 2))
        }
        LocalLibrary.get().reloadLibraries()
        Preferences.setServerId("s1")
        Preferences.setActiveMusicFolderId("1")
        assertEquals("library 1 chosen", 1, LocalLibrary.get().libraryFilter())
        val r = albumMix(count = 2)
        val calls = server.calls("getSonicSimilarTracks")
        Sonic.answer(calls[0], "x1", "x2")
        Sonic.answer(calls[1], "x3")
        Sonic.answer(calls[2])
        library.idle()
        assertEquals(listOf("x3", "x2"), r.songs)
    }

    @Test
    fun albumMixFallbackIsCutToTheCount() {
        val r = albumMix(count = 2)
        val calls = server.calls("getSonicSimilarTracks")
        library.holdReads()
        Sonic.answer(calls[0], "x1", "x2")
        Sonic.answer(calls[1], "x3")
        Sonic.answer(calls[2], "x4")
        library.db.close()
        library.runHeldRead()
        assertEquals(listOf("x1", "x3"), r.songs)
    }

    @Test
    fun artistRadioDropsRepeats() {
        library.seed { sameAudio("r1", "r3") }
        val r = Recorder()
        repository.artistRadio("ar1", 50, r)
        Sonic.answer(server.only("getSonicArtistRadio"), "r1", "r2", "r3")
        library.idle()
        assertEquals(listOf("r1", "r2"), r.songs)
    }

    @Test
    fun aJourneyKeepsRepeats() {
        library.seed { sameAudio("s5", "s6") }
        val r = Recorder()
        repository.path(seed(), Child(id = "s9"), 25, r)
        Sonic.answer(server.only("findSonicPath"), "s1", "s5", "s6", "s9")
        library.idle()
        assertEquals(listOf("s1", "s5", "s6", "s9"), r.songs)
    }
}
