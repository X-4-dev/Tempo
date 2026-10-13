package com.cappielloantonio.tempo.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Directory
import com.cappielloantonio.tempo.subsonic.models.Genre
import com.cappielloantonio.tempo.subsonic.models.Genres
import com.cappielloantonio.tempo.subsonic.models.Indexes
import com.cappielloantonio.tempo.subsonic.models.InternetRadioStation
import com.cappielloantonio.tempo.subsonic.models.InternetRadioStations
import com.cappielloantonio.tempo.subsonic.models.MusicFolder
import com.cappielloantonio.tempo.subsonic.models.MusicFolders
import com.cappielloantonio.tempo.subsonic.models.NewestPodcasts
import com.cappielloantonio.tempo.subsonic.models.PlayQueue
import com.cappielloantonio.tempo.subsonic.models.PodcastChannel
import com.cappielloantonio.tempo.subsonic.models.PodcastEpisode
import com.cappielloantonio.tempo.subsonic.models.Podcasts
import com.cappielloantonio.tempo.subsonic.models.ScanStatus
import com.cappielloantonio.tempo.subsonic.models.SearchResult3
import com.cappielloantonio.tempo.subsonic.models.Share
import com.cappielloantonio.tempo.subsonic.models.Shares
import com.cappielloantonio.tempo.interfaces.ScanCallback
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakeSubsonic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The request handling of the repositories behind the Library, Podcast, Radio and Search screens. */
class LibraryRepositoriesRequestsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var database: FakeDatabase

    @Before
    fun setUp() {
        server = FakeSubsonic()
        database = FakeDatabase()
        GenreRepository.forgetGenres()
    }

    @After
    fun tearDown() {
        database.close()
        server.close()
    }

    private fun channel(id: String) = PodcastChannel().apply { this.id = id }

    private fun station(id: String) = InternetRadioStation().apply { this.id = id }

    private fun genre(name: String?) = Genre().apply { genre = name }

    private fun folder(id: String, title: String) = Child(id = id, isDir = true, title = title)

    private fun file(id: String, track: Int = 0) = Child(id = id, track = track)

    // Podcasts

    @Test
    fun podcastChannelsAnswerTheChannels() {
        val channels = PodcastRepository().getPodcastChannels(true, "c")

        val call = server.only("getPodcasts")
        assertEquals(true, call.arg<Boolean>(0))
        assertEquals("c", call.arg<String>(1))
        call.reply { it.podcasts = Podcasts().apply { this.channels = listOf(channel("c")) } }

        assertEquals(listOf("c"), channels.value?.map { it.id })
    }

    @Test
    fun aFailedPodcastRequestKeepsThePlaceholder() {
        val channels = PodcastRepository().getPodcastChannels(false, null)
        val episodes = PodcastRepository().getNewestPodcastEpisodes(5)
        val channelsPlaceholder = channels.value
        val episodesPlaceholder = episodes.value

        server.only("getPodcasts").fail()
        server.only("getNewestPodcasts").httpError(501)

        assertSame(channelsPlaceholder, channels.value)
        assertSame(episodesPlaceholder, episodes.value)
    }

    @Test
    fun newestEpisodesAnswerTheEpisodes() {
        val episodes = PodcastRepository().getNewestPodcastEpisodes(5)

        assertEquals(5, server.only("getNewestPodcasts").arg<Int>(0))
        server.only("getNewestPodcasts").reply {
            it.newestPodcasts = NewestPodcasts().apply { this.episodes = listOf(PodcastEpisode().apply { id = "e" }) }
        }

        assertEquals(listOf("e"), episodes.value?.map { it.id })
    }

    @Test
    fun podcastEditsAreSent() {
        val podcasts = PodcastRepository()
        podcasts.refreshPodcasts()
        podcasts.createPodcastChannel("http://feed")
        podcasts.deletePodcastChannel("c")
        podcasts.deletePodcastEpisode("e")
        podcasts.downloadPodcastEpisode("d")

        assertEquals(
            listOf("refreshPodcasts", "createPodcastChannel", "deletePodcastChannel", "deletePodcastEpisode", "downloadPodcastEpisode"),
            server.methods()
        )
        assertEquals("http://feed", server.only("createPodcastChannel").arg<String>(0))
        assertTrue(server.only("downloadPodcastEpisode").isSent)
        server.only("deletePodcastEpisode").fail()
    }

    // Radio

    @Test
    fun radioStationsAnswerTheStations() {
        val stations = RadioRepository().getInternetRadioStations()

        server.only("getInternetRadioStations").reply {
            it.internetRadioStations = InternetRadioStations().apply { internetRadioStations = listOf(station("r")) }
        }

        assertEquals(listOf("r"), stations.value?.map { it.id })
    }

    @Test
    fun radioEditsPassTheStreamFirst() {
        val radio = RadioRepository()
        radio.createInternetRadioStation("Name", "http://stream", "http://home")
        radio.updateInternetRadioStation("id", "Name", "http://stream", "http://home")
        radio.deleteInternetRadioStation("id")

        val create = server.only("createInternetRadioStation")
        assertEquals(listOf("http://stream", "Name", "http://home"), listOf(create.arg<String>(0), create.arg<String>(1), create.arg<String>(2)))
        val update = server.only("updateInternetRadioStation")
        assertEquals(listOf("id", "http://stream", "Name", "http://home"), (0..3).map { update.arg<String>(it) })
        assertEquals("id", server.only("deleteInternetRadioStation").arg<String>(0))
    }

    // Shares

    @Test
    fun sharesAnswerTheShares() {
        val shares = SharingRepository().getShares()

        server.only("getShares").reply { it.shares = Shares().apply { this.shares = listOf(Share().apply { id = "s" }) } }

        assertEquals(listOf("s"), shares.value?.map { it.id })
    }

    @Test
    fun aNewShareAnswersTheShareOrNull() {
        val created = SharingRepository().createShare("song", "desc", 123L)
        val failed = SharingRepository().createShare("song", null, null)

        val create = server.calls("createShare")[0]
        assertEquals(listOf<Any?>("song", "desc", 123L), listOf(create.arg<String>(0), create.arg<String>(1), create.arg<Long>(2)))
        create.reply { it.shares = Shares().apply { shares = listOf(Share().apply { id = "new" }) } }
        server.calls("createShare")[1].fail()

        assertEquals("new", created.value?.id)
        assertTrue(failed.isInitialized)
        assertNull(failed.value)
    }

    @Test
    fun aNewShareMissingFromTheReplyAnswersNull() {
        val created = SharingRepository().createShare("song", null, null)

        server.only("createShare").reply { it.shares = Shares().apply { shares = emptyList() } }

        assertTrue(created.isInitialized)
        assertNull(created.value)
    }

    @Test
    fun shareEditsAreSent() {
        SharingRepository().updateShare("s", "desc", 5L)
        SharingRepository().deleteShare("s")

        assertEquals(5L, server.only("updateShare").arg<Long>(2))
        assertEquals("s", server.only("deleteShare").arg<String>(0))
    }

    // Folders

    @Test
    fun musicFoldersIndexesAndDirectoriesAnswerOnlyAReply() {
        val directories = DirectoryRepository()
        val folders = directories.getMusicFolders()
        val indexes = directories.getIndexes("1", 10L)
        val directory = directories.getMusicDirectory("d")
        val failed = directories.getMusicDirectory("e")

        server.only("getMusicFolders").reply { it.musicFolders = MusicFolders().apply { musicFolders = listOf(MusicFolder("1", "Music")) } }
        server.only("getIndexes").reply { it.indexes = Indexes().apply { lastModified = 7 } }
        server.calls("getMusicDirectory")[0].reply { it.directory = Directory().apply { id = "d" } }
        server.calls("getMusicDirectory")[1].fail()

        assertEquals(listOf("1"), folders.value?.map { it.id })
        assertEquals(10L, server.only("getIndexes").arg<Long>(1))
        assertEquals(7L, indexes.value?.lastModified)
        assertEquals("d", directory.value?.id)
        assertFalse(failed.isInitialized)
    }

    @Test
    fun folderSongsAreEachSubfolderThenTheFolderFilesInOrder() {
        var songs: List<Child>? = null
        DirectoryRepository().getFolderSongs("root") { songs = it }

        server.only("getMusicDirectory").reply {
            it.directory = Directory().apply {
                children = listOf(
                    file("own2", 2), folder("b", "B side"), file("own1", 1),
                    Child(id = "clip", isVideo = true), folder("a", "A side")
                )
            }
        }
        val subfolders = server.calls("getMusicDirectory").drop(1)
        assertEquals(listOf("a", "b"), subfolders.map { it.arg<String>(0) })
        subfolders[1].reply { it.directory = Directory().apply { children = listOf(file("b1")) } }
        assertNull(songs)
        subfolders[0].fail()

        assertEquals(listOf("b1", "own1", "own2"), songs?.map { it.id })
    }

    // Search

    @Test
    fun suggestionsAreArtistsAlbumsThenSongsWithoutRepeats() {
        var suggestions: List<String>? = null
        SearchingRepository().getSuggestions("que") { suggestions = it }

        val call = server.only("search3")
        assertEquals(listOf<Any>("que", 5, 5, 5), (0..3).map { call.arg<Any>(it) })
        call.reply {
            it.searchResult3 = SearchResult3().apply {
                artists = listOf(ArtistID3().apply { name = "Queen" })
                albums = listOf(AlbumID3().apply { name = "Queen" }, AlbumID3().apply { name = "Innuendo" })
                songs = listOf(Child(id = "s", title = "Bohemian"))
            }
        }

        assertEquals(listOf("Queen", "Innuendo", "Bohemian"), suggestions)
    }

    @Test
    fun cancelledSuggestionsAnswerNothing() {
        var suggestions: List<String>? = null
        val request = SearchingRepository().getSuggestions("que") { suggestions = it }

        request.cancel()
        server.only("search3").reply { it.searchResult3 = SearchResult3().apply { artists = listOf(ArtistID3().apply { name = "Queen" }) } }

        assertNull(suggestions)
    }

    @Test
    fun searchAnswersTheResultOrAnEmptyOne() {
        val results = mutableListOf<SearchResult3>()
        var failures = 0
        SearchingRepository().search3("q", { results.add(it) }, { failures++ })
        SearchingRepository().search3("r", { results.add(it) }, { failures++ })

        val found = SearchResult3().apply { songs = listOf(Child(id = "s")) }
        server.calls("search3")[0].reply { it.searchResult3 = found }
        // A reply without "searchResult3": nothing matched
        server.calls("search3")[1].reply { }

        assertEquals(listOf<Any?>(found, null), listOf(results[0], results[1].songs))
        assertEquals(0, failures)
    }

    @Test
    fun aSearchWithoutAnAnswerFails() {
        var failures = 0
        repeat(3) { SearchingRepository().search3("q", { }, { failures++ }) }

        server.calls("search3")[0].fail()
        server.calls("search3")[1].httpError(504)
        server.calls("search3")[2].refuse(0, "error")

        assertEquals(3, failures)
    }

    @Test
    fun aCancelledSearchAnswersNothing() {
        var answers = 0
        val request = SearchingRepository().search3("q", { answers++ }, { answers++ })

        request.cancel()
        server.only("search3").fail()

        assertEquals(0, answers)
    }

    // Genres

    @Test
    fun allGenresAreSortedByName() {
        val genres = GenreRepository().getGenres(false, -1)

        server.only("getGenres").reply { it.genres = Genres().apply { this.genres = listOf(genre("Rock"), genre("Ambient"), genre("Jazz")) } }

        assertEquals(listOf("Ambient", "Jazz", "Rock"), genres.value?.map { it.genre })
    }

    @Test
    fun aGenreWithoutANameIsSortedLast() {
        val genres = GenreRepository().getGenres(false, -1)

        server.only("getGenres").reply { it.genres = Genres().apply { this.genres = listOf(genre("Rock"), genre(null), genre("Ambient")) } }

        assertEquals(listOf("Ambient", "Rock", null), genres.value?.map { it.genre })
    }

    @Test
    fun aGenreSampleIsCappedAtTheSize() {
        val genres = GenreRepository().getGenres(true, 2)

        server.only("getGenres").reply { it.genres = Genres().apply { this.genres = mutableListOf(genre("Rock"), genre("Ambient"), genre("Jazz")) } }

        assertEquals(2, genres.value?.size)
    }

    @Test
    fun noGenresAnswerAnEmptyList() {
        val genres = GenreRepository().getGenres(false, -1)

        server.only("getGenres").reply { it.genres = Genres() }

        assertEquals(emptyList<Genre>(), genres.value)
    }

    @Test
    fun theGenreSampleThePageAndTheFilterShareOneAnswer() {
        val sample = GenreRepository().getGenres(true, 2)
        val page = GenreRepository().getGenres(false, -1)
        server.only("getGenres").reply { it.genres = Genres().apply { this.genres = listOf(genre("Rock"), genre("Ambient"), genre("Jazz")) } }

        // The filter, opened later
        val filter = GenreRepository().getGenres(false, -1)

        assertEquals(1, server.count("getGenres"))
        assertEquals(2, sample.value?.size)
        assertEquals(listOf("Ambient", "Jazz", "Rock"), page.value?.map { it.genre })
        assertEquals(listOf("Ambient", "Jazz", "Rock"), filter.value?.map { it.genre })
    }

    @Test
    fun aFailedGenreRequestIsAskedForAgain() {
        val failed = GenreRepository().getGenres(false, -1)
        server.only("getGenres").fail()

        val again = GenreRepository().getGenres(false, -1)
        server.last("getGenres").reply { it.genres = Genres().apply { this.genres = listOf(genre("Rock")) } }

        assertEquals(2, server.count("getGenres"))
        assertFalse(failed.isInitialized)
        assertEquals(listOf("Rock"), again.value?.map { it.genre })
    }

    // Scans

    @Test
    fun scanReportsItsStatusOrTheError() {
        val results = mutableListOf<String>()
        val callback = object : ScanCallback {
            override fun onError(exception: Exception) {
                results.add("error " + exception.message)
            }

            override fun onSuccess(isScanning: Boolean, count: Long) {
                results.add("scanning $isScanning $count")
            }
        }
        ScanRepository().startScan(callback)
        ScanRepository().getScanStatus(callback)
        ScanRepository().getScanStatus(callback)

        server.only("startScan").reply { it.scanStatus = ScanStatus().apply { isScanning = true; count = 3 } }
        server.calls("getScanStatus")[0].refuse(50, "admin only")
        server.calls("getScanStatus")[1].fail()

        assertEquals(listOf("scanning true 3", "error admin only", "error no network"), results)
    }

    @Test
    fun aScanStatusWithoutACountCountsZero() {
        val results = mutableListOf<String>()
        ScanRepository().getScanStatus(object : ScanCallback {
            override fun onSuccess(isScanning: Boolean, count: Long) {
                results.add("scanning $isScanning $count")
            }
        })

        server.only("getScanStatus").reply { it.scanStatus = ScanStatus().apply { isScanning = true } }

        assertEquals(listOf("scanning true 0"), results)
    }

    // Saved play queue

    @Test
    fun savedPlayQueueAnswersTheQueueOrNullOnFailure() {
        val queue = QueueRepository().getPlayQueue()
        val failed = QueueRepository().getPlayQueue()

        server.calls("getPlayQueue")[0].reply { it.playQueue = PlayQueue().apply { current = "a" } }
        server.calls("getPlayQueue")[1].fail()

        assertEquals("a", queue.value?.current)
        assertTrue(failed.isInitialized)
        assertNull(failed.value)
    }

    @Test
    fun theQueueIsSavedWithItsCurrentSong() {
        QueueRepository().savePlayQueue(listOf("a", "b"), "b", 1500)

        val save = server.only("savePlayQueue")
        assertEquals(listOf("a", "b"), save.arg<List<String>>(0))
        assertEquals("b", save.arg<String>(1))
        assertEquals(1500L, save.arg<Long>(2))
    }
}
