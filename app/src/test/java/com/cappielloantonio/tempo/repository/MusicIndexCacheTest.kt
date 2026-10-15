package com.cappielloantonio.tempo.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.subsonic.models.Artist
import com.cappielloantonio.tempo.subsonic.models.Index
import com.cappielloantonio.tempo.subsonic.models.Indexes
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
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
import org.junit.rules.TemporaryFolder
import java.util.Date
import java.util.concurrent.Executor

class MusicIndexCacheTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: FakeSubsonic
    private lateinit var cache: MusicIndexCache
    private var promotions = 0

    private lateinit var savedFiles: Executor
    private lateinit var savedMainThread: Executor
    private lateinit var savedPromote: Runnable

    @Before
    fun setUp() {
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
        Preferences.setServer("https://music.example")
        Preferences.setUser("alice")

        savedFiles = MusicIndexCache.files
        savedMainThread = MusicIndexCache.mainThread
        savedPromote = MusicIndexCache.promoteBackground
        MusicIndexCache.files = Executor { it.run() }
        MusicIndexCache.mainThread = Executor { it.run() }
        MusicIndexCache.promoteBackground = Runnable { promotions++ }

        cache = MusicIndexCache(folder.root)
    }

    @After
    fun tearDown() {
        MusicIndexCache.files = savedFiles
        MusicIndexCache.mainThread = savedMainThread
        MusicIndexCache.promoteBackground = savedPromote
        server.close()
    }

    private fun index(lastModified: Long, vararg names: String) = Indexes().apply {
        this.lastModified = lastModified
        indices = listOf(Index().apply {
            name = "A"
            artists = names.map { n -> Artist().apply { id = "id-$n"; name = n; starred = Date(1_000) } }
        })
    }

    private fun notModified(lastModified: Long) = Indexes().apply { this.lastModified = lastModified }

    private fun names(indexes: Indexes?) = indexes?.indices?.flatMap { it.artists.orEmpty() }?.map { it.name }

    @Test
    fun theFirstOpenAsksForTheWholeIndex() {
        val live = cache.get("1")

        val call = server.only("getIndexes")
        assertEquals("1", call.arg<String>(0))
        assertNull(call.arg<Long>(1))
        assertFalse(call.isSentInBackground)

        call.reply { it.indexes = index(100, "Abba") }
        assertEquals(listOf("Abba"), names(live.value))
    }

    @Test
    fun theNextOpenShowsTheIndexAtOnceAndChecksItWithTheServer() {
        cache.get("1")
        server.only("getIndexes").reply { it.indexes = index(100, "Abba") }

        val live = cache.get("1")

        assertEquals(listOf("Abba"), names(live.value))
        val check = server.last("getIndexes")
        assertEquals(2, server.count("getIndexes"))
        assertEquals(100L, check.arg<Long>(1))
    }

    @Test
    fun anUnchangedIndexIsKept() {
        cache.get("1")
        server.only("getIndexes").reply { it.indexes = index(100, "Abba") }
        val live = cache.get("1")
        val shown = live.value

        server.last("getIndexes").reply { it.indexes = notModified(100) }

        assertSame(shown, live.value)
    }

    @Test
    fun aChangedIndexReplacesTheOneShown() {
        cache.get("1")
        server.only("getIndexes").reply { it.indexes = index(100, "Abba") }
        val live = cache.get("1")

        server.last("getIndexes").reply { it.indexes = index(200, "Abba", "Bjork") }

        assertEquals(listOf("Abba", "Bjork"), names(live.value))
    }

    @Test
    fun aFailedCheckKeepsTheIndexShown() {
        cache.get("1")
        server.only("getIndexes").reply { it.indexes = index(100, "Abba") }
        val live = cache.get("1")

        server.last("getIndexes").fail()

        assertEquals(listOf("Abba"), names(live.value))
    }

    @Test
    fun theIndexIsKeptOnDiskForTheNextStart() {
        cache.get("1")
        server.only("getIndexes").reply { it.indexes = index(100, "Abba", "Bjork") }

        // A new process: nothing in memory
        val live = MusicIndexCache(folder.root).get("1")

        assertEquals(listOf("Abba", "Bjork"), names(live.value))
        assertEquals("id-Bjork", live.value!!.indices!![0].artists!![1].id)
        assertEquals(Date(1_000), live.value!!.indices!![0].artists!![0].starred)
        assertEquals(100L, server.last("getIndexes").arg<Long>(1))
    }

    @Test
    fun anotherServersIndexIsNeverShown() {
        cache.get("1")
        server.only("getIndexes").reply { it.indexes = index(100, "Abba") }
        Preferences.setServer("https://other.example")

        val live = MusicIndexCache(folder.root).get("1")

        assertNull(live.value)
        assertNull(server.last("getIndexes").arg<Long>(1))
    }

    @Test
    fun anotherFoldersIndexIsKeptApart() {
        cache.get("1")
        server.only("getIndexes").reply { it.indexes = index(100, "Abba") }

        val live = cache.get("2")

        assertNull(live.value)
        assertNull(server.last("getIndexes").arg<Long>(1))
    }

    @Test
    fun aPrefetchAsksInTheBackground() {
        cache.prefetch("1")

        val call = server.only("getIndexes")
        assertTrue(call.isSentInBackground)
        call.reply { it.indexes = index(100, "Abba") }

        assertEquals(listOf("Abba"), names(cache.get("1").value))
    }

    @Test
    fun openingDuringAPrefetchHurriesItInsteadOfAskingAgain() {
        cache.prefetch("1")

        val live = cache.get("1")

        assertEquals(1, server.count("getIndexes"))
        assertEquals(1, promotions)
        server.only("getIndexes").reply { it.indexes = index(100, "Abba") }
        assertEquals(listOf("Abba"), names(live.value))
    }

    @Test
    fun aPrefetchOfAnIndexCheckedThisRunSendsNothing() {
        cache.get("1")
        server.only("getIndexes").reply { it.indexes = index(100, "Abba") }

        cache.prefetch("1")

        assertEquals(1, server.count("getIndexes"))
    }

    @Test
    fun aPrefetchFromDiskOnlyChecksTheIndex() {
        cache.get("1")
        server.only("getIndexes").reply { it.indexes = index(100, "Abba") }

        val fresh = MusicIndexCache(folder.root)
        fresh.prefetch("1")

        val check = server.last("getIndexes")
        assertTrue(check.isSentInBackground)
        assertEquals(100L, check.arg<Long>(1))
        assertEquals(listOf("Abba"), names(fresh.get("1").value))
    }
}
