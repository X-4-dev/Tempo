package com.cappielloantonio.tempo.library

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.database.DatabaseWorker
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.LibraryRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.library.db.SyncStateRow
import com.cappielloantonio.tempo.model.Server
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.InMemoryDatabase
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.RecordingWorkOps
import com.cappielloantonio.tempo.util.Preferences
import com.cappielloantonio.tempo.viewmodel.LoginViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.robolectric.annotation.SQLiteMode
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** One local library per server and user: its file, opening and closing, ready flags, the library filter, deletion. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LocalLibraryTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var app: MockedStatic<App>
    private lateinit var store: FakePreferences
    private lateinit var work: RecordingWorkOps
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val library = LocalLibrary.get()
    private val direct = Executor { it.run() }

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
        app.`when`<Context> { App.getContext() }.thenReturn(context)
        library.resetForTesting()
        library.executorsForTesting(direct, direct)
        library.openerForTesting(InMemoryLibrary.fileOpener)
        work = RecordingWorkOps().install()
    }

    @After
    fun tearDown() {
        library.resetForTesting()
        work.close()
        databaseDir().listFiles()?.filter { it.name.startsWith("library_") }?.forEach { it.delete() }
        app.close()
    }

    private fun databaseDir(): File = context.getDatabasePath("x").parentFile!!

    private fun libraryFiles(): List<String> = databaseDir().listFiles()?.map { it.name }?.filter { it.startsWith("library_") }?.sorted() ?: emptyList()

    private fun count(sql: String): Int = library.database()!!.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getInt(0) }

    // ---- Files ---------------------------------------------------------------------------------

    @Test
    fun eachServerAndUserHasItsOwnFile() {
        assertEquals("library_s1_bob.db", LocalLibrary.fileName("s1", "bob"))
        assertEquals("library_3f6c2c1e-5b5a-4b1e-9d0e-0c8f2d1a7b6e_bob.db", LocalLibrary.fileName("3f6c2c1e-5b5a-4b1e-9d0e-0c8f2d1a7b6e", "bob"))
    }

    @Test
    fun unsafeUserNamesGetDistinctValidFiles() {
        val users = listOf("a/b", "a_b", "..", "Bob", "bob", "José", "x y")

        val names = users.map { LocalLibrary.fileName("s1", it) }

        assertEquals(names.toString(), 7, names.toSet().size)
        names.forEach { assertTrue(it, it.matches(Regex("^library_[A-Za-z0-9_-]+\\.db$"))) }
        assertEquals("library_s1_a_b.db", names[1]) // nothing to replace, no capitals: kept as it is
        // Same text but for case: file systems may ignore case, so the capitalised one is told apart
        assertFalse(names[3].equals(names[4], ignoreCase = true))
    }

    // ---- Opening, ready flags ------------------------------------------------------------------

    @Test
    fun nothingIsReadyBeforeAFullScan() {
        library.activate("s1", "bob")

        Stage.values().forEach { assertFalse(it.name, library.isReady(it)) }
        assertFalse(library.isSetUp())
        assertEquals(false, library.setUp().value)
        assertNotNull(library.database())
    }

    @Test
    fun readyStagesSurviveClosingAndReopening() {
        library.activate("s1", "bob")
        library.database()!!.syncDao().saveState(SyncStateRow(readyGenres = true, readyAlbums = true))
        library.markReady(Stage.ALBUMS)
        assertTrue(library.isReady(Stage.ALBUMS))

        library.close()
        assertFalse(library.isReady(Stage.ALBUMS))
        library.activate("s1", "bob")

        assertTrue(library.isReady(Stage.ALBUMS))
        assertTrue(library.isReady(Stage.GENRES))
        assertFalse(library.isReady(Stage.SONGS))
    }

    @Test
    fun songsAlreadyReadyWhenOpenedRunWhatWaitsForThem() {
        library.activate("s1", "bob")
        library.database()!!.syncDao().saveState(SyncStateRow(readySongs = true))
        library.close()
        var runs = 0
        library.onSongsReady = Runnable { runs++ }

        // A generation set to wait before the state was read, or in a process that died, runs now
        library.activate("s1", "bob")
        assertEquals(1, runs)

        // Becoming ready again in this process doesn't run it twice
        library.markReady(Stage.SONGS)
        assertEquals(1, runs)
    }

    @Test
    fun songsNotReadyWhenOpenedRunNothing() {
        var runs = 0
        library.onSongsReady = Runnable { runs++ }

        library.activate("s1", "bob")

        assertEquals(0, runs)
    }

    @Test
    fun theSetUpStateIsUnknownUntilLoaded() {
        library.activate("s1", "bob")
        library.database()!!.syncDao().saveState(SyncStateRow(fullScanDone = true))
        library.close()
        val queued = mutableListOf<Runnable>()
        library.executorsForTesting(Executor { queued += it }, direct)

        library.activate("s1", "bob")
        assertNull(library.setUp().value)
        assertFalse(library.isSetUp())
        while (queued.isNotEmpty()) queued.removeAt(0).run()

        assertEquals(true, library.setUp().value)
        assertTrue(library.isSetUp())
    }

    @Test
    fun aStaleLoadDoesntSetTheGenreRowidsOfTheLibraryOpenNow() {
        // Code review 2026-11-03: loads run on a pool; the previous library's, finishing last, said
        // the open one's genre rows held rowids, and its genre searches found nothing
        library.activate("s1", "bob") // a new library: its genre rowids are indexed
        library.activate("s2", "bob")
        library.database()!!.openHelper.writableDatabase.execSQL("DROP INDEX ${com.cappielloantonio.tempo.search.SearchSql.GENRE_ROWID_INDEX}")
        library.close()
        val queued = mutableListOf<Runnable>()
        library.executorsForTesting(Executor { queued += it }, direct)

        library.activate("s1", "bob")
        val staleLoad = queued.removeAt(0)
        library.activate("s2", "bob")
        while (queued.isNotEmpty()) queued.removeAt(0).run()
        staleLoad.run()

        assertFalse(com.cappielloantonio.tempo.search.SearchSql.genreRowids)
    }

    @Test
    fun aFinishedFullScanMarksTheLibrarySetUp() {
        library.activate("s1", "bob")

        library.markSetUp()

        assertTrue(library.isSetUp())
        assertEquals(true, library.setUp().value)
    }

    @Test
    fun switchingServersOpensTheOtherLibrary() {
        library.activate("s1", "bob")
        library.database()!!.syncDao().upsertSongs(listOf(SongRow(id = "on-s1", albumId = "a", title = "T")))

        library.activate("s2", "bob")
        assertEquals(0, count("SELECT COUNT(*) FROM song"))
        library.activate("s1", "bob")

        assertEquals(1, count("SELECT COUNT(*) FROM song WHERE id = 'on-s1'"))
        assertEquals(listOf("library_s1_bob.db", "library_s2_bob.db"), libraryFiles().filter { it.endsWith(".db") })
    }

    @Test
    fun closingOrDeletingTheLibraryStopsItsSync() {
        library.activate("s1", "bob")

        library.close()
        library.delete("s2", "amy")

        assertEquals(listOf("library-sync-s1-bob", "library-sync-s2-amy"), work.cancelled)
    }

    // The folder index the server used to send was kept on disk (MusicIndexCache, gone with plan
    // deviation 26): the first library opened clears it
    @Test
    fun openingALibraryDeletesTheOldFolderIndexFiles() {
        val old = File(context.cacheDir, "indexes").apply { mkdirs() }
        File(old, "srv_0.json.gz").writeText("old")

        library.activate("s1", "bob")

        assertFalse(old.exists())
    }

    @Test
    fun activatingWithoutALoginCloses() {
        library.activate("s1", "bob")

        library.activate(null, "bob")

        assertNull(library.database())
    }

    @Test
    fun theSignedInLibraryOpensWhenAskedFor() {
        store.edit().putString("server_id", "s1").putString("user", "bob").apply()

        assertNotNull(library.databaseFor("s1", "bob"))
        assertNull("another server's library isn't opened behind the user's back", library.databaseFor("s2", "bob"))
        assertNotNull(library.database())
    }

    // ---- The library filter --------------------------------------------------------------------

    private fun syncedLibraries() {
        library.activate("s1", "bob")
        val dao = library.database()!!.syncDao()
        dao.replaceLibraries(listOf(LibraryRow(1, "Music"), LibraryRow(2, "Audiobooks"), LibraryRow(3, "Empty")))
        dao.upsertAlbums(listOf(AlbumRow(id = "a1", name = "A", libraryId = 1), AlbumRow(id = "a2", name = "B", libraryId = 2)))
        library.reloadLibraries()
    }

    @Test
    fun allLibrariesMeansNoFilter() {
        syncedLibraries()

        Preferences.setServerId("s1")
        Preferences.setActiveMusicFolderId(null)
        assertNull(library.libraryFilter())
        Preferences.setActiveMusicFolderId("1")
        assertEquals(1, library.libraryFilter())
    }

    // Emulator pass 2026-10-17: with one library, choosing it sent every read through the per-library
    // queries (the folder index looked up an album per artist: 6.4 s cold instead of 1.5 s)
    @Test
    fun theOnlySyncedLibraryIsAll() {
        library.activate("s1", "bob")
        library.database()!!.syncDao().replaceLibraries(listOf(LibraryRow(1, "Music")))
        library.database()!!.syncDao().upsertAlbums(listOf(AlbumRow(id = "a1", name = "A", libraryId = 1)))
        library.reloadLibraries()
        Preferences.setServerId("s1")

        Preferences.setActiveMusicFolderId("1")
        assertNull(library.libraryFilter())
        assertEquals("the choice is kept", "1", Preferences.getActiveMusicFolderId())
        assertNull("a music folder's own library too", library.narrow(1))
        assertNull(library.narrow(null))
    }

    @Test
    fun oneOfSeveralLibrariesStaysAFilter() {
        syncedLibraries()

        assertEquals(2, library.narrow(2))
    }

    @Test
    fun aLibraryThatIsNotSyncedCountsAsAll() {
        syncedLibraries()
        Preferences.setServerId("s1")

        Preferences.setActiveMusicFolderId("9")
        assertNull(library.libraryFilter())
        assertNull("the setting goes back to all libraries", Preferences.getActiveMusicFolderId())

        Preferences.setActiveMusicFolderId("abc")
        assertNull(library.libraryFilter())
        assertNull(Preferences.getActiveMusicFolderId())
    }

    @Test
    fun aLibraryWithoutSyncedAlbumsIsNotOffered() {
        syncedLibraries()
        Preferences.setServerId("s1")

        Preferences.setActiveMusicFolderId("3")

        assertNull(library.libraryFilter())
        assertEquals(setOf(1, 2), library.syncedLibraryIds())
    }

    @Test
    fun beforeTheLibrariesAreKnownTheChoiceIsKept() {
        Preferences.setServerId("s1")
        Preferences.setActiveMusicFolderId("2")
        val queued = mutableListOf<Runnable>()
        library.executorsForTesting(Executor { queued += it }, direct)
        library.activate("s1", "bob")

        assertNull(library.libraryFilter())
        assertEquals("2", Preferences.getActiveMusicFolderId())
    }

    // ---- Addresses -----------------------------------------------------------------------------

    @Test
    fun anAddressWrittenDifferentlyIsTheSameAddress() {
        assertTrue(LocalLibrary.sameAddress("https://My.Music.com/", "https://my.music.com"))
        assertTrue(LocalLibrary.sameAddress(" https://my.music.com/nd/ ", "https://my.music.com/nd"))
        assertFalse(LocalLibrary.sameAddress("https://my.music.com/nd", "https://my.music.com"))
        assertFalse(LocalLibrary.sameAddress("https://my.music.com", "https://other.music.com"))
        assertFalse(LocalLibrary.sameAddress("http://my.music.com", "https://my.music.com"))
        assertTrue(LocalLibrary.sameAddress(null, null))
        assertFalse(LocalLibrary.sameAddress("https://my.music.com", null))
    }

    // ---- Deleting ------------------------------------------------------------------------------

    @Test
    fun deletingALibraryRemovesItsFilesAndToken() {
        library.activate("s1", "bob")
        library.database()!!.syncDao().upsertSongs(listOf(SongRow(id = "x", albumId = "a", title = "T")))
        Preferences.setNativeToken("s1", "bob", "jwt")

        library.delete("s1", "bob")

        assertNull(library.database())
        assertEquals(emptyList<String>(), libraryFiles())
        assertNull(Preferences.getNativeToken("s1", "bob"))
    }

    @Test
    fun deletingTheServerDeletesItsLibraryFile() {
        InMemoryDatabase().use {
            for ((server, user) in listOf("s1" to "bob", "s1" to "Amy", "s2" to "bob")) {
                library.activate(server, user)
                library.database()!!.syncDao().upsertSongs(listOf(SongRow(id = "x", albumId = "a", title = "T")))
                Preferences.setNativeToken(server, user, "jwt-$server-$user")
            }
            library.activate("s1", "bob")

            LoginViewModel(context as Application).deleteServer(Server("s1", "Home", "bob", "p", "https://music.example", null, 0L))
            DatabaseWorker.read({ null }, null)

            assertNull("the deleted server's library is closed", library.database())
            assertEquals(listOf("library_s2_bob.db"), libraryFiles().filter { it.endsWith(".db") })
            assertTrue(libraryFiles().none { it.startsWith("library_s1_") })
            assertNull(Preferences.getNativeToken("s1", "bob"))
            assertNull(Preferences.getNativeToken("s1", "Amy"))
            assertEquals("jwt-s2-bob", Preferences.getNativeToken("s2", "bob"))
        }
    }

    @Test
    fun theSizeIsTheFilesOnDisk() {
        library.activate("s1", "bob")
        library.database()!!.syncDao().upsertSongs((1..200).map { SongRow(id = "s$it", albumId = "a", title = "Title $it") })

        assertTrue(library.sizeBytes() > 0)
    }

    // ---- Reading -------------------------------------------------------------------------------

    @Test
    fun aReadAnswersOnTheMainThread() {
        val posted = mutableListOf<Runnable>()
        library.activate("s1", "bob")
        library.executorsForTesting(direct, Executor { posted += it })
        val answers = mutableListOf<Int>()

        library.read({ 42 }, { answers += it }, { answers += -1 })

        assertTrue(answers.isEmpty())
        posted.single().run()
        assertEquals(listOf(42), answers)
    }

    @Test
    fun aReadFailureFailsWithoutCrashing() {
        library.activate("s1", "bob")
        val answers = mutableListOf<String>()

        library.read<Int>({ throw SQLiteException("no such table: album_x") }, { answers += "result" }, { answers += "failure" })

        assertEquals(listOf("failure"), answers)
    }

    // On a cold start two slow reads (New releases, Flashback's decades) held every other read on
    // Home and Library up for ~9.5 s behind them on the one reader thread
    @Test
    fun aSlowReadDoesntHoldUpTheOthers() {
        library.resetForTesting() // the app's own reader threads
        val release = CountDownLatch(1)
        val fastRan = CountDownLatch(1)
        try {
            library.read({ release.await(5, TimeUnit.SECONDS) }, { }, { })
            library.read({ fastRan.countDown() }, { }, { })

            assertTrue("the fast read ran while the slow one was still running", fastRan.await(2, TimeUnit.SECONDS))
        } finally {
            release.countDown()
        }
    }

    @Test
    fun aSupersededSearchNeverRuns() {
        val searches = Executors.newSingleThreadExecutor()
        library.executorsForTesting(direct, direct, searches)
        val firstStarted = CountDownLatch(1)
        val release = CountDownLatch(1)
        val ran = java.util.Collections.synchronizedList(mutableListOf<String>())
        val answered = java.util.Collections.synchronizedList(mutableListOf<String>())

        library.search({ firstStarted.countDown(); release.await(5, TimeUnit.SECONDS); ran += "a"; "a" }, { answered += it })
        assertTrue(firstStarted.await(5, TimeUnit.SECONDS))
        library.search({ ran += "b"; "b" }, { answered += it })
        library.search({ ran += "c"; "c" }, { answered += it })
        release.countDown()
        searches.shutdown()
        assertTrue(searches.awaitTermination(5, TimeUnit.SECONDS))

        assertEquals(listOf("a", "c"), ran)
        assertEquals("a's answer came after newer searches were asked for", listOf("c"), answered)
    }

    @Test
    fun aCancelledSearchNeverAnswers() {
        val queued = mutableListOf<Runnable>()
        library.executorsForTesting(direct, direct, Executor { queued += it })
        val answered = mutableListOf<String>()

        val search = library.search({ "a" }, { answered += it })
        search.cancel()
        queued.forEach { it.run() }

        assertTrue(answered.isEmpty())
    }

    // ---- Busy: what start-up's regenerations wait out (FOLLOWUPS 1.13, 5) -------------------------

    @Test
    fun busyWhileAReadOrWriteIsWaitingOrRunning() {
        library.activate("s1", "bob")
        val held = ArrayDeque<Runnable>()
        library.executorsForTesting(Executor { held.addLast(it) }, direct)
        assertFalse(library.busy())

        library.read({ 1 }, {}, {})
        library.write {}
        assertTrue(library.busy())
        held.removeFirst().run()
        assertTrue(library.busy())
        held.removeFirst().run()

        assertFalse(library.busy())
    }

    @Test
    fun aFailedReadIsNoLongerBusy() {
        library.activate("s1", "bob")

        library.read({ throw SQLiteException("gone") }, {}, {})
        library.write { throw SQLiteException("gone") }

        assertFalse(library.busy())
    }
}
