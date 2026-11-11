package com.cappielloantonio.tempo.sonic

import androidx.lifecycle.Observer
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.testing.AppRule
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.util.AccountScope
import com.cappielloantonio.tempo.util.prefs.ServerPrefs
import com.cappielloantonio.tempo.util.prefs.UiPrefs
import com.google.gson.annotations.SerializedName
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowLooper
import org.robolectric.annotation.SQLiteMode
import java.lang.reflect.Modifier

/** The blend kept on the phone, per account (spec 2026-11-09 T5), and what's still in the library. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class BlendStoreTest {
    @get:Rule val app = AppRule()

    private var library: InMemoryLibrary? = null

    private val s1 = BlendItem(BlendItem.Kind.SONG, "s1", "Sliver Lane", "Ana", "c1")
    private val s2 = BlendItem(BlendItem.Kind.SONG, "s2", "Deep", "Sleepwave")
    private val a1 = BlendItem(BlendItem.Kind.ARTIST, "a1", "Ana")
    private val x9 = BlendItem(BlendItem.Kind.SONG, "x9", "Gone Tomorrow")
    private val zz = BlendItem(BlendItem.Kind.ARTIST, "zz", "Nobody")

    @Before
    fun setUp() {
        account("server-a", "anna")
    }

    @After
    fun tearDown() {
        library?.close()
    }

    private fun account(server: String, user: String) {
        ServerPrefs.serverId = server
        ServerPrefs.user = user
    }

    private fun seeded(): InMemoryLibrary = InMemoryLibrary().also { lib ->
        library = lib
        lib.seed {
            library(1); library(2)
            album(AlbumRow(id = "al1", name = "First", libraryId = 1))
            album(AlbumRow(id = "al2", name = "Second", libraryId = 2))
            song(SongRow(id = "s1", albumId = "al1", title = "Sliver Lane", libraryId = 1))
            song(SongRow(id = "s2", albumId = "al2", title = "Deep", libraryId = 2))
            artist(ArtistRow(id = "a1", name = "Ana"))
        }
    }

    private fun item(n: Int) = BlendItem(BlendItem.Kind.SONG, "n$n", "Song $n")

    @Test
    fun aPutBlendIsReadBackAfterARestart() {
        assertTrue(BlendStore.put(s1, BlendSide.ADD))
        // A restart: nothing but the stored text survives
        val stored = UiPrefs.sonicBlend
        app.prefs.edit().clear().apply()
        account("server-a", "anna")
        UiPrefs.sonicBlend = stored
        assertEquals(listOf(s1), BlendStore.current().add)
    }

    @Test
    fun eachAccountHasItsOwnBlend() {
        BlendStore.put(s1, BlendSide.ADD)
        account("server-b", "anna")
        AccountScope.switched()
        ShadowLooper.idleMainLooper()
        assertTrue(BlendStore.live().value!!.isEmpty())
        assertTrue(BlendStore.current().isEmpty())
        account("server-a", "anna")
        AccountScope.switched()
        ShadowLooper.idleMainLooper()
        assertEquals(listOf(s1), BlendStore.live().value!!.add)
    }

    @Test
    fun anAccountSwitchPublishesTheNewBlend() {
        BlendStore.put(s1, BlendSide.ADD)
        val seen = mutableListOf<SonicBlend>()
        val observer = Observer<SonicBlend> { seen.add(it) }
        BlendStore.live().observeForever(observer)
        try {
            account("server-a", "bob")
            AccountScope.switched()
            ShadowLooper.idleMainLooper()
            assertEquals(SonicBlend(), seen.last())
        } finally {
            BlendStore.live().removeObserver(observer)
        }
    }

    @Test
    fun aStoredBlendThatDoesntParseIsEmpty() {
        UiPrefs.sonicBlend = "{not json"
        assertEquals(SonicBlend(), BlendStore.current())
        UiPrefs.sonicBlend = """{"add":null}"""
        assertEquals(SonicBlend(), BlendStore.current())
        UiPrefs.sonicBlend = """{"add":[{"kind":"SONG","title":"No id"},{"kind":"SONG","id":"s1","title":"Sliver Lane"}],"subtract":[{"id":"a1","title":"No kind"}]}"""
        assertEquals(SonicBlend(add = listOf(BlendItem(BlendItem.Kind.SONG, "s1", "Sliver Lane"))), BlendStore.current())
        UiPrefs.sonicBlend = """{"add":[{"kind":"SONG","id":"s1","title":"x"}],"temperature":99}"""
        assertEquals(SonicBlend.MAX_TEMPERATURE, BlendStore.current().temperature, 0.0)
    }

    @Test
    fun aFullSideIsRefusedAndNothingChanges() {
        for (n in 1..SonicBlend.MAX_PER_SIDE) assertTrue(BlendStore.put(item(n), BlendSide.ADD))
        val before = UiPrefs.sonicBlend
        assertFalse(BlendStore.put(s1, BlendSide.ADD))
        assertEquals(before, UiPrefs.sonicBlend)
    }

    @Test
    fun removeSetTemperatureAndClearAreKept() {
        BlendStore.put(s1, BlendSide.ADD)
        BlendStore.put(a1, BlendSide.SUBTRACT)
        BlendStore.remove(s1)
        BlendStore.setTemperature(2.5)
        assertEquals(SonicBlend(subtract = listOf(a1), temperature = 2.5), BlendStore.current())
        BlendStore.clear()
        assertEquals(SonicBlend(), BlendStore.current())
    }

    @Test
    fun missingFindsWhatTheCopyLacks() {
        val lib = seeded()
        val blend = SonicBlend(add = listOf(s1, a1, x9), subtract = listOf(zz))
        assertEquals(setOf(x9, zz), BlendLibrary.missing(lib.db, blend, null))
    }

    @Test
    fun missingCountsTheMusicFolder() {
        val lib = seeded()
        assertEquals(setOf(s2), BlendLibrary.missing(lib.db, SonicBlend(add = listOf(s1, s2)), 1))
    }

    @Test
    fun aSongIdIsNotAnArtist() {
        val lib = seeded()
        // "a1" is an artist: a song with that id isn't in the library
        val song = BlendItem(BlendItem.Kind.SONG, "a1", "Not a song")
        assertEquals(setOf(song), BlendLibrary.missing(lib.db, SonicBlend(add = listOf(song)), null))
    }

    @Test
    fun noLocalCopyMissesNothing() {
        assertEquals(emptySet<BlendItem>(), BlendLibrary.missing(null, SonicBlend(add = listOf(x9)), null))
    }

    @Test
    fun sendableDropsTheMissing() {
        val blend = SonicBlend(add = listOf(s1, x9), subtract = listOf(zz), temperature = 3.0)
        assertEquals(SonicBlend(add = listOf(s1), temperature = 3.0), blend.sendable(setOf(x9, zz)))
    }

    // R8 renames fields and enum constants in release builds: a blend written by one build must read in the next
    @Test
    fun everyStoredNameIsFixedInTheSource() {
        for (type in listOf(SonicBlend::class.java, BlendItem::class.java)) {
            for (field in type.declaredFields.filter { !Modifier.isStatic(it.modifiers) }) {
                assertEquals("${type.simpleName}.${field.name}", field.name, field.getAnnotation(SerializedName::class.java)?.value)
            }
        }
        for (constant in BlendItem.Kind.values()) {
            assertEquals(constant.name, BlendItem.Kind::class.java.getField(constant.name).getAnnotation(SerializedName::class.java)?.value)
        }
    }
}
