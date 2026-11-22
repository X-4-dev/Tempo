package com.cappielloantonio.tempo.search

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.library.db.SongValueRow
import com.cappielloantonio.tempo.library.read.ArtistIndex
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.FreshProcess
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.util.Preferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** The unified search's queries on a real local copy: words, filters, scopes, order and counts. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LocalSearchTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var library: InMemoryLibrary

    @Before
    fun setUp() {
        FreshProcess.reset()
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
        Preferences.setServerId("srv-1")
        library = InMemoryLibrary()
        library.seed {
            genre("g-tango", "Tango")
            genre("g-pop", "Pop")
            artist(ArtistRow(id = "piazzolla", name = "Astor Piazzolla", sortName = "astor piazzolla", albumCount = 2))
            artist(ArtistRow(id = "ali", name = "Ali Love", sortName = "ali love", albumCount = 7))
            artist(ArtistRow(id = "age", name = "Age of Love", sortName = "age of love", albumCount = 3))
            album(AlbumRow(id = "concierto", name = "Concierto de tango", sortName = "concierto de tango", albumArtistId = "piazzolla", maxYear = 1987, minYear = 1987, releaseType = "album; live"), genres = listOf("g-tango"))
            album(AlbumRow(id = "tres", name = "Tres tangos", sortName = "tres tangos", albumArtistId = "piazzolla", maxYear = 1972, minYear = 1972, releaseType = "album", rating = 5), genres = listOf("g-tango"))
            album(AlbumRow(id = "love-al", name = "Love", sortName = "love", albumArtistId = "ali", maxYear = 2010, minYear = 2010, releaseType = "single"), genres = listOf("g-pop"))
            song(SongRow(id = "diablo", albumId = "concierto", title = "Tango diablo", sortTitle = "tango diablo", artistId = "piazzolla", year = 1987, createdAt = 3), genres = listOf("g-tango"))
            song(SongRow(id = "romance", albumId = "concierto", title = "Romance del diablo", sortTitle = "romance del diablo", artistId = "piazzolla", year = 1987, createdAt = 2), genres = listOf("g-tango"))
            song(SongRow(id = "angel", albumId = "tres", title = "Milonga del ángel", sortTitle = "milonga del angel", artistId = "piazzolla", year = 1972, createdAt = 1), genres = listOf("g-tango"))
            song(SongRow(id = "hash", albumId = "love-al", title = "#Loveme2", sortTitle = "#loveme2", artistId = "ali", year = 2010, createdAt = 4), genres = listOf("g-pop"))
            song(SongRow(id = "love", albumId = "love-al", title = "Love", sortTitle = "love", artistId = "ali", year = 2010, createdAt = 5), genres = listOf("g-pop"))
            song(SongRow(id = "lovers", albumId = "love-al", title = "Lovers' Lies", sortTitle = "lovers' lies", artistId = "ali", year = 2010, createdAt = 6), genres = listOf("g-pop"))
            facts("romance") { playCount = 9; rating = 4; starred = true }
            facts("diablo") { playCount = 2 }
            facts("lovers") { playCount = 30 }
            value("diablo", SongValueRow.KIND_ALBUM_TYPE, "live")
            lovedAlbum("tres")
            lovedArtist("piazzolla")
        }
    }

    @After
    fun tearDown() {
        library.close()
        server.close()
        FreshProcess.reset()
    }

    private fun songIds(spec: SearchSpec, downloaded: Collection<String>? = null) =
        LocalSearch.songs(library.db, spec, null, downloaded, 50, 0).map { it.id }

    private fun albumIds(spec: SearchSpec, downloaded: Collection<String>? = null) =
        LocalSearch.albums(library.db, spec, null, downloaded, 50, 0).map { it.id }

    private fun artistIds(spec: SearchSpec, downloaded: Collection<String>? = null) =
        LocalSearch.artists(library.db, spec, null, downloaded, 50, 0).map { it.id }

    @Test
    fun theBestMatchComesFirstNotTheFirstInTheAlphabet() {
        // Today's search sorts A–Z, so "#Loveme2" came before "Love". The exact title leads, then
        // titles that start with the words (most played first), then the rest
        assertEquals(listOf("love", "lovers", "hash"), songIds(SearchSpec("love")))
    }

    // A list played from Search goes through the minimum rating, which reads the songs' own ratings
    @Test
    fun songsCarryTheUsersRatings() {
        val songs = LocalSearch.songs(library.db, SearchSpec("diablo"), null, null, 10, 0).associate { it.id to it.userRating }
        assertEquals(mapOf("romance" to 4, "diablo" to null), songs)
    }

    @Test
    fun withoutWordsTheBestMatchIsTheNameOrder() {
        assertEquals(listOf("hash", "love", "lovers"), songIds(SearchSpec(filters = SearchFilters(genres = setOf("Pop")))))
    }

    @Test
    fun wordsMatchTheStartOfAnyWordWhateverTheAccents() {
        assertEquals(listOf("angel"), songIds(SearchSpec("ANGEL")))
        assertEquals(listOf("diablo", "romance"), songIds(SearchSpec("diab", sort = SearchSort.NAME)).sorted())
    }

    @Test
    fun greekTypedWithoutAccentsFindsAndOrdersAccentedNames() {
        // LIB-1: the word index kept Greek accents, so "αγαπη" found none of these; the best-match
        // order compared with NOCASE, which folds ASCII only. No order names: the lead run, read from
        // them, would place these songs itself
        library.seed {
            artist(ArtistRow(id = "gr-ar", name = "Μάλαμας", albumCount = 1))
            album(AlbumRow(id = "gr", name = "Τραγούδια", albumArtistId = "gr-ar", maxYear = 2000, minYear = 2000))
            song(SongRow(id = "mia", albumId = "gr", title = "Μια Αγάπη", artistId = "gr-ar", year = 2000))
            song(SongRow(id = "mou", albumId = "gr", title = "ΑΓΑΠΗ ΜΟΥ", artistId = "gr-ar", year = 2000))
            song(SongRow(id = "agapi", albumId = "gr", title = "Αγάπη", artistId = "gr-ar", year = 2000))
        }

        assertEquals(listOf("agapi", "mou", "mia"), songIds(SearchSpec("αγαπη")))
        assertEquals(listOf("agapi", "mou", "mia"), songIds(SearchSpec("ΑΓΆΠΗ")))
        assertEquals(3, LocalSearch.songCount(library.db, SearchSpec("αγαπη"), null, null))
        assertEquals(listOf("gr"), albumIds(SearchSpec("τραγουδια")))
        assertEquals(listOf("gr-ar"), artistIds(SearchSpec("μαλαμας")))
    }

    // Greek writes s as "ς" at a word's end and "σ" elsewhere: a word typed part way ends in the
    // other one than the name has there, and capitals have only "Σ"
    @Test
    fun greekWordsMatchWhicheverSigmaTheyEndIn() {
        library.seed {
            artist(ArtistRow(id = "gr-ar", name = "Μάλαμας", albumCount = 1))
            album(AlbumRow(id = "gr", name = "Τραγούδια", albumArtistId = "gr-ar", maxYear = 2000, minYear = 2000))
            song(SongRow(id = "kosmos", albumId = "gr", title = "Κόσμος", artistId = "gr-ar", year = 2000))
        }

        // "κος" on the way to "κόσμος", as a keyboard that ends words in ς types it, and in capitals
        assertEquals(listOf("kosmos"), songIds(SearchSpec("κος")))
        assertEquals(listOf("kosmos"), songIds(SearchSpec("ΚΟΣ")))
        // The whole word with the sigma not made final
        assertEquals(listOf("kosmos"), songIds(SearchSpec("κοσμοσ")))
        assertEquals(listOf("gr-ar"), artistIds(SearchSpec("μαλαμασ")))
    }

    @Test
    fun textWithoutWordsFindsNothing() {
        assertEquals(emptyList<String>(), songIds(SearchSpec("?!")))
    }

    private fun seedHalsey() = library.seed {
        album(AlbumRow(id = "badlands", name = "Badlands", sortName = "badlands", albumArtist = "Halsey", maxYear = 2015, minYear = 2015))
        song(SongRow(id = "nightmare", albumId = "badlands", title = "Nightmare", sortTitle = "nightmare", artist = "Halsey", album = "Badlands"))
        song(SongRow(id = "other-nightmare", albumId = "tres", title = "Nightmare", sortTitle = "nightmare", artist = "Someone Else", album = "Tres tangos"))
    }

    @Test
    fun wordsCanMixATitleWithItsArtistOrAlbum() {
        // "Nightmare Halsey" found nothing: only the title was indexed, as the server's search does not (owner, 2026-10-29)
        seedHalsey()
        assertEquals(listOf("nightmare"), songIds(SearchSpec("Nightmare Halsey")))
        assertEquals(listOf("nightmare"), songIds(SearchSpec("halsey nightm")))
        assertEquals(listOf("nightmare"), songIds(SearchSpec("nightmare badlands")))
        assertEquals(listOf("badlands"), albumIds(SearchSpec("badlands halsey")))
        assertEquals(1, LocalSearch.songCount(library.db, SearchSpec("Nightmare Halsey"), null, null))
    }

    @Test
    fun wordsTypedWithoutTheirApostropheStillMatch() {
        // The server's search drops apostrophes, so "dont" found "Don't"; the index splits them off
        library.seed {
            song(SongRow(id = "dont", albumId = "tres", title = "Don't Stop Me Now", sortTitle = "don't stop me now", artist = "Queen"))
            song(SongRow(id = "youre", albumId = "tres", title = "You’re So Vain", sortTitle = "you're so vain", artist = "Carly Simon"))
            song(SongRow(id = "its", albumId = "tres", title = "It's My Life", sortTitle = "it's my life", artist = "Bon Jovi"))
            song(SongRow(id = "donna", albumId = "tres", title = "Donna", sortTitle = "donna", artist = "Ritchie Valens"))
        }
        assertEquals(listOf("dont"), songIds(SearchSpec("dont stop queen")))
        assertEquals(listOf("youre"), songIds(SearchSpec("youre so vain")))
        assertEquals(listOf("its"), songIds(SearchSpec("its my life")))
        // Typed with it, as before; and a word that only looks split stays a prefix
        assertEquals(listOf("dont"), songIds(SearchSpec("don't stop")))
        assertEquals(listOf("dont", "donna"), songIds(SearchSpec("don", sort = SearchSort.NAME)))
        // "Don't Stop Me Now" starts with what was typed: before a title that only holds it
        library.seed { song(SongRow(id = "baby", albumId = "tres", title = "Baby Don't Stop Me", sortTitle = "baby don't stop me", artist = "Someone")) }
        assertEquals(listOf("dont", "baby"), songIds(SearchSpec("dont stop me")))
        val overview = LocalSearch.overview(library.db, SearchSpec("dont stop me"), null, null, emptyList())
        assertEquals("dont", (overview.top as Child).id)
        val playlists = listOf(Playlist("p").apply { name = "Don't Panic" })
        assertEquals(listOf("p"), LocalSearch.playlists(playlists, SearchSpec("dont panic")).map { it.id })
    }

    @Test
    fun titlesHoldingTheWordsComeBeforeSongsFoundByArtistOrAlbum() {
        library.seed { song(SongRow(id = "by-love", albumId = "tres", title = "Aaa", sortTitle = "aaa", artist = "Age of Love")) }
        assertEquals(listOf("love", "lovers", "hash", "by-love"), songIds(SearchSpec("love")))
    }

    @Test
    fun pagesRunOnFromTheTitleMatchesIntoTheArtistMatches() {
        // Read as two runs (titles first, then the rest): a page that straddles them, or starts
        // past the first, must be the same rows as one long read
        library.seed {
            song(SongRow(id = "t1", albumId = "tres", title = "Halsey Street", sortTitle = "halsey street", artist = "Someone"))
            song(SongRow(id = "t2", albumId = "tres", title = "To Halsey", sortTitle = "to halsey", artist = "Someone"))
            song(SongRow(id = "a1", albumId = "tres", title = "Alpha", sortTitle = "alpha", artist = "Halsey"))
            song(SongRow(id = "a2", albumId = "tres", title = "Beta", sortTitle = "beta", artist = "Halsey"))
            song(SongRow(id = "a3", albumId = "tres", title = "Gamma", sortTitle = "gamma", artist = "Halsey"))
        }
        val spec = SearchSpec("halsey", type = SearchType.SONGS)
        val all = LocalSearch.songs(library.db, spec, null, null, 50, 0).map { it.id }
        assertEquals(listOf("t1", "t2", "a1", "a2", "a3"), all)
        for (limit in 1..3) {
            for (offset in 0..5) {
                assertEquals("limit $limit offset $offset", all.drop(offset).take(limit), LocalSearch.songs(library.db, spec, null, null, limit, offset).map { it.id })
            }
        }
        assertEquals(5, LocalSearch.songCount(library.db, spec, null, null))
    }

    @Test
    fun aSongOrAlbumWithoutAnOrderNameIsStillFound() {
        // Outside the first run's range, and a bare NOT over its NULL dropped it from the others
        library.seed {
            album(AlbumRow(id = "nameless", name = "Loveless", sortName = null))
            song(SongRow(id = "unsorted", albumId = "nameless", title = "Lovesick", sortTitle = null))
        }
        assertTrue(songIds(SearchSpec("love")).contains("unsorted"))
        assertTrue(albumIds(SearchSpec("love")).contains("nameless"))
        assertEquals(songIds(SearchSpec("love")).size, LocalSearch.songCount(library.db, SearchSpec("love"), null, null))
    }

    @Test
    fun albumNameLookupsStillMatchTheNameOnly() {
        // The artist browser's albums and the smart playlist album suggestions are about names
        seedHalsey()
        assertEquals(emptyList<String>(), ArtistIndex.albumMatches(library.db, "halsey", null).map { it.id })
        assertEquals(listOf("badlands"), ArtistIndex.albumMatches(library.db, "badl", null).map { it.id })
    }

    @Test
    fun aSongIsTheTopResultForItsTitleAndArtist() {
        seedHalsey()
        val overview = LocalSearch.overview(library.db, SearchSpec("nightmare halsey"), null, null, emptyList())
        assertEquals("nightmare", (overview.top as Child).id)
        val song = Child("n").apply { title = "Nightmare"; artist = "Halsey" }
        assertSame(song, LocalSearch.top("halsey nightmare", null, null, null, song))
        assertSame(song, LocalSearch.top("nightmare hal", null, null, null, song))
        // The artist's name alone is not the song
        assertNull(LocalSearch.top("halsey", null, null, null, song))
    }

    @Test
    fun genreAndYearFiltersKeepOnlyTheirSongs() {
        assertEquals(listOf("angel", "romance", "diablo"), songIds(SearchSpec(filters = SearchFilters(genres = setOf("Tango")))))
        assertEquals(listOf("angel"), songIds(SearchSpec(filters = SearchFilters(genres = setOf("Tango"), yearFrom = 1970, yearTo = 1979))))
        assertEquals(listOf("diablo", "romance"), songIds(SearchSpec(filters = SearchFilters(yearFrom = 1980, yearTo = 1989))).sorted())
        assertEquals(listOf("angel", "diablo", "romance"), songIds(SearchSpec(filters = SearchFilters(yearFrom = 1970, yearTo = 1989))).sorted())
    }

    @Test
    fun aYearRangeHoldsBothEndsAndEitherCanBeOpen() {
        library.seed {
            song(SongRow(id = "y1970", albumId = "tres", title = "Seventy", sortTitle = "seventy", year = 1970))
            song(SongRow(id = "y1979", albumId = "tres", title = "Seventy-nine", sortTitle = "seventy-nine", year = 1979))
            song(SongRow(id = "y1980", albumId = "tres", title = "Eighty", sortTitle = "eighty", year = 1980))
            song(SongRow(id = "unknown", albumId = "tres", title = "Undated", sortTitle = "undated", year = 0))
        }
        assertEquals(listOf("angel", "y1970", "y1979"), songIds(SearchSpec(filters = SearchFilters(yearFrom = 1970, yearTo = 1979))).sorted())
        assertEquals(listOf("diablo", "hash", "love", "lovers", "romance", "y1980"), songIds(SearchSpec(filters = SearchFilters(yearFrom = 1980))).sorted())
        // A song without a year is before no year
        assertEquals(listOf("angel", "y1970", "y1979"), songIds(SearchSpec(filters = SearchFilters(yearTo = 1979))).sorted())
    }

    @Test
    fun theStartPagesGenresAreThoseOfTheChosenLibrary() {
        library.seed {
            album(AlbumRow(id = "other", name = "Other", sortName = "other", libraryId = 2), genres = listOf("g-pop"))
            song(SongRow(id = "p2", albumId = "other", title = "Elsewhere", sortTitle = "elsewhere", libraryId = 2), genres = listOf("g-pop"))
            facts("p2") { playCount = 1 }
        }
        val dao = library.db.browseDao()
        // Everywhere: Pop's 31 plays before Tango's 11
        assertEquals(listOf("Pop", "Tango"), dao.topGenreNames(4, null))
        // Library 2 has Pop only: Tango's plays are in songs of no library 2 album
        assertEquals(listOf("Pop"), dao.topGenreNames(4, 2))
    }

    @Test
    fun insideAnAlbumTheSongsComeInTrackOrder() {
        library.seed {
            song(SongRow(id = "t2", albumId = "solo", title = "Aaa", sortTitle = "aaa", disc = 1, track = 2))
            song(SongRow(id = "t1", albumId = "solo", title = "Zzz", sortTitle = "zzz", disc = 1, track = 1))
            song(SongRow(id = "d2", albumId = "solo", title = "Bbb", sortTitle = "bbb", disc = 2, track = 1))
        }
        val album = SearchScope.album("Solo", "solo")
        assertEquals(listOf("t1", "t2", "d2"), songIds(SearchSpec(type = SearchType.SONGS, scope = album)))
        assertEquals(SearchSort.ALBUM_ORDER, SearchSpec(type = SearchType.SONGS, scope = album).effectiveSort())
        // Chosen by name, they are by name
        assertEquals(listOf("t2", "d2", "t1"), songIds(SearchSpec(type = SearchType.SONGS, sort = SearchSort.NAME, scope = album)))
    }

    @Test
    fun untaggedSongsInsideAnAlbumComeInTheAlbumPagesOrder() {
        // LIB-6 (code review): disc and track ties went by order title here, by title on the album page
        library.seed {
            song(SongRow(id = "u1", albumId = "bare", title = "Zebra", sortTitle = "a zebra"))
            song(SongRow(id = "u2", albumId = "bare", title = "apple", sortTitle = "z apple"))
        }
        val album = SearchScope.album("Bare", "bare")

        assertEquals(listOf("u2", "u1"), songIds(SearchSpec(type = SearchType.SONGS, scope = album)))
        assertEquals(listOf("u2", "u1"), library.db.browseDao().songsOfAlbum("bare").map { it.id })
    }

    @Test
    fun starredRatedAndNeverPlayedReadTheSongsFacts() {
        assertEquals(listOf("romance"), songIds(SearchSpec(filters = SearchFilters(starred = true))))
        assertEquals(listOf("romance"), songIds(SearchSpec(filters = SearchFilters(ratedFourPlus = true))))
        // A song without a facts row has never been played
        assertEquals(listOf("angel", "hash", "love"), songIds(SearchSpec(filters = SearchFilters(neverPlayed = true))).sorted())
    }

    @Test
    fun releaseTypeUsesTheSongsAlbumTypes() {
        assertEquals(listOf("diablo"), songIds(SearchSpec(filters = SearchFilters(releaseTypes = setOf("live")))))
    }

    @Test
    fun downloadedKeepsTheDownloadedSongsEvenWithAQuoteInAnId() {
        library.seed { song(SongRow(id = "it's", albumId = "tres", title = "Oblivion", sortTitle = "oblivion", artistId = "piazzolla")) }
        val downloaded = listOf("diablo", "it's")
        assertEquals(listOf("diablo", "it's"), songIds(SearchSpec(filters = SearchFilters(downloaded = true)), downloaded).sorted())
        assertEquals(listOf("diablo"), songIds(SearchSpec("diablo", filters = SearchFilters(downloaded = true)), downloaded))
        // Nothing downloaded: nothing, not everything
        assertEquals(emptyList<String>(), songIds(SearchSpec(filters = SearchFilters(downloaded = true)), emptyList()))
    }

    @Test
    fun aScopeKeepsTheSearchInsideItsPage() {
        assertEquals(listOf("diablo", "romance"), songIds(SearchSpec(scope = SearchScope.album("Concierto", "concierto"))).sorted())
        assertEquals(listOf("romance"), songIds(SearchSpec("romance", scope = SearchScope.songs("Playlist", listOf("romance", "love")))))
        assertEquals(listOf("romance"), songIds(SearchSpec("diablo", scope = SearchScope.songs("Playlist", listOf("romance", "love")))))
        assertEquals(listOf("hash", "love", "lovers"), songIds(SearchSpec(scope = SearchScope.artist("Ali Love", "ali"))))
        assertEquals(listOf("angel"), songIds(SearchSpec(scope = SearchScope.downloads("Downloads")), listOf("angel")))
        assertEquals(listOf("concierto"), albumIds(SearchSpec(scope = SearchScope.songs("Playlist", listOf("romance")))))
        assertEquals(listOf("piazzolla"), artistIds(SearchSpec(scope = SearchScope.downloads("Downloads")), listOf("angel")))
    }

    @Test
    fun albumFiltersUseTheAlbumsOwnFields() {
        assertEquals(listOf("tres"), albumIds(SearchSpec(filters = SearchFilters(starred = true))))
        assertEquals(listOf("tres"), albumIds(SearchSpec(filters = SearchFilters(ratedFourPlus = true))))
        assertEquals(listOf("concierto", "tres"), albumIds(SearchSpec(filters = SearchFilters(genres = setOf("Tango")))))
        assertEquals(listOf("concierto"), albumIds(SearchSpec(filters = SearchFilters(releaseTypes = setOf("live")))))
        assertEquals(listOf("tres"), albumIds(SearchSpec(filters = SearchFilters(yearFrom = 1970, yearTo = 1979))))
        // Concierto and Love have played songs; Tres tangos has none
        assertEquals(listOf("tres"), albumIds(SearchSpec(filters = SearchFilters(neverPlayed = true))))
        assertEquals(listOf("concierto"), albumIds(SearchSpec(filters = SearchFilters(downloaded = true)), listOf("romance")))
    }

    @Test
    fun mostPlayedListsThePlayedSongsByPlaysThenTheRestByName() {
        // Read as two runs (played, then the rest): one long read and every page must agree
        val spec = SearchSpec(type = SearchType.SONGS, sort = SearchSort.MOST_PLAYED, filters = SearchFilters(genres = setOf("Tango", "Pop")))
        val all = songIds(spec)
        assertEquals(listOf("lovers", "romance", "diablo", "hash", "love", "angel").sorted(), all.sorted())
        assertEquals(listOf("lovers", "romance", "diablo"), all.take(3))
        // The unplayed by name: "#loveme2", "love", "milonga del angel"
        assertEquals(listOf("hash", "love", "angel"), all.drop(3))
        for (offset in 0..6) {
            assertEquals("offset $offset", all.drop(offset).take(2), LocalSearch.songs(library.db, spec, null, null, 2, offset).map { it.id })
        }
        // Never played: nothing played to put first, the rest by name
        assertEquals(listOf("hash", "love", "angel"), songIds(spec.copy(filters = spec.filters.copy(neverPlayed = true))))
    }

    @Test
    fun aPlayedSongWithoutAnAlbumLeavesNeverPlayedAlbumsAlone() {
        // NOT IN over a list holding NULL matches nothing: the played albums leave such songs out
        library.seed {
            song(SongRow(id = "loose", albumId = null, title = "Loose", sortTitle = "loose"))
            facts("loose") { playCount = 4 }
        }
        assertEquals(listOf("tres"), albumIds(SearchSpec(filters = SearchFilters(neverPlayed = true))))
        assertEquals(1, LocalSearch.albumCount(library.db, SearchSpec(filters = SearchFilters(neverPlayed = true)), null, null))
    }

    @Test
    fun aBigGenreWalkedByNameListsWhatTheSortDoes() {
        val dao = library.db.browseDao()
        for (sort in listOf(SearchSort.NAME, SearchSort.MOST_PLAYED, SearchSort.YEAR, SearchSort.RECENTLY_ADDED)) {
            for (never in listOf(false, true)) {
                val spec = SearchSpec(type = SearchType.SONGS, sort = sort, filters = SearchFilters(genres = setOf("Tango", "Pop"), neverPlayed = never))
                fun read(big: Boolean) = SearchSql.songParts(spec, null, null, big).flatMap { dao.searchSongsRaw(it.select(50, 0)) }.map { it.id }
                assertEquals("$sort never=$never", read(false), read(true))
            }
        }
    }

    @Test
    fun aGenreAloneIsCountedFromItsRowsEachSongOnce() {
        library.seed { song(SongRow(id = "both", albumId = "tres", title = "Both", sortTitle = "both"), genres = listOf("g-tango", "g-pop")) }
        val spec = SearchSpec(type = SearchType.SONGS, filters = SearchFilters(genres = setOf("Tango", "Pop")))
        assertEquals(7, LocalSearch.songCount(library.db, spec, null, null))
        assertEquals(songIds(spec).size, LocalSearch.songCount(library.db, spec, null, null))
    }

    @Test
    fun anAlbumsReleaseTypesAreItsSongsAlbumTypes() {
        // The album row keeps MusicBrainz's primary type only ("album"); live, compilation and the
        // other secondary types are on its songs: the filter found 23 of 2,429 live albums
        library.seed {
            album(AlbumRow(id = "unplugged", name = "Unplugged", sortName = "unplugged", releaseType = "album"))
            song(SongRow(id = "u1", albumId = "unplugged", title = "Unplugged one", sortTitle = "unplugged one"))
            value("u1", SongValueRow.KIND_ALBUM_TYPE, "album")
            value("u1", SongValueRow.KIND_ALBUM_TYPE, "live")
        }
        assertEquals(listOf("concierto", "unplugged"), albumIds(SearchSpec(filters = SearchFilters(releaseTypes = setOf("live")))))
        assertEquals(2, LocalSearch.albumCount(library.db, SearchSpec(filters = SearchFilters(releaseTypes = setOf("live"))), null, null))
    }

    @Test
    fun albumsByMostPlayedAddTheirSongsPlays() {
        assertEquals(listOf("love-al", "concierto", "tres"), albumIds(SearchSpec(type = SearchType.ALBUMS, sort = SearchSort.MOST_PLAYED)))
    }

    @Test
    fun artistsTakeTheFiltersTheyCanAnswer() {
        assertEquals(listOf("piazzolla"), artistIds(SearchSpec(filters = SearchFilters(starred = true))))
        assertEquals(listOf("piazzolla"), artistIds(SearchSpec(filters = SearchFilters(genres = setOf("Tango")))))
        // An artist has no rating: rather than every artist, none
        assertEquals(emptyList<String>(), artistIds(SearchSpec(filters = SearchFilters(ratedFourPlus = true))))
    }

    @Test
    fun countsAgreeWithTheLists() {
        val spec = SearchSpec("love")
        assertEquals(3, LocalSearch.songCount(library.db, spec, null, null))
        assertEquals(1, LocalSearch.albumCount(library.db, spec, null, null))
        assertEquals(2, LocalSearch.artistCount(library.db, spec, null, null))
    }

    @Test
    fun theOverviewPutsTheClosestMatchOnTop() {
        val overview = LocalSearch.overview(library.db, SearchSpec("ali love"), null, null, emptyList())
        assertEquals("ali", (overview.top as ArtistID3).id)

        // "love": no artist is called Love, the album is: it leads over the song of the same name
        val love = LocalSearch.overview(library.db, SearchSpec("love"), null, null, emptyList())
        assertEquals("love-al", (love.top as AlbumID3).id)
    }

    @Test
    fun theOverviewHasNoTopResultWhenNothingStandsOut() {
        val overview = LocalSearch.overview(library.db, SearchSpec("diablo"), null, null, emptyList())
        assertNull(overview.top)
        assertEquals(2, overview.songs.total)
    }

    @Test
    fun theOverviewLeavesOutKindsTheFiltersCantJudge() {
        val playlists = listOf(Playlist("p1").apply { name = "Tango nights" })
        val overview = LocalSearch.overview(library.db, SearchSpec("tango", filters = SearchFilters(ratedFourPlus = true)), null, null, playlists)
        assertEquals(0, overview.artists.total)
        assertEquals(0, overview.playlists.total)
        assertEquals(listOf("tres"), overview.albums.items.map { it.id })

        val unfiltered = LocalSearch.overview(library.db, SearchSpec("tango"), null, null, playlists)
        assertEquals(listOf("p1"), unfiltered.playlists.items.map { it.id })
        assertEquals(listOf("Tango"), unfiltered.genres.items.map { it.genre })
    }

    @Test
    fun theTopResultCanBeASongOrAPlaylist() {
        val song = Child("s").apply { title = "Libertango" }
        assertSame(song, LocalSearch.top("libertango", null, null, null, song))
        // The closer match wins whatever its kind; between equals a playlist comes before a song
        val playlist = Playlist("p").apply { name = "Libertango mix" }
        assertSame(song, LocalSearch.top("libertango", null, null, playlist, song))
        val live = Child("l").apply { title = "Libertango (live)" }
        assertSame(playlist, LocalSearch.top("libertango", null, null, playlist, live))
        assertNull(LocalSearch.top("", null, null, playlist, song))
    }

    @Test
    fun aLibraryChoiceKeepsItsOwnSongs() {
        library.seed { song(SongRow(id = "other", albumId = "tres", title = "Tango apasionado", sortTitle = "tango apasionado", libraryId = 2)) }
        assertEquals(listOf("other"), LocalSearch.songs(library.db, SearchSpec("tango"), 2, null, 50, 0).map { it.id })
        assertTrue(songIds(SearchSpec("tango")).containsAll(listOf("diablo", "other")))
    }

    // ---- AudioMuse's moods, vocals and BPM (spec 2026-11-09 T2) ----------------------------------

    @Test
    fun moodFilterFindsSongsAndTheirAlbums() {
        library.seed {
            value("diablo", SongValueRow.KIND_MOOD, "happy")
            value("love", SongValueRow.KIND_MOOD, "calm")
            value("angel", SongValueRow.KIND_VOCALS, "happy") // a vocals row with the same text: not a mood
        }
        val happy = SearchSpec(filters = SearchFilters(moods = setOf("happy")))

        assertEquals(listOf("diablo"), songIds(happy))
        assertEquals(listOf("concierto"), albumIds(happy))
        assertEquals(listOf("diablo", "love"), songIds(SearchSpec(filters = SearchFilters(moods = setOf("happy", "calm")))).sorted())
    }

    @Test
    fun vocalsFilterIsAnyOf() {
        library.seed {
            value("diablo", SongValueRow.KIND_VOCALS, "female")
            value("angel", SongValueRow.KIND_VOCALS, "instrumental")
            value("love", SongValueRow.KIND_VOCALS, "male")
        }
        val spec = SearchSpec(filters = SearchFilters(vocals = setOf("female", "instrumental")))

        assertEquals(listOf("angel", "diablo"), songIds(spec).sorted())
        assertEquals(listOf("concierto", "tres"), albumIds(spec).filterNotNull().sorted())
        assertEquals(2, LocalSearch.songCount(library.db, spec, null, null))
    }

    @Test
    fun bpmRangeIncludesBothEnds() {
        library.seed {
            facts("angel") { bpm = 120 }
            facts("hash") { bpm = 121 }
            facts("love") { bpm = null }
        }
        val sql = library.db.openHelper.writableDatabase
        sql.execSQL("UPDATE song_facts SET bpm = 89 WHERE song_rowid = (SELECT rowid FROM song WHERE id = 'diablo')")
        sql.execSQL("UPDATE song_facts SET bpm = 90 WHERE song_rowid = (SELECT rowid FROM song WHERE id = 'romance')")
        fun bpm(from: Int?, to: Int?) = SearchSpec(filters = SearchFilters().withBpm(from, to))

        assertEquals(listOf("angel", "romance"), songIds(bpm(90, 120)).sorted())
        assertEquals(listOf("hash"), songIds(bpm(121, null)))
        assertEquals(listOf("diablo"), songIds(bpm(null, 89)))
        // No BPM (null, or no facts row at all) never matches, however wide the range
        assertEquals(listOf("angel", "diablo", "hash", "romance"), songIds(bpm(null, 500)).sorted())
        assertEquals(listOf("love-al"), albumIds(bpm(121, null)))
        assertEquals(listOf("concierto", "tres"), albumIds(bpm(89, 120)).filterNotNull().sorted())
    }

    @Test
    fun noWalkWithSoundFilters() {
        val genre = SearchFilters(genres = setOf("Tango"))
        assertTrue(SearchSql.mayWalkGenre(SearchSpec(filters = genre)))

        for (f in listOf(genre.withMoods(setOf("happy")), genre.withVocals(setOf("male")), genre.withBpm(90, 120), genre.withBpm(null, 89))) {
            assertEquals(f.toString(), false, SearchSql.mayWalkGenre(SearchSpec(filters = f)))
        }
    }
    // ---- Sound genres and instruments (spec 2026-11-22 §5.6) --------------------------------------

    @Test
    fun instrumentFilterMatches() {
        library.seed {
            value("diablo", SongValueRow.KIND_INSTRUMENT, "piano")
            value("love", SongValueRow.KIND_INSTRUMENT, "electric guitar")
            value("angel", SongValueRow.KIND_MOOD, "piano") // a mood row with the same text: not an instrument
        }

        assertEquals(listOf("diablo"), songIds(SearchSpec(filters = SearchFilters(instruments = setOf("piano")))))
        assertEquals(listOf("concierto"), albumIds(SearchSpec(filters = SearchFilters(instruments = setOf("piano")))))
        assertEquals(listOf("diablo", "love"), songIds(SearchSpec(filters = SearchFilters(instruments = setOf("piano", "electric guitar")))).sorted())
        assertFalse(SearchSql.mayWalkGenre(SearchSpec(filters = SearchFilters(genres = setOf("Tango"), instruments = setOf("piano")))))
    }

    @Test
    fun genreFilterOnAParentFindsSubgenreSongs() {
        library.seed {
            genreTree(Triple("Electronic", null, false), Triple("Techno", "Electronic", true), Triple("Minimal Techno", "Techno", false))
            soundGenres("lovers", "Minimal Techno", "Electronic", "Techno")
            soundGenres("love", "Techno", "Electronic")
            soundSource()
        }

        assertEquals(listOf("love", "lovers"), songIds(SearchSpec(filters = SearchFilters(genres = setOf("Electronic")))).sorted())
        assertEquals(listOf("love", "lovers"), songIds(SearchSpec(filters = SearchFilters(genres = setOf("Techno")))).sorted())
        assertEquals(listOf("lovers"), songIds(SearchSpec(filters = SearchFilters(genres = setOf("Minimal Techno")))))
    }
}
