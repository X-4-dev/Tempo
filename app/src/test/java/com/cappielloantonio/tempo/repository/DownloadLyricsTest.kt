package com.cappielloantonio.tempo.repository

import android.net.Uri
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadCursor
import androidx.media3.exoplayer.offline.DownloadIndex
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.database.DatabaseWorker
import com.cappielloantonio.tempo.model.LyricsCache
import com.cappielloantonio.tempo.service.DownloaderManager
import com.cappielloantonio.tempo.subsonic.models.Line
import com.cappielloantonio.tempo.subsonic.models.Lyrics
import com.cappielloantonio.tempo.subsonic.models.LyricsList
import com.cappielloantonio.tempo.subsonic.models.StructuredLyrics
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.InMemoryDatabase
import com.cappielloantonio.tempo.testing.InMemoryDatabase.Companion.answer
import com.cappielloantonio.tempo.util.OfflineLyrics
import com.cappielloantonio.tempo.util.OpenSubsonicExtensionsUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`

/** A completed download saves its lyrics, so they show offline (spec §10). */
@RunWith(AndroidJUnit4::class)
class DownloadLyricsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var database: InMemoryDatabase
    private lateinit var server: FakeSubsonic
    private var extensions: MockedStatic<OpenSubsonicExtensionsUtil>? = null

    @Before
    fun setUp() {
        database = InMemoryDatabase()
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)

        // DownloaderManager's static downloads map exists only once a manager has been built
        val cursor = mock(DownloadCursor::class.java)
        `when`(cursor.moveToNext()).thenReturn(false)
        val index = mock(DownloadIndex::class.java)
        `when`(index.getDownloads()).thenReturn(cursor)
        val manager = mock(DownloadManager::class.java)
        `when`(manager.downloadIndex).thenReturn(index)
        DownloaderManager(ApplicationProvider.getApplicationContext(), mock(DataSource.Factory::class.java), manager)
    }

    @After
    fun tearDown() {
        extensions?.close()
        server.close()
        database.close()
    }

    private fun withExtension() {
        extensions = mockStatic(OpenSubsonicExtensionsUtil::class.java).also {
            it.`when`<Boolean> { OpenSubsonicExtensionsUtil.isSongLyricsExtensionAvailable() }.thenReturn(true)
        }
    }

    private fun saved(id: String): LyricsCache? {
        DatabaseWorker.read({ null }, null)
        return database.db.lyricsDao().getOne(id)
    }

    private fun twoLines() = LyricsList().apply {
        structuredLyrics = listOf(StructuredLyrics().apply {
            synced = true
            line = listOf(
                Line().apply { start = 0; value = "first" },
                Line().apply { start = 2_000; value = "second" },
            )
        })
    }

    private fun mediaDownload(id: String) =
        Download(DownloadRequest.Builder(id, Uri.parse("https://music.example/$id")).build(), Download.STATE_COMPLETED, 0, 0, 0, 0, 0)

    private fun downloadRow(id: String) = com.cappielloantonio.tempo.model.Download(id).apply {
        title = "Song"
        artist = "Band"
    }

    @Test
    fun aCompletedDownloadSavesItsStructuredLyrics() {
        withExtension()
        DownloadLyrics.save("s1", "Band", "Song")

        val call = server.only("getLyricsBySongId")
        assertEquals("s1", call.arg<String>(0))
        call.reply { it.lyricsList = twoLines() }

        val row = saved("s1")!!
        assertNotNull(row.structuredLyrics)
        assertNull(row.lyrics)
        assertEquals(2, OfflineLyrics.fromCache(row)!!.lyricsList!!.structuredLyrics!![0].line!!.size)
    }

    @Test
    fun withoutTheExtensionThePlainLyricsAreSaved() {
        DownloadLyrics.save("s1", "Band", "Song")

        val call = server.only("getLyrics")
        assertEquals("Band", call.arg<String>(0))
        assertEquals("Song", call.arg<String>(1))
        call.reply { it.lyrics = Lyrics().apply { value = "la la" } }

        assertEquals("la la", saved("s1")!!.lyrics)
        assertEquals(0, server.count("getLyricsBySongId"))
    }

    @Test
    fun aSongWithoutLyricsSavesNothing() {
        withExtension()
        DownloadLyrics.save("s1", "Band", "Song")

        server.only("getLyricsBySongId").reply { it.lyricsList = LyricsList() }

        assertNull(saved("s1"))
    }

    @Test
    fun aFailedRequestSavesNothingAndDoesNotThrow() {
        DownloadLyrics.save("s1", "Band", "Song")
        DownloadLyrics.save("s2", "Band", "Other")

        server.calls("getLyrics")[0].fail()
        server.calls("getLyrics")[1].httpError(500)

        assertNull(saved("s1"))
        assertNull(saved("s2"))
    }

    @Test
    fun theRequestGoesThroughTheBackgroundLane() {
        withExtension()
        DownloadLyrics.save("s1", "Band", "Song")

        assertTrue(server.only("getLyricsBySongId").isSentInBackground())
    }

    @Test
    fun savedLyricsAreThereOffline() {
        DownloadLyrics.save("s1", "Band", "Song")
        server.only("getLyrics").reply { it.lyrics = Lyrics().apply { value = "la la" } }
        DatabaseWorker.read({ null }, null)

        val cached = OfflineLyrics.fromCache(LyricsRepository().observeLyrics("s1").answer())

        assertEquals("la la", cached!!.lyrics)
    }

    @Test
    fun deletingTheDownloadKeepsItsLyrics() {
        DownloadRepository().insert(downloadRow("s1"))
        DownloadLyrics.save("s1", "Band", "Song")
        server.only("getLyrics").reply { it.lyrics = Lyrics().apply { value = "la la" } }
        assertNotNull(saved("s1"))

        DownloaderManager.removeRequestDownload(mediaDownload("s1"))

        assertNull(DownloadRepository().getDownload("s1"))
        assertEquals("la la", saved("s1")!!.lyrics)
    }

    @Test
    fun completingADownloadAsksForItsLyrics() {
        DownloadRepository().insert(downloadRow("s1"))

        DownloaderManager.updateRequestDownload(mediaDownload("s1"))

        val call = server.only("getLyrics")
        assertEquals("Band", call.arg<String>(0))
        assertEquals("Song", call.arg<String>(1))
    }
}
