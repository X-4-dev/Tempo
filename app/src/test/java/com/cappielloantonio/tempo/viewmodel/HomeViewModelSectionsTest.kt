package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.interfaces.StarCallback
import com.cappielloantonio.tempo.model.Chronology
import com.cappielloantonio.tempo.model.Favorite
import com.cappielloantonio.tempo.model.HomeSector
import com.cappielloantonio.tempo.repository.AlbumRepository
import com.cappielloantonio.tempo.repository.ArtistRepository
import com.cappielloantonio.tempo.repository.ChronologyRepository
import com.cappielloantonio.tempo.repository.FavoriteRepository
import com.cappielloantonio.tempo.repository.PlaylistRepository
import com.cappielloantonio.tempo.repository.SharingRepository
import com.cappielloantonio.tempo.repository.SongRepository
import com.cappielloantonio.tempo.repository.StarredSyncRepository
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.Share
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.Preferences
import com.google.gson.Gson
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.isNull
import org.mockito.ArgumentMatchers.nullable
import org.mockito.MockedConstruction
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.Calendar
import java.util.Date

/**
 * The parts of Home's view model HomeViewModelTest doesn't cover: "Your top songs" and its period
 * menu, the new releases section, the reload after a library change, which sections are set up,
 * the shares section, and the offline star queue for albums and artists.
 */
@org.junit.runner.RunWith(androidx.test.ext.junit.runners.AndroidJUnit4::class)
@org.robolectric.annotation.SQLiteMode(org.robolectric.annotation.SQLiteMode.Mode.NATIVE)
class HomeViewModelSectionsTest {
    private lateinit var library: com.cappielloantonio.tempo.testing.InMemoryLibrary
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var app: MockedStatic<App>
    private lateinit var store: FakePreferences
    private val constructions = mutableListOf<MockedConstruction<*>>()

    private class TopSongsRequest(val server: String?, val start: Long, val end: Long) {
        val answer = MutableLiveData<List<Chronology>>()
    }

    private val topSongsRequests = mutableListOf<TopSongsRequest>()
    private val albumRequests = mutableListOf<Pair<String, MutableLiveData<List<AlbumID3>>>>()
    private val decadeRequests = mutableListOf<MutableLiveData<List<Int>>>()
    private val randomSampleRequests = mutableListOf<MutableLiveData<List<com.cappielloantonio.tempo.subsonic.models.Child>>>()
    private val shareRequests = mutableListOf<MutableLiveData<List<Share>>>()
    private var queuedStars = listOf<Favorite>()

    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
        Preferences.setServerId("srv-1")
        // The songs played are synced: Top songs shows only those (plan deviation 22)
        library = com.cappielloantonio.tempo.testing.InMemoryLibrary().apply {
            stored(songs = listOf("a", "b", "this month", "this week", "this week, after a new play"))
            answerInPlace()
        }

        constructions += mockConstruction(ChronologyRepository::class.java) { repository, _ ->
            `when`(repository.getChronology(nullable(String::class.java), anyLong(), anyLong(), anyInt())).thenAnswer {
                TopSongsRequest(it.getArgument(0), it.getArgument(1), it.getArgument(2)).also(topSongsRequests::add).answer
            }
        }
        constructions += mockConstruction(AlbumRepository::class.java) { repository, _ ->
            `when`(repository.getAlbums(anyString(), anyInt(), nullable(Int::class.javaObjectType), nullable(Int::class.javaObjectType))).thenAnswer {
                (it.getArgument<String>(0) to MutableLiveData<List<AlbumID3>>()).also(albumRequests::add).second
            }
            `when`(repository.decades).thenAnswer { MutableLiveData<List<Int>>().also(decadeRequests::add) }
            `when`(repository.getStarredAlbums(anyBoolean(), anyInt())).thenAnswer { MutableLiveData<List<AlbumID3>>() }
        }
        constructions += mockConstruction(SongRepository::class.java) { repository, _ ->
            `when`(repository.getStarredSongs(anyBoolean(), anyInt())).thenAnswer { MutableLiveData<List<com.cappielloantonio.tempo.subsonic.models.Child>>() }
            `when`(repository.getRandomSample(anyInt(), nullable(Int::class.javaObjectType), nullable(Int::class.javaObjectType)))
                .thenAnswer { MutableLiveData<List<com.cappielloantonio.tempo.subsonic.models.Child>>().also(randomSampleRequests::add) }
        }
        constructions += mockConstruction(SharingRepository::class.java) { repository, _ ->
            // The repository's LiveData starts with an empty placeholder before the answer
            `when`(repository.shares).thenAnswer { MutableLiveData<List<Share>>(emptyList()).also(shareRequests::add) }
        }
        constructions += mockConstruction(FavoriteRepository::class.java) { repository, _ ->
            `when`(repository.favorites).thenAnswer { queuedStars }
        }
        constructions += mockConstruction(ArtistRepository::class.java)
        constructions += mockConstruction(PlaylistRepository::class.java)
        constructions += mockConstruction(StarredSyncRepository::class.java)
    }

    @After
    fun tearDown() {
        library.close()
        constructions.reversed().forEach { it.close() }
        app.close()
    }

    private fun viewModel() = HomeViewModel(mock(Application::class.java))

    @Suppress("UNCHECKED_CAST")
    private fun <T> repository(type: Class<T>): T =
        constructions.first { it.constructed().firstOrNull()?.let(type::isInstance) == true }.constructed().last() as T

    private fun played(id: String) = Chronology(id)

    // ---- "Your top songs" and its period menu --------------------------------------------------

    private val week = 7 * 24 * 60 * 60 * 1000L
    private val hour = 60 * 60 * 1000L

    private fun assertWindow(request: TopSongsRequest, weeks: Int, before: Long, after: Long) {
        assertEquals("srv-1", request.server)
        assertTrue("starts now", request.start in before..after)
        // A daylight-saving change inside the window moves the wall-clock week by an hour
        assertEquals(weeks * week.toDouble(), (request.start - request.end).toDouble(), hour.toDouble())
    }

    @Test
    fun topSongsStartWithTheWeekUntilNow() {
        val before = System.currentTimeMillis()
        viewModel().getChronologySample(owner)
        val after = System.currentTimeMillis()

        assertWindow(topSongsRequests.single(), 1, before, after)
    }

    @Test
    fun theMenuOffersLastWeekMonthAndYear() {
        val viewModel = viewModel()
        val before = System.currentTimeMillis()
        viewModel.changeChronologyPeriod(owner, 0)
        viewModel.changeChronologyPeriod(owner, 1)
        viewModel.changeChronologyPeriod(owner, 2)
        val after = System.currentTimeMillis()

        assertWindow(topSongsRequests[0], 1, before, after)
        assertWindow(topSongsRequests[1], 4, before, after)
        assertWindow(topSongsRequests[2], 52, before, after)
    }

    @Test
    fun choosingAPeriodShowsItsSongs() {
        val viewModel = viewModel()
        val topSongs = viewModel.getChronologySample(owner)
        topSongsRequests[0].answer.value = listOf(played("this week"))

        viewModel.changeChronologyPeriod(owner, 1)
        topSongsRequests[1].answer.value = listOf(played("this month"))

        assertEquals(listOf("this month"), topSongs.value!!.map { it.id })
    }

    // Each answer is trimmed to synced songs on the library's readers, which may finish in any order:
    // the previous period's list must not land last and replace the one chosen
    @Test
    fun anOlderPeriodsListFinishingLastIsDropped() {
        val viewModel = viewModel()
        val topSongs = viewModel.getChronologySample(owner)
        library.holdReads()
        topSongsRequests[0].answer.value = listOf(played("this week"))
        viewModel.changeChronologyPeriod(owner, 1)
        topSongsRequests[1].answer.value = listOf(played("this month"))

        library.runNewestHeldRead()
        library.runNewestHeldRead()

        assertEquals(listOf("this month"), topSongs.value!!.map { it.id })
    }

    @Test
    fun aNewPlayDoesntBringBackThePreviousPeriod() {
        // Room answers a query again on every play: last week's used to overwrite the month shown
        val viewModel = viewModel()
        val topSongs = viewModel.getChronologySample(owner)
        topSongsRequests[0].answer.value = listOf(played("this week"))
        viewModel.changeChronologyPeriod(owner, 1)
        topSongsRequests[1].answer.value = listOf(played("this month"))

        topSongsRequests[0].answer.value = listOf(played("this week, after a new play"))

        assertEquals(listOf("this month"), topSongs.value!!.map { it.id })
    }

    @Test
    fun aNewPlayUpdatesThePeriodShown() {
        val viewModel = viewModel()
        val topSongs = viewModel.getChronologySample(owner)
        viewModel.changeChronologyPeriod(owner, 2)

        topSongsRequests[1].answer.value = listOf(played("a"))
        topSongsRequests[1].answer.value = listOf(played("a"), played("b"))

        assertEquals(listOf("a", "b"), topSongs.value!!.map { it.id })
    }

    // ---- New releases --------------------------------------------------------------------------

    private fun album(id: String, created: Date?) = AlbumID3().apply { this.id = id; this.created = created }

    private fun date(month: Int, day: Int) = Calendar.getInstance().apply { clear(); set(2026, month - 1, day) }.time

    @Test
    fun newReleasesAreThisYearsTwentyNewestWithUndatedLast() {
        val releases = viewModel().getRecentlyReleasedAlbums(owner)
        val (type, answer) = albumRequests.single()
        assertEquals("byYear", type)
        verify(repository(AlbumRepository::class.java)).getAlbums("byYear", 500, Calendar.getInstance().get(Calendar.YEAR), Calendar.getInstance().get(Calendar.YEAR))

        // 22 dated albums, one a day from January 1st, and one without a date
        answer.value = (1..22).map { album("d$it", date(1, it)) } + album("undated", null)

        assertEquals(20, releases.value!!.size)
        assertEquals("d22", releases.value!!.first().id)
        assertEquals("d3", releases.value!!.last().id)
    }

    @Test
    fun undatedReleasesComeAfterTheDatedOnes() {
        val releases = viewModel().getRecentlyReleasedAlbums(owner)
        albumRequests.single().second.value = listOf(album("undated", null), album("march", date(3, 1)), album("may", date(5, 1)))

        assertEquals(listOf("may", "march", "undated"), releases.value!!.map { it.id })
    }

    @Test
    fun newReleasesWithoutAnAnswerStayUnset() {
        val releases = viewModel().getRecentlyReleasedAlbums(owner)
        albumRequests.single().second.value = null

        assertNull(releases.value)
    }

    // ---- Which sections Home sets up -----------------------------------------------------------

    private fun saveSectors(vararg sectors: HomeSector) {
        store.edit().putString("home_sector_list", Gson().toJson(sectors.toList())).apply()
    }

    @Test
    fun withoutASavedLayoutEverySectionIsSetUp() {
        assertFalse(viewModel().checkHomeSectorVisibility(Constants.HOME_SECTOR_FLASHBACK))
    }

    @Test
    fun aSavedLayoutSkipsTheSectionsItLacksOrHides() {
        // The name says the opposite: true means "hidden". A section unticked in the rearrangement
        // stays in the list (with isVisible false); it used to be set up, asking the server for
        // content nobody saw.
        saveSectors(
            HomeSector(Constants.HOME_SECTOR_DISCOVERY, "Discovery", true, 0),
            HomeSector(Constants.HOME_SECTOR_FLASHBACK, "Flashback", false, 1),
        )
        val viewModel = viewModel()

        assertFalse(viewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_DISCOVERY))
        assertTrue(viewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_FLASHBACK))
        assertTrue(viewModel.checkHomeSectorVisibility(Constants.HOME_SECTOR_NEW_RELEASES))
        assertEquals(listOf(Constants.HOME_SECTOR_DISCOVERY, Constants.HOME_SECTOR_FLASHBACK), viewModel.homeSectorList.map { it.id })
    }

    // ---- After a library change ----------------------------------------------------------------

    @Test
    fun aLibraryChangeRefetchesTheLibrarySectionsHomeHasIntoWhatItShows() {
        saveSectors(
            HomeSector(Constants.HOME_SECTOR_DISCOVERY, "Discovery", true, 0),
            HomeSector(Constants.HOME_SECTOR_MOST_PLAYED, "Most played", true, 1),
        )
        val viewModel = viewModel()
        val discovery = viewModel.getDiscoverSongSample(owner)
        val mostPlayed = viewModel.getMostPlayedAlbums(owner)
        albumRequests.clear()
        randomSampleRequests.clear()

        // A synced library: only those can be chosen, any other choice counts as all (plan deviation 25)
        library.seed { album(com.cappielloantonio.tempo.library.db.AlbumRow(id = "in-2", name = "In 2", libraryId = 2)) }
        library.db.syncDao().replaceLibraries(listOf(com.cappielloantonio.tempo.library.db.LibraryRow(2, "Two")))
        com.cappielloantonio.tempo.library.LocalLibrary.get().reloadLibraries()
        Preferences.setActiveMusicFolderId("2")
        viewModel.reloadIfMusicFolderChanged(owner)

        assertEquals("only the sections on Home", listOf("frequent"), albumRequests.map { it.first })
        assertEquals(1, randomSampleRequests.size)
        assertTrue("no decades: Flashback isn't on Home", decadeRequests.isEmpty())

        albumRequests.single().second.value = listOf(AlbumID3().apply { id = "from library 2" })
        assertEquals("the section on screen gets the new answer", "from library 2", mostPlayed.value!!.single().id)
        assertSame(discovery, viewModel.getDiscoverSongSample(owner))
    }

    @Test
    fun withoutALibraryChangeNothingIsAskedAgain() {
        val viewModel = viewModel()
        viewModel.getMostPlayedAlbums(owner)
        albumRequests.clear()

        viewModel.reloadIfMusicFolderChanged(owner)

        assertTrue(albumRequests.isEmpty())
    }

    // ---- After a listening check that changed loves or plays (FOLLOWUPS 1.13, 2) ------------------

    @Test
    fun changedLovesReadTheStarredSectionsOnHomeAgainAndNothingElse() {
        saveSectors(
            HomeSector(Constants.HOME_SECTOR_STARRED_TRACKS, "Starred tracks", true, 0),
            HomeSector(Constants.HOME_SECTOR_LAST_PLAYED, "Recently played", true, 1),
            HomeSector(Constants.HOME_SECTOR_STARRED_ALBUMS, "Starred albums", false, 2),
            HomeSector(Constants.HOME_SECTOR_DISCOVERY, "Discovery", true, 3),
        )
        val viewModel = viewModel()
        val songs = repository(SongRepository::class.java)

        viewModel.reloadLoves(owner)

        assertTrue("Recently played isn't built from loves", albumRequests.isEmpty())
        verify(songs).getStarredSongs(true, 20)
        verify(repository(AlbumRepository::class.java), never()).getStarredAlbums(anyBoolean(), anyInt())
        assertTrue("Discovery isn't built from listening", randomSampleRequests.isEmpty())
    }

    @Test
    fun changedPlaysReadOnlyRecentlyPlayedAgain() {
        saveSectors(
            HomeSector(Constants.HOME_SECTOR_STARRED_TRACKS, "Starred tracks", true, 0),
            HomeSector(Constants.HOME_SECTOR_LAST_PLAYED, "Recently played", true, 1),
        )
        val viewModel = viewModel()
        val songs = repository(SongRepository::class.java)

        viewModel.reloadPlays(owner)

        assertEquals(listOf("recent"), albumRequests.map { it.first })
        verify(songs, never()).getStarredSongs(anyBoolean(), anyInt())
    }

    @Test
    fun eachListeningChangeIsReadOnce() {
        val loves = com.cappielloantonio.tempo.library.LocalListening.lovesChanges().value!!
        val plays = com.cappielloantonio.tempo.library.LocalListening.playsChanges().value!!
        val viewModel = viewModel()

        assertFalse("already there when Home was made", viewModel.lovesChanged(loves))
        assertTrue(viewModel.lovesChanged(loves + 1))
        assertFalse(viewModel.lovesChanged(loves + 1))
        assertFalse(viewModel.playsChanged(plays))
        assertTrue(viewModel.playsChanged(plays + 1))
    }

    // ---- Shares --------------------------------------------------------------------------------

    @Test
    fun sharesTakeTheAnswerNotThePlaceholder() {
        // The empty placeholder used to hide the section on every resume until the answer
        val shares = viewModel().getShares(owner)
        assertNull(shares.value)

        shareRequests.single().value = listOf(Share().apply { id = "sh-1" })
        assertEquals("sh-1", shares.value!!.single().id)
    }

    @Test
    fun aRefreshKeepsTheSharesShownUntilItsAnswer() {
        val viewModel = viewModel()
        val shares = viewModel.getShares(owner)
        shareRequests.single().value = listOf(Share().apply { id = "sh-1" })

        viewModel.refreshShares(owner)
        assertEquals("sh-1", shares.value!!.single().id)

        shareRequests.last().value = listOf(Share().apply { id = "sh-2" })
        assertEquals("sh-2", shares.value!!.single().id)
    }

    // ---- Offline star queue: albums and artists ------------------------------------------------

    @Test
    fun aQueuedAlbumUnstarAndArtistStarGoToTheirItems() {
        queuedStars = listOf(
            Favorite(1_000, null, "al-1", null, false),
            Favorite(1_001, null, null, "ar-1", true),
        )

        viewModel()

        val favorites = repository(FavoriteRepository::class.java)
        verify(favorites).unstar(isNull(), org.mockito.ArgumentMatchers.eq("al-1"), isNull(), any(StarCallback::class.java))
        verify(favorites).star(isNull(), isNull(), org.mockito.ArgumentMatchers.eq("ar-1"), any(StarCallback::class.java))
        verify(favorites, never()).delete(any())
    }
}
