package com.cappielloantonio.tempo.service

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadCursor
import androidx.media3.exoplayer.offline.DownloadIndex
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.testing.AppRule
import com.cappielloantonio.tempo.testing.FakeDatabase
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

/**
 * What the download tracker reports as downloaded (code health PB-10): the downloads Media3 knows
 * of, kept in one map shared by every manager and read from several threads.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(markerClass = [UnstableApi::class])
class DownloaderManagerTest {
    @get:Rule
    val app = AppRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: FakeDatabase

    @Before
    fun setUp() {
        database = FakeDatabase()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun download(id: String, state: Int = Download.STATE_COMPLETED) =
        Download(DownloadRequest.Builder(id, Uri.parse("https://music.example/rest/download?id=$id")).build(), state, 0, 0, 100, 0,
            if (state == Download.STATE_FAILED) Download.FAILURE_REASON_UNKNOWN else Download.FAILURE_REASON_NONE)

    /** A manager whose Media3 index holds [stored]. */
    private fun manager(vararg stored: Download): DownloaderManager {
        val rows = stored.toList()
        val cursor = object : DownloadCursor {
            private var position = -1
            override fun getDownload() = rows[position]
            override fun getCount() = rows.size
            override fun getPosition() = position
            override fun moveToPosition(position: Int): Boolean {
                this.position = position
                return position in rows.indices
            }
            override fun isClosed() = false
            override fun close() {}
        }
        val index = mock(DownloadIndex::class.java)
        `when`(index.getDownloads()).thenReturn(cursor)
        val downloadManager = mock(DownloadManager::class.java)
        `when`(downloadManager.downloadIndex).thenReturn(index)
        return DownloaderManager(context, mock(DataSource.Factory::class.java), downloadManager)
    }

    @Test
    fun aSongWithoutAnIdOrUnknownIsNotDownloaded() {
        // HashMap answered null for a null key; the concurrent map would throw instead
        val tracker = manager()
        assertFalse(tracker.isDownloaded(null as String?))
        assertFalse(tracker.isDownloaded("unknown"))
    }

    @Test
    fun theDownloadsInMedia3sIndexAreDownloadedExceptFailedOnes() {
        val tracker = manager(download("s1"), download("s2", Download.STATE_FAILED))
        assertTrue(tracker.isDownloaded("s1"))
        assertFalse(tracker.isDownloaded("s2"))
    }

    @Test
    fun afterARestartOnlyFinishedDownloadsCountAsDownloaded() {
        // v1 review PB-3: every unfinished entry in Media3's index counted after a restart, so
        // offline the half-downloaded songs stayed on the player and their streams were retried
        val tracker = manager(
            download("done"), download("queued", Download.STATE_QUEUED),
            download("running", Download.STATE_DOWNLOADING), download("stopped", Download.STATE_STOPPED),
            download("removing", Download.STATE_REMOVING), download("restarting", Download.STATE_RESTARTING),
        )

        assertTrue(tracker.isDownloaded("done"))
        for (id in listOf("queued", "running", "stopped", "removing", "restarting")) {
            assertFalse(id, tracker.isDownloaded(id))
        }
    }

    @Test
    fun anUnfinishedDownloadStillCountsAsAskedForSoTheStarredSyncDoesNotQueueItAgain() {
        val tracker = manager(
            download("done"), download("queued", Download.STATE_QUEUED),
            download("running", Download.STATE_DOWNLOADING), download("failed", Download.STATE_FAILED),
            download("removing", Download.STATE_REMOVING),
        )

        assertTrue(tracker.isDownloadedOrPending("done"))
        assertTrue(tracker.isDownloadedOrPending("queued"))
        assertTrue(tracker.isDownloadedOrPending("running"))
        assertFalse(tracker.isDownloadedOrPending("failed"))
        assertFalse(tracker.isDownloadedOrPending("removing"))
        assertFalse(tracker.isDownloadedOrPending("unknown"))
        assertFalse(tracker.isDownloadedOrPending(null))
    }

    // The map was filled from the index once and then heard of finished downloads only: a song queued
    // in this session wasn't on its way, and the next starred sync queued it again
    @Test
    fun aSongQueuedInThisSessionIsOnItsWayAtOnceAndNotDownloadedYet() {
        val tracker = manager()
        val item = androidx.media3.common.MediaItem.Builder().setMediaId("new")
            .setUri("https://music.example/rest/stream?id=new")
            .setRequestMetadata(androidx.media3.common.MediaItem.RequestMetadata.Builder().setMediaUri(Uri.parse("https://music.example/rest/stream?id=new")).build())
            .build()

        tracker.download(item, com.cappielloantonio.tempo.model.Download(com.cappielloantonio.tempo.subsonic.models.Child(id = "new")))

        assertTrue(tracker.isDownloadedOrPending("new"))
        assertFalse(tracker.isDownloaded("new"))
    }

    @Test
    fun aDownloadThatFailsIsNoLongerOnItsWay() {
        val tracker = manager(download("s1", Download.STATE_QUEUED))

        DownloaderManager.noteState(download("s1", Download.STATE_DOWNLOADING))
        assertTrue(tracker.isDownloadedOrPending("s1"))
        DownloaderManager.noteState(download("s1", Download.STATE_FAILED))
        assertFalse(tracker.isDownloadedOrPending("s1"))
    }

    @Test
    fun removingAllForgetsEveryDownloadAtOnce() {
        // PB-3: removed songs stayed "downloaded" until each onDownloadRemoved arrived
        val tracker = manager(download("s1"), download("s2"))
        org.mockito.Mockito.mockStatic(androidx.media3.exoplayer.offline.DownloadService::class.java).use {
            tracker.removeAll()
        }

        assertFalse(tracker.isDownloaded("s1"))
        assertFalse(tracker.isDownloaded("s2"))
    }

    @Test
    fun removingAllLeavesTheStreamingCacheAlone() {
        // v1 review UTIL-1: the sweep after Remove all walked the whole volume, the streaming cache's
        // folder included (both on the phone by default), and deleted every cached song
        val volume = context.getExternalFilesDirs(null)[0]
        val streamed = java.io.File(volume, "streaming_cache/0.0.1.exo").apply { parentFile!!.mkdirs(); writeText("song") }
        try {
            val tracker = manager(download("s1"))
            org.mockito.Mockito.mockStatic(androidx.media3.exoplayer.offline.DownloadService::class.java).use { service ->
                tracker.removeAll()
                // Media3 removes the downloads' own content
                service.verify {
                    androidx.media3.exoplayer.offline.DownloadService.sendRemoveAllDownloads(
                        org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(DownloaderService::class.java),
                        org.mockito.ArgumentMatchers.eq(false))
                }
            }

            assertTrue(streamed.exists())
        } finally {
            streamed.parentFile!!.deleteRecursively()
        }
    }

    @Test
    fun aDownloadTheServiceFinishesShowsUntilTheServiceRemovesIt() {
        val tracker = manager()
        DownloaderManager.updateRequestDownload(download("s3"))
        assertTrue(tracker.isDownloaded("s3"))

        DownloaderManager.removeRequestDownload(download("s3"))
        assertFalse(tracker.isDownloaded("s3"))
    }

    @Test
    fun aNewManagerStartsFromTheIndexAlone() {
        manager(download("old"))
        val tracker = manager(download("new"))
        assertTrue(tracker.isDownloaded("new"))
        assertFalse(tracker.isDownloaded("old"))
    }

    // ---- By id, without mapping the songs (code health DATA-8, UI-3) ------------------------------

    @Test
    fun anyDownloadedIsAskedByIds() {
        val tracker = manager(download("s1"), download("s2", Download.STATE_FAILED))

        assertTrue(tracker.isAnyDownloaded(listOf("x", "s1")))
        assertFalse(tracker.isAnyDownloaded(listOf("x", "s2")))
        assertFalse(tracker.isAnyDownloaded(emptyList()))
    }

    @Test
    fun removingByIdTellsTheServiceAndForgetsEachDownload() {
        val tracker = manager(download("s1"), download("s2"), download("s3"))

        org.mockito.Mockito.mockStatic(androidx.media3.exoplayer.offline.DownloadService::class.java).use { service ->
            tracker.remove(listOf("s1", "s3"))

            for (id in listOf("s1", "s3")) {
                service.verify {
                    androidx.media3.exoplayer.offline.DownloadService.sendRemoveDownload(
                        org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(DownloaderService::class.java),
                        org.mockito.ArgumentMatchers.eq(id), org.mockito.ArgumentMatchers.eq(false))
                }
            }
        }
        assertFalse(tracker.isDownloaded("s1"))
        assertTrue(tracker.isDownloaded("s2"))
        assertFalse(tracker.isDownloaded("s3"))
        val rows = database.dao(com.cappielloantonio.tempo.database.dao.DownloadDao::class.java)
        org.mockito.Mockito.verify(rows).delete("s1")
        org.mockito.Mockito.verify(rows).delete("s3")
    }
}
