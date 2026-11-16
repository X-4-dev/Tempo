package com.cappielloantonio.tempo.library.read

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** The artist browser's reads (UI refresh §3): the A–Z list, its filter, letters and an artist's songs. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ArtistIndexTest {
    private lateinit var library: InMemoryLibrary

    @Before
    fun setUp() {
        library = InMemoryLibrary()
    }

    @After
    fun tearDown() = library.close()

    private fun artist(id: String, name: String, sortName: String? = name.lowercase(), albums: Int = 1) =
        library.seed { artist(ArtistRow(id = id, name = name, sortName = sortName, albumCount = albums)) }

    private fun album(id: String, name: String, artistId: String, year: Int = 0) =
        library.seed { album(AlbumRow(id = id, name = name, sortName = name.lowercase(), albumArtistId = artistId, maxYear = year)) }

    private fun jazz() {
        artist("kd", "Kenny Dorham", "kenny dorham", albums = 9)
        artist("kb", "Kenny Burrell", "kenny burrell", albums = 4)
        artist("kg", "Kenny G", "kenny g")
        artist("kga", "Kenny Garrett", "kenny garrett")
        artist("bj", "Björk", "bjork")
        artist("md", "Miles Davis", "miles davis")
        listOf("kd", "kb", "kg", "kga", "bj", "md").forEach { album("al-$it", "Album $it", it) }
    }

    private fun all() = ArtistIndex.load(library.db, null)

    private fun names(list: List<IndexArtist>) = list.map { it.name }

    @Test
    fun loadsAlbumArtistsInIndexOrder() {
        jazz()

        val all = all()

        assertEquals(listOf("Björk", "Kenny Burrell", "Kenny Dorham", "Kenny G", "Kenny Garrett", "Miles Davis"), names(all))
        assertEquals(9, all.single { it.id == "kd" }.albumCount)
        assertEquals(listOf("B", "K", "K", "K", "K", "M"), all.map { it.letter })
    }

    @Test
    fun oddNamesGoUnderHash() {
        artist("a", "!!!", "!!!")
        artist("b", "#####", "#####")
        artist("c", "Nameless", "")
        artist("d", "“Weird Al” Yankovic", "“weird al” yankovic")
        listOf("a", "b", "c", "d").forEach { album("al-$it", "Album $it", it) }

        val letters = all().associate { it.name to it.letter }

        assertEquals("#", letters["!!!"])
        assertEquals("#", letters["#####"])
        assertEquals("N", letters["Nameless"])
        assertEquals("#", letters["“Weird Al” Yankovic"])
    }

    // Navidrome's index groups (orderArtistName: lower case, article stripped, accents folded), as
    // the folder view had them; "[Unknown]" has no letter shortcut, so it joins "#"
    @Test
    fun lettersFollowNavidromesGroups() {
        listOf(
            Triple("beatles", "The Beatles", "beatles"), Triple("abba", "ABBA", "abba"), Triple("10cc", "10cc", "10cc"),
            Triple("zappa", "Frank Zappa", "zappa frank"), Triple("x", "X", "x"), Triple("edith", "Édith Piaf", "edith piaf"),
            Triple("disney", "[Disney]", "[disney]"), Triple("korean", "이문세", "이문세"),
        ).forEach { (id, name, sort) -> artist(id, name, sort); album("al-$id", "Album of $name", id) }

        val letters = all().associate { it.name to it.letter }

        assertEquals(
            mapOf("10cc" to "#", "[Disney]" to "#", "ABBA" to "A", "The Beatles" to "B", "Édith Piaf" to "E", "X" to "X-Z", "Frank Zappa" to "X-Z", "이문세" to "#"),
            letters,
        )
        assertTrue(letters.values.all { it in ArtistIndex.LETTERS })
    }

    // Byte order puts other scripts and “-quoted names after "z": they were a second "#" group at
    // the end, which the "#" shortcut never reached (final review I-1)
    @Test
    fun theHashGroupIsOneGroupAtTheTop() {
        listOf(
            Triple("korean", "이문세", "이문세"), Triple("al", "“Weird Al” Yankovic", "“weird al” yankovic"),
            Triple("10cc", "10cc", "10cc"), Triple("abba", "ABBA", "abba"), Triple("zappa", "Frank Zappa", "zappa frank"),
        ).forEach { (id, name, sort) -> artist(id, name, sort); album("al-$id", "Album of $name", id) }

        val all = all()

        assertEquals(listOf("#", "#", "#", "A", "X-Z"), all.map { it.letter })
        assertEquals(listOf("10cc", "“Weird Al” Yankovic", "이문세"), all.take(3).map { it.name })
        assertEquals(0, ArtistIndex.positionOf(all, "#"))
        assertEquals(4, ArtistIndex.positionOf(all, "X-Z"))
    }

    // The filter's words come from a fast path for plain names; they must be what folding every name
    // (accents off, lower case, split on anything but letters and digits) gave
    @Test
    fun aNamesWordsAreItsFoldedWords() {
        fun folded(name: String) = Regex("[\\p{L}\\p{N}]+").findAll(FtsQuery.fold(name)!!).map { it.value }.toList()

        for (name in listOf(
            "Kenny Dorham", "BJÖRK", "Björk", "“Weird Al” Yankovic", "AC/DC", "10cc", "!!!", "", "Sigur Rós",
            "이문세", "Mötley Crüe", "K’naan", "Florence + the Machine", "Ⅻ Twelve", "Straße", "SZA", "a-ha", "Beyoncé",
            "Café del Mar", "MØ", "İbrahim", "Ella\tFitzgerald", "123 456", "Ŝtrange_Name",
        )) {
            assertEquals(name, folded(name), ArtistIndex.words(name))
        }
        assertEquals(emptyList<String>(), ArtistIndex.words(null))
    }

    // The loaded list's filter and the word index's search answer alike: Greek's "ς" and "σ" are one letter
    @Test
    fun greekNamesAreFoundWhicheverSigmaWasTyped() {
        artist("km", "Κοσμάς Μάλαμας")
        album("km1", "Τραγούδια", "km")
        val all = ArtistIndex.load(library.db, null)
        for (typed in listOf("κος", "ΚΟΣ", "κοσ", "μαλαμασ", "Μάλαμας")) {
            assertEquals("filter $typed", listOf("Κοσμάς Μάλαμας"), ArtistIndex.filter(all, typed).map { it.name })
            assertEquals("search $typed", listOf("Κοσμάς Μάλαμας"), ArtistIndex.searchArtists(library.db, typed, null).map { it.name })
        }
    }

    @Test
    fun filterIsCaseAndAccentBlind() {
        jazz()

        assertEquals(listOf("Björk"), names(ArtistIndex.filter(all(), "bjork")))
        assertEquals(listOf("Björk"), names(ArtistIndex.filter(all(), "BJÖRK")))
    }

    @Test
    fun everyWordMustMatch() {
        jazz()

        assertEquals(listOf("Kenny Dorham"), names(ArtistIndex.filter(all(), "kenny dor")))
        assertEquals(listOf("Kenny G", "Kenny Garrett"), names(ArtistIndex.filter(all(), "kenny g")))
        assertEquals(listOf("Kenny Dorham"), names(ArtistIndex.filter(all(), "dorh")))
    }

    @Test
    fun filterMatchesWordStartsOnly() {
        jazz()

        assertEquals(emptyList<String>(), names(ArtistIndex.filter(all(), "orham")))
    }

    @Test
    fun blankFilterKeepsEveryone() {
        jazz()

        assertEquals(6, ArtistIndex.filter(all(), "  ").size)
    }

    @Test
    fun albumsJoinFromTheThirdLetter() {
        jazz()
        album("ws", "Whistle Stop", "kd", 1961)

        assertEquals(emptyList<String>(), ArtistIndex.albumMatches(library.db, "wh", null).map { it.name })
        assertEquals(listOf("Whistle Stop"), ArtistIndex.albumMatches(library.db, "whi", null).map { it.name })
    }

    @Test
    fun positionOfLetter() {
        jazz()
        val all = all()

        assertEquals(1, ArtistIndex.positionOf(all, "K"))
        // No artist under "C" or "L": the next group's first row
        assertEquals(1, ArtistIndex.positionOf(all, "C"))
        assertEquals(5, ArtistIndex.positionOf(all, "L"))
        // Nothing after "X-Z": the last row
        assertEquals(5, ArtistIndex.positionOf(all, "X-Z"))
        assertEquals(0, ArtistIndex.positionOf(all, "#"))
    }

    @Test
    fun theLettersAreNavidromesGroups() {
        assertEquals("#", ArtistIndex.LETTERS.first())
        assertEquals("X-Z", ArtistIndex.LETTERS.last())
        assertEquals(25, ArtistIndex.LETTERS.size)
        assertTrue("W" in ArtistIndex.LETTERS)
    }

    @Test
    fun artistSongsComeAlbumByAlbum() {
        artist("kd", "Kenny Dorham")
        album("a61", "Whistle Stop", "kd", 1961)
        album("a55", "Afro-Cuban", "kd", 1955)
        library.seed {
            song(SongRow(id = "w2", albumId = "a61", track = 2))
            song(SongRow(id = "w1", albumId = "a61", track = 1))
            song(SongRow(id = "c2", albumId = "a55", track = 2))
            song(SongRow(id = "c1", albumId = "a55", track = 1))
        }

        assertEquals(listOf("c1", "c2", "w1", "w2"), ArtistIndex.artistSongs(library.db, "kd", null).map { it.id })
    }
}
