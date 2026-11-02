package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.database.dao.DownloadDao
import com.cappielloantonio.tempo.model.Download
import com.cappielloantonio.tempo.testing.FakeDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

/** The download table in memory (code health DATA-8): read once, kept current by the writes. */
class DownloadIndexTest {
    private lateinit var database: FakeDatabase
    private lateinit var dao: DownloadDao

    @Before
    fun setUp() {
        database = FakeDatabase()
        dao = database.dao(DownloadDao::class.java)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun row(id: String, file: String?, state: Int = 1) = Download(id).apply { downloadUri = file; downloadState = state }

    @Test
    fun theTableIsReadOnceForEveryLookup() {
        `when`(dao.every).thenReturn(listOf(row("a", "content://a"), row("b", "")))

        assertEquals("content://a", DownloadIndex.uri("a"))
        assertNull("no file recorded", DownloadIndex.uri("b"))
        assertNull(DownloadIndex.uri("c"))
        verify(dao, times(1)).every
    }

    @Test
    fun writesReachTheLookupsAsTheyAreAskedFor() {
        `when`(dao.every).thenReturn(listOf(row("a", "content://a")))
        val repository = DownloadRepository()

        repository.insert(row("b", "content://b", state = 0))
        assertEquals(listOf("a"), DownloadIndex.finishedIds())
        repository.update("b")
        assertEquals(setOf("a", "b"), DownloadIndex.finishedIds().toSet())
        repository.delete("a")
        assertNull(DownloadIndex.row("a"))
        repository.deleteAll()
        assertNull(DownloadIndex.row("b"))
    }

    // A change asked for before the first read must not be undone by it
    @Test
    fun theFirstReadDoesntPutBackARowRemovedBeforeIt() {
        `when`(dao.every).thenReturn(listOf(row("a", "content://a")))

        DownloadRepository().delete("a")

        assertNull(DownloadIndex.row("a"))
    }

    // Review of Phases 2-3: the first read, holding the row's old state, brought the download back unfinished
    @Test
    fun aDownloadThatFinishesBeforeTheFirstReadStaysFinished() {
        `when`(dao.every).thenReturn(listOf(row("a", "content://a", state = 0)))

        DownloadRepository().update("a")

        assertEquals(listOf("a"), DownloadIndex.finishedIds())
    }
}
