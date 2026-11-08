package com.cappielloantonio.tempo.smartplaylist

import com.cappielloantonio.tempo.model.GeneratorRow
import com.cappielloantonio.tempo.model.QueueInfo
import com.cappielloantonio.tempo.model.QueueSource
import com.cappielloantonio.tempo.smartplaylist.GeneratorRunner.Notice
import com.cappielloantonio.tempo.smartplaylist.GeneratorRunner.Trigger
import com.cappielloantonio.tempo.subsonic.models.Child
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a generation writes its queue and when it starts playback (spec §11.2–§11.5). */
class GeneratorRunnerTest {
    private val day = 86_400_000L
    private var now = 100 * day

    private val rows = LinkedHashMap<Long, GeneratorRow>()
    private val store = object : GeneratorRunner.Store {
        override fun get(id: Long) = rows[id]
        override fun all() = rows.values.toList()
        override fun markGenerated(id: Long, atMs: Long) { rows[id]?.let { rows[id] = it.copy(generatedAt = atMs) } }
        override fun setWaiting(id: Long, waiting: Boolean) { rows[id]?.let { rows[id] = it.copy(waiting = waiting) } }
        override fun delete(id: Long) { rows.remove(id) }
    }

    private val queueOf = HashMap<Long, QueueInfo>()
    private var currentId: String? = null
    private var lastStarted = 0L
    private val started = mutableListOf<String>()
    private val written = mutableListOf<Pair<String, List<String>>>()
    private val queues = object : GeneratorRunner.Queues {
        override fun current() = queueOf.values.firstOrNull { it.id == currentId } ?: currentId?.let { QueueInfo(it) }
        override fun forGenerator(id: Long) = queueOf[id]
        override fun regenerate(source: QueueSource, songs: List<Child>): QueueInfo {
            val id = source.id!!.toLong()
            val queue = queueOf.getOrPut(id) { QueueInfo("q$id") }
            written += queue.id to songs.map { it.id }
            return queue
        }
        override fun lastStartedAt() = lastStarted
        override fun start(queueId: String, shuffle: Boolean) {
            started += if (shuffle) "$queueId shuffled" else queueId
            currentId = queueId
        }
    }

    private var login: String? = "s1/u1"
    private var ready = true
    private val notices = mutableListOf<Notice>()
    private var songAsks = 0
    private var result: List<Child>? = listOf(Child(id = "a"), Child(id = "b"))
    private var duringGeneration: () -> Unit = {}
    private val jobs = ArrayDeque<Runnable>()
    private val idleWaits = ArrayDeque<Runnable>()

    private val runner = GeneratorRunner(
        store,
        songs = { songAsks++; duringGeneration(); result },
        queues = queues,
        login = { login },
        clock = { now },
        isLibraryReady = { ready },
        notify = { notices += it },
        executor = { jobs.addLast(it) },
        whenIdle = { idleWaits.addLast(it) },
    )

    private fun generator(id: Long, refresh: GeneratorRefresh = GeneratorRefresh.START, generatedAt: Long = 0, waiting: Boolean = false) {
        rows[id] = GeneratorRow(id = id, name = "Gen $id", rules = """{"all":[{"is":{"genre":"Tango"}}],"sort":"random","limit":200}""",
            refresh = refresh.name, generatedAt = generatedAt, waiting = waiting)
    }

    private fun withQueue(id: Long) = QueueInfo("q$id").also { queueOf[id] = it }

    /** Start-up's regenerations, each once the app is idle, until none is left. */
    private fun startUpSettled() {
        runner.startUp()
        while (idleWaits.isNotEmpty() || jobs.isNotEmpty()) {
            while (idleWaits.isNotEmpty()) idleWaits.removeFirst().run()
            while (jobs.isNotEmpty()) jobs.removeFirst().run()
        }
    }

    @Test
    fun startUpRegeneratesOneGeneratorEachTimeTheAppIsIdle() {
        // Every due generator at once competed for the disk with the app's own start-up (FOLLOWUPS 1.13, 5)
        generator(1)
        generator(2)
        withQueue(1)
        withQueue(2)

        runner.startUp()
        assertTrue(written.isEmpty())
        assertTrue(jobs.isEmpty())

        idleWaits.removeFirst().run()
        jobs.removeFirst().run()
        assertEquals(listOf("q1"), written.map { it.first })
        assertEquals(1, idleWaits.size)
        assertTrue(jobs.isEmpty())

        idleWaits.removeFirst().run()
        jobs.removeFirst().run()
        assertEquals(listOf("q1", "q2"), written.map { it.first })
        assertTrue(idleWaits.isEmpty())
    }

    @Test
    fun aPlayDuringStartUpDoesntWaitForTheRestOfIt() {
        generator(1)
        generator(2)
        generator(3)
        withQueue(1)
        withQueue(2)
        runner.startUp()
        idleWaits.removeFirst().run()
        jobs.removeFirst().run()

        runner.later { it.playOrGenerate(3, false) }
        idleWaits.removeFirst().run()
        while (jobs.isNotEmpty()) jobs.removeFirst().run()

        assertEquals(listOf("q1", "q3", "q2"), written.map { it.first })
        assertEquals(listOf("q3"), started)
    }

    @Test
    fun startUpRunsOnlyTheGeneratorsAsked() {
        // StartUpWork regenerates the ones that read listening data after the listening check
        generator(1)
        withQueue(1)

        runner.startUp { it.usesListening() }
        assertTrue(idleWaits.isEmpty())

        runner.startUp { !it.usesListening() }
        idleWaits.removeFirst().run()
        jobs.removeFirst().run()
        assertEquals(listOf("q1"), written.map { it.first })
    }

    @Test
    fun startUpWithNothingDueWaitsForNothing() {
        generator(1, GeneratorRefresh.ASK)
        withQueue(1)

        runner.startUp()

        assertTrue(idleWaits.isEmpty())
    }

    @Test
    fun playWithAQueueSwitchesWithoutGenerating() {
        generator(1)
        withQueue(1)

        runner.playOrGenerate(1, false)

        assertEquals(0, songAsks)
        assertEquals(listOf("q1"), started)
    }

    @Test
    fun shuffleWithAQueueSwitchesShuffled() {
        generator(1)
        withQueue(1)

        runner.playOrGenerate(1, true)

        assertEquals(listOf("q1 shuffled"), started)
        assertEquals(0, songAsks)
    }

    @Test
    fun playWithoutAQueueGeneratesThenStarts() {
        generator(1)

        runner.playOrGenerate(1, false)

        assertEquals(listOf("q1" to listOf("a", "b")), written)
        assertEquals(listOf("q1"), started)
        assertEquals(now, rows[1]!!.generatedAt)
    }

    @Test
    fun aLateFirstGenerationDoesntStartOverSomethingElse() {
        generator(1)
        duringGeneration = { lastStarted = now + 1 }

        runner.playOrGenerate(1, false)

        assertEquals(1, written.size)
        assertTrue(started.isEmpty())
    }

    @Test
    fun somethingStartedAtTheSameMomentStillLetsItStart() {
        generator(1)
        lastStarted = now

        runner.run(1, Trigger.PLAY)

        assertEquals(listOf("q1"), started)
    }

    @Test
    fun startUpSkipsAQueueThatIsCurrentWhenDone() {
        generator(1)
        val queue = withQueue(1)
        duringGeneration = { currentId = queue.id }

        startUpSettled()

        assertTrue(written.isEmpty())
        assertTrue(notices.isEmpty())
    }

    @Test
    fun startUpOnlyRefreshesGeneratorsWithAQueue() {
        generator(1)
        generator(2)
        withQueue(2)

        startUpSettled()

        assertEquals(listOf("q2"), written.map { it.first })
        assertTrue("start-up never starts playback", started.isEmpty())
    }

    @Test
    fun dailyAndWeeklyWaitForTheirPeriod() {
        generator(1, GeneratorRefresh.DAILY, generatedAt = now - day + 1)
        generator(2, GeneratorRefresh.DAILY, generatedAt = now - day)
        generator(3, GeneratorRefresh.WEEKLY, generatedAt = now - 6 * day)
        generator(4, GeneratorRefresh.WEEKLY, generatedAt = now - 7 * day)
        (1L..4L).forEach { withQueue(it) }

        startUpSettled()

        assertEquals(listOf("q2", "q4"), written.map { it.first })
    }

    @Test
    fun whenIAskNeverRunsAtStartUp() {
        generator(1, GeneratorRefresh.ASK)
        withQueue(1)

        startUpSettled()

        assertEquals(0, songAsks)
    }

    @Test
    fun regenerateOnTheCurrentQueueStartsItAfterReplace() {
        generator(1)
        currentId = withQueue(1).id

        runner.run(1, Trigger.REGENERATE, confirmed = true)

        assertEquals(1, written.size)
        assertEquals(listOf("q1"), started)
    }

    @Test
    fun regenerateElsewhereNeverStarts() {
        generator(1)
        withQueue(1)
        currentId = "other"

        runner.run(1, Trigger.REGENERATE)

        assertEquals(1, written.size)
        assertTrue(started.isEmpty())
    }

    @Test
    fun anUnconfirmedRunOnAQueueThatBecameCurrentIsDropped() {
        generator(1)
        val queue = withQueue(1)
        duringGeneration = { currentId = queue.id }

        runner.run(1, Trigger.REGENERATE)

        assertTrue(written.isEmpty())
        assertEquals(listOf(Notice.QUEUE_BUSY), notices)
    }

    @Test
    fun aConfirmedReplaceDoesntStartIfSomethingElseStarted() {
        generator(1)
        currentId = withQueue(1).id
        duringGeneration = { lastStarted = now + 1 }

        runner.run(1, Trigger.SAVED_EDIT, confirmed = true)

        assertEquals(1, written.size)
        assertTrue(started.isEmpty())
    }

    @Test
    fun savingANewGeneratorStartsIt() {
        generator(1)

        runner.run(1, Trigger.SAVED_NEW)

        assertEquals(listOf("q1"), started)
    }

    @Test
    fun waitingForTheLibraryRunsLaterWithoutStarting() {
        generator(1)
        ready = false

        runner.playOrGenerate(1, false)
        assertTrue(rows[1]!!.waiting)
        assertEquals(listOf(Notice.WAITING), notices)
        assertEquals(0, songAsks)

        ready = true
        runner.libraryReady()

        assertEquals(1, written.size)
        assertTrue(started.isEmpty())
        assertFalse(rows[1]!!.waiting)
    }

    @Test
    fun startUpWithTheLibraryNotReadySaysNothing() {
        generator(1)
        withQueue(1)
        ready = false

        startUpSettled()

        assertTrue(notices.isEmpty())
        assertTrue(rows[1]!!.waiting)
    }

    @Test
    fun aGenerationWithNoSongsKeepsTheQueueAndSaysSo() {
        generator(1)
        withQueue(1)
        result = emptyList()

        runner.run(1, Trigger.REGENERATE)

        assertTrue(written.isEmpty())
        assertEquals(listOf(Notice.NO_SONGS), notices)
        assertEquals("q1", queueOf[1]!!.id)
        assertEquals(0L, rows[1]!!.generatedAt)
    }

    @Test
    fun aDatabaseErrorChangesNothingAndSaysSo() {
        // DATA-6: a tap that read nothing tells the user
        generator(1)
        result = null

        runner.run(1, Trigger.PLAY)

        assertTrue(written.isEmpty())
        assertEquals(listOf(Notice.READ_FAILED), notices)
    }

    @Test
    fun aDatabaseErrorAtStartUpSaysNothing() {
        generator(1)
        result = null

        runner.run(1, Trigger.START_UP)

        assertTrue(written.isEmpty())
        assertTrue(notices.isEmpty())
    }

    @Test
    fun aReadDroppedByAnAccountChangeSaysNothing() {
        generator(1)
        result = null
        duringGeneration = { login = "s1/u2" }

        runner.run(1, Trigger.PLAY)

        assertTrue(written.isEmpty())
        assertTrue(notices.isEmpty())
    }

    @Test
    fun aResultForADeletedGeneratorIsDropped() {
        generator(1)
        duringGeneration = { rows.remove(1L) }

        runner.run(1, Trigger.PLAY)

        assertTrue(written.isEmpty())
        assertNull(queueOf[1])
    }

    @Test
    fun aResultForAnotherLoginIsDropped() {
        generator(1)
        duringGeneration = { login = "s2/u9" }

        runner.run(1, Trigger.PLAY)

        assertTrue(written.isEmpty())
        assertTrue(started.isEmpty())
    }

    @Test
    fun aGeneratorOfAnotherLoginIsNotRun() {
        runner.run(42, Trigger.PLAY)

        assertEquals(0, songAsks)
    }

    @Test
    fun aPlayThatWaitedInLineDoesntStartOverWhatWasStartedMeanwhile() {
        generator(1)
        runner.later { it.playOrGenerate(1, false) }
        // The user starts an album while the tap waits behind other generations
        lastStarted = now + 1
        now += 5

        jobs.removeFirst().run()

        assertEquals(1, written.size)
        assertTrue(started.isEmpty())
    }

    @Test
    fun aPlayThatWaitedInLineStillStartsWhenNothingElseStarted() {
        generator(1)
        runner.later { it.playOrGenerate(1, false) }
        now += 5

        jobs.removeFirst().run()

        assertEquals(listOf("q1"), started)
    }

    @Test
    fun deletingAGeneratorTakesTheQueueAGenerationMadeMeanwhile() {
        generator(1)
        runner.later { it.playOrGenerate(1, false) }
        var queueToDelete: String? = "none"
        // Asked while the first generation was still in line: it runs after it
        runner.later { queueToDelete = it.delete(1)?.id }

        jobs.removeFirst().run()
        jobs.removeFirst().run()

        assertNull(rows[1])
        assertEquals("q1", queueToDelete)
    }

    @Test
    fun deletingAGeneratorWithoutAQueueTakesNothing() {
        generator(1)

        assertNull(runner.delete(1))
        assertNull(rows[1])
    }
}
