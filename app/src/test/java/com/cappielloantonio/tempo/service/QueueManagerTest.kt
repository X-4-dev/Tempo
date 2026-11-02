package com.cappielloantonio.tempo.service

import com.cappielloantonio.tempo.model.QueueInfo
import com.cappielloantonio.tempo.model.QueueSource
import com.cappielloantonio.tempo.model.QueueSource.Type.ALBUM
import com.cappielloantonio.tempo.model.QueueSource.Type.GENERATOR
import com.cappielloantonio.tempo.model.QueueSource.Type.MANUAL
import com.cappielloantonio.tempo.model.QueueSource.Type.PLAYLIST
import com.cappielloantonio.tempo.subsonic.models.Child
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The queue rules, on an in-memory store with the DAO's semantics. */
class QueueManagerTest {
    private class FakeStore : QueueManager.Store {
        val queues = LinkedHashMap<String, QueueInfo>()
        val songs = HashMap<String, List<Child>>()
        var updates = 0

        override fun all() = queues.values.sortedWith(compareByDescending<QueueInfo> { it.pinned }.thenByDescending { it.lastUsed })
        override fun get(id: String) = queues[id]
        override fun findBySource(type: String, id: String) = queues.values.firstOrNull { it.sourceType == type && it.sourceId == id }
        override fun insert(queue: QueueInfo) { check(queues.put(queue.id, queue) == null) }
        override fun update(queue: QueueInfo) { updates++; queues[queue.id] = queue }
        val positions = HashMap<Pair<String, String>, Long>()

        override fun delete(id: String) { queues.remove(id); songs.remove(id); positions.keys.removeIf { it.first == id } }
        override fun deleteAll() { queues.clear(); songs.clear(); positions.clear() }
        // New songs: the old ones' positions go, as replaceAllFresh does
        override fun replaceSongs(id: String, songs: List<Child>) { this.songs[id] = songs.toList(); positions.keys.removeIf { it.first == id } }
        override fun savePosition(id: String, songId: String, positionMs: Long) { positions[id to songId] = positionMs }
        override fun position(id: String, songId: String) = positions[id to songId] ?: 0L
        override fun hasSong(id: String, songId: String) = songs[id].orEmpty().any { it.id == songId }
        override fun evictable(currentId: String) = queues.values
            .filter { !it.pinned && it.sourceType != "GENERATOR" && it.id != currentId }
            .minByOrNull { it.lastUsed }
        override fun countCapped() = queues.values.count { !it.pinned && it.sourceType != "GENERATOR" }
    }

    private class FakePrefs : QueueManager.Prefs {
        override var currentQueueId: String? = null
        override var cap = 3
        override var defaultShuffle = false
        override var defaultRepeatMode = 0
    }

    private val store = FakeStore()
    private val prefs = FakePrefs()
    private var now = 0L
    private var ids = 0
    private val manager = QueueManager(store, prefs, { now }, { "q${++ids}" })

    private fun songs(vararg ids: String) = ids.map { Child(id = it) }
    private fun album(id: String, name: String = "Album $id") = QueueSource(ALBUM, id, name)
    private fun gen(id: String, name: String = "Gen $id") = QueueSource(GENERATOR, id, name)
    private fun songsOf(id: String) = store.songs[id].orEmpty().map { it.id }
    // Where the queue's current song was left
    private fun positionOf(id: String) = store.get(id)!!.currentSongId?.let { manager.position(id, it) } ?: 0L

    private fun state(version: Long, song: String?, position: Long, shuffle: Boolean = false, repeat: Int = 0, order: String? = null) =
        QueueState(version, song, position, shuffle, repeat, order)

    @Test
    fun aNewQueueIsNamedFromItsSourceAndBecomesCurrent() {
        val started = manager.start(album("1", "Blue"), songs("a", "b"))

        assertFalse(started.reused)
        assertEquals("Blue", started.queue.name)
        assertEquals("ALBUM", started.queue.sourceType)
        assertEquals(started.queue.id, prefs.currentQueueId)
        assertEquals(listOf("a", "b"), songsOf(started.queue.id))
    }

    @Test
    fun aStartsFirstHalfOnlyReadsAndTheSecondStoresIt() {
        val id = manager.start(album("1"), songs("a")).queue.id
        val updatesBefore = store.updates

        prefs.currentQueueId = "other"
        val started = manager.prepareStart(album("1"))
        assertTrue(started.reused)
        // Not current until its songs are stored
        assertEquals("other", prefs.currentQueueId)
        assertEquals(updatesBefore, store.updates)
        assertEquals(listOf("a"), songsOf(id))

        manager.commitStart(started, songs("b", "c"))
        assertEquals(listOf("b", "c"), songsOf(id))
        assertEquals(id, prefs.currentQueueId)
        assertEquals(updatesBefore + 1, store.updates)
    }

    @Test
    fun aNewQueueIsOnlyStoredBySecondHalf() {
        val started = manager.prepareStart(album("1"))
        assertTrue(store.queues.isEmpty())
        assertNull(prefs.currentQueueId)

        manager.commitStart(started, songs("a"))
        assertEquals(started.queue, store.queues[started.queue.id])
        assertEquals(started.queue.id, prefs.currentQueueId)
    }

    @Test
    fun theSameSourceReusesItsQueue() {
        val id = manager.start(album("1"), songs("a")).queue.id
        manager.rename(id, "Mine")
        manager.saveState(id, state(0, "a", 5, shuffle = true, repeat = 2, order = "0"))

        val again = manager.start(album("1"), songs("c", "d"))

        assertTrue(again.reused)
        assertEquals(id, again.queue.id)
        assertEquals("Mine", again.queue.name)
        assertTrue(again.queue.shuffle)
        assertEquals(2, again.queue.repeatMode)
        assertNull(again.queue.shuffleOrder)
        assertEquals(listOf("c", "d"), songsOf(id))
        assertEquals(1, manager.all().size)
    }

    @Test
    fun reuseRaisesTheContentsVersion() {
        val first = manager.start(album("1"), songs("a")).queue.contentsVersion

        val second = manager.start(album("1"), songs("b")).queue.contentsVersion

        assertEquals(first + 1, second)
    }

    @Test
    fun aReusedQueueTakesTheSourcesNewNameUnlessRenamed() {
        manager.start(album("1", "Old"), songs("a"))

        assertEquals("New", manager.start(album("1", "New"), songs("a")).queue.name)
    }

    @Test
    fun aSourceWithoutAnIdNeverMatches() {
        manager.start(QueueSource(MANUAL, null, "Queue"), songs("a"))
        manager.start(QueueSource(MANUAL, null, "Queue"), songs("b"))

        assertEquals(2, manager.all().size)
    }

    @Test
    fun theSameIdOfAnotherTypeIsAnotherQueue() {
        manager.start(album("1"), songs("a"))
        manager.start(QueueSource(PLAYLIST, "1", "P"), songs("b"))

        assertEquals(2, manager.all().size)
    }

    @Test
    fun aNewQueueInheritsTheCurrentQueuesModes() {
        val id = manager.start(album("1"), songs("a")).queue.id
        manager.saveState(id, state(0, "a", 0, shuffle = true, repeat = 2))

        val next = manager.start(album("2"), songs("b")).queue

        assertTrue(next.shuffle)
        assertEquals(2, next.repeatMode)
    }

    @Test
    fun theFirstQueueTakesTheGlobalModes() {
        prefs.defaultShuffle = true
        prefs.defaultRepeatMode = 1

        val queue = manager.start(album("1"), songs("a")).queue

        assertTrue(queue.shuffle)
        assertEquals(1, queue.repeatMode)
    }

    @Test
    fun theCapDropsTheLeastRecentlyUsedQueue() {
        for (i in 1..4) {
            now = i.toLong()
            manager.start(album("$i"), songs("s$i"))
        }

        assertEquals(listOf("Album 4", "Album 3", "Album 2"), manager.all().map { it.name })
        assertTrue(store.songs["q1"] == null)
    }

    @Test
    fun pinnedQueuesSurviveAndDontCount() {
        prefs.cap = 2
        now = 1
        val a = manager.start(album("A"), songs("a")).queue.id
        manager.setPinned(a, true)
        for ((i, s) in listOf("B", "C", "D").withIndex()) {
            now = 2L + i
            manager.start(album(s), songs(s))
        }

        assertTrue(store.get(a) != null)
        assertEquals(setOf("Album C", "Album D"), manager.all().filter { !it.pinned }.map { it.name }.toSet())
        assertEquals(3, manager.all().size)
    }

    @Test
    fun theNewCurrentQueueIsNeverTheOneEvicted() {
        prefs.cap = 1
        now = 0
        manager.start(album("A"), songs("a"))
        manager.start(album("B"), songs("b"))

        assertEquals(listOf("Album B"), manager.all().map { it.name })
    }

    @Test
    fun aLowerCapOnlyActsOnTheNextNewQueue() {
        prefs.cap = 4
        for (i in 1..4) {
            now = i.toLong()
            manager.start(album("$i"), songs("s$i"))
        }
        prefs.cap = 2
        manager.current()
        assertEquals(4, manager.all().size)

        now = 5
        manager.start(album("5"), songs("s5"))

        assertEquals(2, manager.all().size)
    }

    @Test
    fun deletingTheCurrentQueueMovesToTheMostRecentlyUsedOther() {
        now = 1
        val p = manager.start(album("P"), songs("p")).queue.id
        manager.setPinned(p, true)
        now = 5
        val a = manager.start(album("A"), songs("a")).queue.id
        now = 9
        val c = manager.start(album("C"), songs("c")).queue.id

        val deleted = manager.delete(c)

        assertTrue(deleted.wasCurrent)
        assertEquals(a, deleted.next!!.id)
        assertEquals(a, prefs.currentQueueId)
    }

    @Test
    fun deletingTheLastQueueLeavesNone() {
        val only = manager.start(album("1"), songs("a")).queue.id

        val deleted = manager.delete(only)

        assertTrue(deleted.wasCurrent)
        assertNull(deleted.next)
        assertNull(prefs.currentQueueId)
    }

    @Test
    fun deletingAnotherQueueKeepsTheCurrentOne() {
        now = 1
        val a = manager.start(album("A"), songs("a")).queue.id
        now = 2
        val b = manager.start(album("B"), songs("b")).queue.id

        val deleted = manager.delete(a)

        assertFalse(deleted.wasCurrent)
        assertNull(deleted.next)
        assertEquals(b, prefs.currentQueueId)
    }

    @Test
    fun aMissingCurrentFallsBackToTheMostRecentlyUsed() {
        now = 1
        manager.start(album("A"), songs("a"))
        now = 2
        val b = manager.start(album("B"), songs("b")).queue.id
        now = 3
        manager.start(album("C"), songs("c")).queue.id.also { store.queues.getValue(it).apply { lastUsed = 0; pinned = true } }
        prefs.currentQueueId = "gone"

        assertEquals(b, manager.current()!!.id)
        assertEquals(b, prefs.currentQueueId)
    }

    @Test
    fun noCurrentQueueMeansNone() {
        manager.start(album("A"), songs("a"))
        prefs.currentQueueId = null

        assertNull(manager.current())
    }

    @Test
    fun aPositionAloneIsSavedWithoutWritingTheQueuesRow() {
        // PB-8's saves while playing: the queue's row is observed by the queue list and Library
        now = 0
        val id = manager.start(album("1"), songs("a", "b")).queue.id
        manager.saveState(id, state(0, "b", 12))
        val writes = store.updates

        now = 90_000
        manager.saveState(id, state(0, "b", 30_000))
        manager.saveState(id, state(0, "b", 60_000))

        assertEquals(writes, store.updates)
        assertEquals(60_000L, positionOf(id))
    }

    @Test
    fun aChangeTouchesLastUsedAtMostOnceAMinute() {
        now = 0
        val id = manager.start(album("1"), songs("a", "b")).queue.id

        now = 30_000
        manager.saveState(id, state(0, "b", 12))
        assertEquals(0L, store.get(id)!!.lastUsed)
        assertEquals(12L, positionOf(id))

        now = 60_000
        manager.saveState(id, state(0, "a", 13))
        assertEquals(60_000L, store.get(id)!!.lastUsed)
    }

    @Test
    fun anUnchangedStateIsNotWrittenAgain() {
        now = 0
        val id = manager.start(album("1"), songs("a", "b")).queue.id
        manager.saveState(id, state(0, "b", 12, shuffle = true, repeat = 1, order = "1,0"))
        val writes = store.updates

        // A pause and a track-change event report the same state; a minute on, still nothing
        now = 30_000
        manager.saveState(id, state(0, "b", 12, shuffle = true, repeat = 1, order = "1,0"))
        now = 90_000
        manager.saveState(id, state(0, "b", 12, shuffle = true, repeat = 1, order = "1,0"))
        assertEquals(writes, store.updates)

        manager.saveState(id, state(0, "b", 12, shuffle = true, repeat = 1, order = "0,1"))
        assertEquals(writes + 1, store.updates)
        assertEquals("0,1", store.get(id)!!.shuffleOrder)
    }

    @Test
    fun saveStateIgnoresASongTheQueueDoesntHold() {
        val id = manager.start(album("1"), songs("a", "b")).queue.id
        manager.saveState(id, state(0, "a", 7))

        manager.saveState(id, state(0, "z", 99))
        manager.saveState(id, state(0, null, 99))

        assertEquals("a", store.get(id)!!.currentSongId)
        assertEquals(7L, positionOf(id))
    }

    @Test
    fun aStaleSaveAfterARegenerateIsDropped() {
        val id = manager.regenerate(gen("g1"), songs("a", "b", "c")).id
        store.queues.getValue(id).contentsVersion = 3

        manager.saveState(id, state(2, "c", 50))
        assertEquals("a", store.get(id)!!.currentSongId)
        assertEquals(0L, positionOf(id))

        manager.saveState(id, state(3, "c", 50))
        assertEquals("c", store.get(id)!!.currentSongId)
        assertEquals(50L, positionOf(id))
    }

    @Test
    fun aBlankRenameKeepsTheOldName() {
        val id = manager.start(album("1", "Blue"), songs("a")).queue.id

        manager.rename(id, "  ")
        assertEquals("Blue", store.get(id)!!.name)
        assertFalse(store.get(id)!!.renamed)

        manager.rename(id, " Road trip ")
        assertEquals("Road trip", store.get(id)!!.name)
        assertTrue(store.get(id)!!.renamed)
    }

    @Test
    fun deleteAllExceptKeepsOnlyTheGivenQueueEvenOverPinnedOnes() {
        now = 1
        manager.start(album("A"), songs("a")).queue.id.also { manager.setPinned(it, true) }
        now = 2
        manager.start(album("B"), songs("b"))
        now = 3
        val c = manager.start(album("C"), songs("c")).queue.id

        manager.deleteAllExcept(c)

        assertEquals(listOf(c), manager.all().map { it.id })
    }

    @Test
    fun deleteAllLeavesNoQueueAndNoneCurrent() {
        now = 1
        manager.start(album("A"), songs("a")).queue.id.also { manager.setPinned(it, true) }
        now = 2
        manager.start(album("B"), songs("b"))

        manager.deleteAll()

        assertTrue(manager.all().isEmpty())
        assertEquals(null, prefs.currentQueueId)
    }

    @Test
    fun addingWithNoQueueMakesAManualQueue() {
        val made = manager.ensureCurrent("Queue")

        assertEquals("Queue", made.name)
        assertEquals("MANUAL", made.sourceType)
        assertEquals(made.id, prefs.currentQueueId)
        assertEquals(made.id, manager.ensureCurrent("Queue").id)
        assertEquals(1, manager.all().size)
    }

    @Test
    fun makeCurrentTouchesTheQueueAndIgnoresAMissingOne() {
        now = 1
        val a = manager.start(album("A"), songs("a")).queue.id
        manager.start(album("B"), songs("b"))
        now = 7

        assertEquals(a, manager.makeCurrent(a)!!.id)
        assertEquals(a, prefs.currentQueueId)
        assertEquals(7L, store.get(a)!!.lastUsed)

        assertNull(manager.makeCurrent("gone"))
        assertEquals(a, prefs.currentQueueId)
    }

    // ---- Generator queues ----------------------------------------------------------------------

    @Test
    fun generatorQueuesNeverCountOrGetEvicted() {
        prefs.cap = 2
        now = 0
        val g = manager.regenerate(gen("g1"), songs("x")).id
        for ((i, s) in listOf("A", "B", "C").withIndex()) {
            now = 1L + i
            manager.start(album(s), songs(s))
        }

        assertTrue(store.get(g) != null)
        assertEquals(setOf("Album B", "Album C"), manager.all().filter { it.id != g }.map { it.name }.toSet())
    }

    @Test
    fun regenerateMakesOrRebuildsTheQueueWithoutMakingItCurrent() {
        val x = manager.start(album("X"), songs("x")).queue.id

        val made = manager.regenerate(gen("g1"), songs("a", "b"))
        assertEquals(listOf("a", "b"), songsOf(made.id))
        assertEquals("a", made.currentSongId)
        assertEquals(0L, positionOf(made.id))
        assertEquals("GENERATOR", made.sourceType)
        assertEquals("g1", made.sourceId)
        assertEquals(x, prefs.currentQueueId)

        manager.saveState(made.id, state(made.contentsVersion, "b", 9, shuffle = true, order = "1,0"))
        val version = store.get(made.id)!!.contentsVersion

        val again = manager.regenerate(gen("g1"), songs("c"))
        assertEquals(made.id, again.id)
        assertEquals(listOf("c"), songsOf(made.id))
        assertEquals("c", again.currentSongId)
        assertEquals(0L, positionOf(made.id))
        assertNull(again.shuffleOrder)
        assertTrue("keeps its shuffle", again.shuffle)
        assertEquals(version + 1, again.contentsVersion)
        assertEquals(x, prefs.currentQueueId)
    }

    @Test
    fun aRegeneratedQueueKeepsAHandMadeName() {
        val id = manager.regenerate(gen("g1", "Old"), songs("a")).id
        manager.rename(id, "Mine")

        assertEquals("Mine", manager.regenerate(gen("g1", "New"), songs("b")).name)
    }

    @Test
    fun aRegeneratedQueueTakesTheGeneratorsNewName() {
        manager.regenerate(gen("g1", "Old"), songs("a"))

        assertEquals("New", manager.regenerate(gen("g1", "New"), songs("b")).name)
    }

    @Test(expected = IllegalArgumentException::class)
    fun onlyAGeneratorRegenerates() {
        manager.regenerate(album("1"), songs("a"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun aRegenerateNeedsSongs() {
        manager.regenerate(gen("g1"), emptyList())
    }

    @Test
    fun forSourceFindsTheGeneratorsQueue() {
        val id = manager.regenerate(gen("g1"), songs("a")).id

        assertEquals(id, manager.forSource(gen("g1"))!!.id)
        assertNull(manager.forSource(gen("g2")))
        assertNull(manager.forSource(QueueSource(MANUAL, null, "Queue")))
    }

    @Test
    fun aSourceRenameFollowsUnlessRenamedByHand() {
        val id = manager.regenerate(gen("g1", "Old"), songs("a")).id

        manager.renameFromSource(gen("g1", "New"))
        assertEquals("New", store.get(id)!!.name)

        manager.rename(id, "Mine")
        manager.renameFromSource(gen("g1", "Newer"))
        assertEquals("Mine", store.get(id)!!.name)
    }

    @Test
    fun clearCurrentForgetsWhichWasCurrentAndKeepsTheQueues() {
        manager.start(album("1"), songs("a"))

        manager.clearCurrent()

        assertNull(prefs.currentQueueId)
        assertEquals(1, manager.all().size)
        assertNotEquals(0, store.songs.size)
    }
}
