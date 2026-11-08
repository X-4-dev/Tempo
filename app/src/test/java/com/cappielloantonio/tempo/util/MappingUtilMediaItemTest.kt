package com.cappielloantonio.tempo.util

import android.content.Context
import android.net.Uri
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.model.Chronology
import com.cappielloantonio.tempo.model.Download
import com.cappielloantonio.tempo.service.DownloaderManager
import com.cappielloantonio.tempo.subsonic.Subsonic
import com.cappielloantonio.tempo.subsonic.SubsonicPreferences
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.InMemoryDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyString
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import java.util.Date

/**
 * Songs and downloads handed to the player (Robolectric, with the app's real
 * database in memory): where each plays from, and the extras the player screens, track info,
 * Android Auto and the play history read back. The URLs' own format is MusicUtil's (its tests).
 */
@RunWith(AndroidJUnit4::class)
class MappingUtilMediaItemTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var app: MockedStatic<App>
    private lateinit var downloads: MockedStatic<DownloadUtil>
    private lateinit var store: FakePreferences
    private lateinit var database: InMemoryDatabase
    private val downloaded = mutableSetOf<String>()

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
        // The server picks the stream format, so stream addresses carry no bitrate or format
        store.edit().putBoolean("audio_transcode_priority", true).apply()
        val subsonic = Subsonic(SubsonicPreferences().apply {
            serverUrl = "https://music.example"
            username = "anna"
            setAuthentication("sesame", null, null)
        })
        app.`when`<Subsonic> { App.getSubsonicClientInstance(anyBoolean()) }.thenReturn(subsonic)
        app.`when`<Context> { App.getContext() }.thenReturn(ApplicationProvider.getApplicationContext())

        val tracker = mock(DownloaderManager::class.java)
        `when`(tracker.isDownloaded(anyString())).thenAnswer { it.getArgument<String>(0) in downloaded }
        downloads = mockStatic(DownloadUtil::class.java)
        downloads.`when`<DownloaderManager> { DownloadUtil.getDownloadTracker(any()) }.thenReturn(tracker)

        database = InMemoryDatabase()
        forgetDownloadMemo()
    }

    @After
    fun tearDown() {
        database.close()
        downloads.close()
        app.close()
    }

    // MappingUtil keeps the download table's addresses for a second; each test starts without them
    private fun forgetDownloadMemo() {
        com.cappielloantonio.tempo.repository.DownloadIndex.resetForTesting()
    }

    private fun song(id: String) = Child(id).apply {
        title = "So What"
        album = "Kind of Blue"
        artist = "Miles Davis"
        artistId = "ar-1"
        albumId = "al-1"
        parentId = "dir-1"
        coverArtId = "al-1"
        track = 1
        discNumber = 1
        year = 1959
        duration = 562
        bitrate = 320
        samplingRate = 44_100
        bitDepth = 16
        suffix = "flac"
        contentType = "audio/flac"
        genre = "Jazz"
        size = 45_000_000L
        userRating = 4
        playCount = 12L
        created = Date(1_600_000_000_000L)
        starred = Date(1_700_000_000_000L)
    }

    private fun downloadRow(id: String, file: String?) =
        database.db.downloadDao().insert(Download(id).apply { downloadState = 1; downloadUri = file })

    private fun MediaItem.extras() = mediaMetadata.extras!!

    // ---- The session's cover ---------------------------------------------------------------------

    private fun sessionCoverSize(setting: String?): String? {
        if (setting != null) store.edit().putString("image_size", setting).apply()
        return MappingUtil.mapMediaItem(song("s1")).mediaMetadata.artworkUri!!.getQueryParameter("size")
    }

    // v1 review NET-1: the session hands every item's artwork address to any app that connects
    @Test
    fun theSessionsCoverAddressCarriesNoCredentials() {
        val artwork = MappingUtil.mapMediaItem(song("s1")).mediaMetadata.artworkUri!!

        assertEquals("tempo", artwork.scheme)
        for (credential in listOf("u", "t", "s", "p")) assertNull(credential, artwork.getQueryParameter(credential))
        // As the session's bitmap loader opens it: the server's cover, with the credentials
        val opened = CoverUri.resolve(artwork)
        assertEquals("/rest/getCoverArt", opened.path)
        assertEquals("al-1", opened.getQueryParameter("id"))
        assertEquals("600", opened.getQueryParameter("size"))
        assertNotNull(opened.getQueryParameter("t"))
    }

    @Test
    fun theBitmapLoadersReadsOpenTheServersCover() {
        // What MediaService's bitmap loader is built on: the read below it gets the real address
        val opened = mutableListOf<Uri>()
        val upstream = androidx.media3.datasource.DataSource.Factory {
            object : androidx.media3.datasource.BaseDataSource(true) {
                override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long { opened += dataSpec.uri; return 0 }
                override fun read(buffer: ByteArray, offset: Int, length: Int) = androidx.media3.common.C.RESULT_END_OF_INPUT
                override fun getUri(): Uri? = opened.lastOrNull()
                override fun close() {}
            }
        }
        val artwork = MappingUtil.mapMediaItem(song("s1")).mediaMetadata.artworkUri!!

        CoverUri.resolving(upstream).createDataSource().open(androidx.media3.datasource.DataSpec(artwork))
        CoverUri.resolving(upstream).createDataSource().open(androidx.media3.datasource.DataSpec(Uri.parse("https://elsewhere.example/a.jpg")))

        assertEquals("/rest/getCoverArt", opened[0].path)
        assertEquals("al-1", opened[0].getQueryParameter("id"))
        assertEquals(Uri.parse("https://elsewhere.example/a.jpg"), opened[1])
    }

    @Test
    fun aSongWithoutACoverHasNoArtworkAddress() {
        assertNull(MappingUtil.mapMediaItem(song("s1").apply { coverArtId = null }).mediaMetadata.artworkUri)
    }

    /** "High" (the default) asked the notification for the original cover, often megabytes a song. */
    @Test
    fun theSessionsCoverIsAskedForAtMost600Wide() {
        assertEquals("600", sessionCoverSize(null))
        assertEquals("600", sessionCoverSize("-1"))
        assertEquals("600", sessionCoverSize("1024"))
    }

    @Test
    fun aSmallerArtworkSettingIsKept() {
        assertEquals("500", sessionCoverSize("500"))
        assertEquals("300", sessionCoverSize("300"))
    }

    // ---- Where a song plays from ---------------------------------------------------------------

    // Where the player reads a mapped song from, as it resolves its address when the stream opens (PB-4)
    private fun playedFrom(item: MediaItem): Uri = SongUri.resolve(ApplicationProvider.getApplicationContext(), item.localConfiguration!!.uri)

    @Test
    fun aMappedSongCarriesItsOwnAddressNotAUrl() {
        val item = MappingUtil.mapMediaItem(song("s1"))

        assertEquals(Uri.parse("tempo://song/s1"), item.localConfiguration!!.uri)
        assertEquals(item.localConfiguration!!.uri, item.requestMetadata.mediaUri)
        assertEquals("tempo://song/s1", item.extras().getString("uri"))
        assertNull(item.requestMetadata.extras)
    }

    @Test
    fun aSongThatIsntDownloadedStreamsFromTheServer() {
        val item = MappingUtil.mapMediaItem(song("s1"))

        val uri = playedFrom(item)
        assertEquals("music.example", uri.host)
        assertEquals("/rest/stream", uri.path)
        assertEquals("s1", uri.getQueryParameter("id"))
    }

    @Test
    fun aDownloadedSongPlaysFromItsFile() {
        downloaded += "s1"
        downloadRow("s1", "content://media/external/audio/7")

        assertEquals(Uri.parse("content://media/external/audio/7"), playedFrom(MappingUtil.mapMediaItem(song("s1"))))
    }

    @Test
    fun aDownloadWithoutAFileComesFromTheServersDownload() {
        downloaded += "s1"
        downloadRow("s1", "")

        val uri = playedFrom(MappingUtil.mapMediaItem(song("s1")))
        assertEquals("/rest/download", uri.path)
        assertEquals("s1", uri.getQueryParameter("id"))
    }

    // Reads through SongUri.resolving, recording the address each one opened
    @androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
    private fun resolvingReads(): Pair<androidx.media3.datasource.DataSource.Factory, List<Uri>> {
        val opened = mutableListOf<Uri>()
        val upstream = androidx.media3.datasource.DataSource.Factory {
            object : androidx.media3.datasource.DataSource {
                private var uri: Uri? = null
                override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {}
                override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long {
                    uri = dataSpec.uri
                    opened += dataSpec.uri
                    return 0
                }
                override fun read(buffer: ByteArray, offset: Int, length: Int) = androidx.media3.common.C.RESULT_END_OF_INPUT
                override fun getUri() = uri
                override fun close() {}
            }
        }
        return SongUri.resolving(ApplicationProvider.getApplicationContext(), upstream) to opened
    }

    @androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
    private fun androidx.media3.datasource.DataSource.Factory.openAt(uri: String, position: Long = 0) {
        createDataSource().open(androidx.media3.datasource.DataSpec.Builder().setUri(Uri.parse(uri)).setPosition(position).build())
    }

    @Test
    fun theReadOpensTheResolvedAddressAndLeavesOthersAlone() {
        val (factory, opened) = resolvingReads()

        factory.openAt("tempo://song/s1")
        factory.openAt("https://radio.example/live")

        assertEquals("/rest/stream", opened[0].path)
        assertEquals("s1", opened[0].getQueryParameter("id"))
        assertEquals(Uri.parse("https://radio.example/live"), opened[1])
    }

    @Test
    fun aSeekKeepsWhatTheSongStartedWithAndANewStartChoosesAgain() {
        // A seek re-opens part-way: the bytes have to be the ones the song started with
        val (factory, opened) = resolvingReads()
        factory.openAt("tempo://song/s1")

        downloaded += "s1"
        downloadRow("s1", "content://media/external/audio/5")
        factory.openAt("tempo://song/s1", position = 500_000)
        factory.openAt("tempo://song/s1")

        assertEquals("/rest/stream", opened[1].path)
        assertEquals(Uri.parse("content://media/external/audio/5"), opened[2])
    }

    @Test
    fun aSongDownloadedAfterItWasQueuedPlaysFromItsFile() {
        // PB-4: the choice is made when the stream opens, not when the queue was mapped
        val item = MappingUtil.mapMediaItem(song("s1"))
        downloaded += "s1"
        downloadRow("s1", "content://media/external/audio/9")

        assertEquals(Uri.parse("content://media/external/audio/9"), playedFrom(item))
    }

    @Test
    fun aDownloadAddedAfterTheDownloadsWereReadIsFound() {
        downloaded += setOf("s1", "s2")
        downloadRow("s1", "content://media/external/audio/1")
        MappingUtil.mapMediaItem(song("s1"))

        // The downloads are in memory by now (DownloadIndex); a new one reaches them as it is stored
        com.cappielloantonio.tempo.repository.DownloadRepository().insert(Download("s2").apply { downloadState = 1; downloadUri = "content://media/external/audio/2" })
        assertEquals(Uri.parse("content://media/external/audio/2"), playedFrom(MappingUtil.mapMediaItem(song("s2"))))
    }

    @Test
    fun aQueueOfDownloadedSongsPlaysEachFromItsOwnFile() {
        downloaded += setOf("s1", "s2", "s3")
        listOf("s1", "s2", "s3").forEachIndexed { i, id -> downloadRow(id, "content://media/external/audio/$i") }

        val items = MappingUtil.mapMediaItems(listOf(song("s1"), song("s2"), song("s3")))

        assertEquals(listOf("content://media/external/audio/0", "content://media/external/audio/1", "content://media/external/audio/2"),
            items.map { playedFrom(it).toString() })
    }

    // ---- What the player and screens read ------------------------------------------------------

    @Test
    fun theSongsDetailsAreInTheMetadataAndExtras() {
        val item = MappingUtil.mapMediaItem(song("s1"))

        assertEquals("s1", item.mediaId)
        assertEquals(MimeTypes.BASE_TYPE_AUDIO, item.localConfiguration!!.mimeType)
        with(item.mediaMetadata) {
            assertEquals("So What", title.toString())
            assertEquals("Miles Davis", artist.toString())
            assertEquals("Kind of Blue", albumTitle.toString())
            assertEquals(1, trackNumber)
            assertEquals(1959, releaseYear)
            assertEquals(Uri.parse("tempo://cover/al-1?size=600&square=true"), artworkUri)
        }
        with(item.extras()) {
            assertEquals("music", getString("type"))
            assertEquals("al-1", getString("albumId"))
            assertEquals("ar-1", getString("artistId"))
            assertEquals(44_100, getInt("samplingRate"))
            assertEquals(16, getInt("bitDepth"))
            assertEquals("flac", getString("suffix"))
            assertEquals(1_700_000_000_000L, getLong("starred"))
            assertEquals(4, getInt("userRating"))
        }
    }

    @Test
    fun missingDetailsAreZeroNotACrash() {
        val bare = Child("s1")

        val extras = MappingUtil.mapMediaItem(bare).extras()

        assertEquals(0, extras.getInt("track"))
        assertEquals(0, extras.getInt("duration"))
        assertEquals(0L, extras.getLong("created"))
        assertEquals(0L, extras.getLong("starred"))
        assertNull(extras.getString("title"))
    }

    @Test
    fun aSongThatCantBeMappedIsSkippedAndTheRestKept() {
        // Restoring a saved queue: one bad row used to crash the app on launch
        val items = MappingUtil.mapMediaItems(listOf(song("s1"), null, song("s3")))

        assertEquals(listOf("s1", "s3"), items.map { it.mediaId })
    }

    @Test
    fun thePlayHistoryKeepsARatingNewerThanThePlayingSong() {
        store.edit().putString("server_id", "srv-1").apply()
        RatingRegistry.set("s1", 4)

        val history = try {
            Chronology(MappingUtil.mapMediaItem(song("s1")))
        } finally {
            RatingRegistry.clear()
        }

        assertEquals(4, history.userRating)
    }

    @Test
    fun thePlayHistoryReadsTheSongBackFromTheExtras() {
        store.edit().putString("server_id", "srv-1").apply()

        val history = Chronology(MappingUtil.mapMediaItem(song("s1")))

        assertEquals("s1", history.id)
        assertEquals("So What", history.title)
        assertEquals("Miles Davis", history.artist)
        assertEquals("al-1", history.albumId)
        assertEquals(562, history.duration)
        assertEquals(44_100, history.samplingRate)
        assertEquals("srv-1", history.server)
    }

    @Test
    fun thePlayHistoryKeepsAnUnknownSampleRateUnknown() {
        val history = Chronology(MappingUtil.mapMediaItem(Child("s1")))

        assertNull("not 0 Hz", history.samplingRate)
        assertNull("not 0 bits", history.bitDepth)
    }

    @Test
    fun thePlayHistoryKeepsAnUnstarredUnratedSongThatWay() {
        val history = Chronology(MappingUtil.mapMediaItem(Child("s1")))

        assertNull("not starred on 1 January 1970", history.starred)
        assertNull("not rated 0", history.userRating)
    }

    @Test
    fun thePlayHistoryKeepsTheStarAndRating() {
        val starred = Child("s1").apply { this.starred = Date(1_700_000_000_000); userRating = 4 }

        val history = Chronology(MappingUtil.mapMediaItem(starred))

        assertEquals(Date(1_700_000_000_000), history.starred)
        assertEquals(4, history.userRating)
    }

    // ---- Downloads list ------------------------------------------------------------------------

    @Test
    fun theDownloadsListPlaysTheFile() {
        downloadRow("s1", "content://media/external/audio/7")

        val item = MappingUtil.mapDownload(song("s1"))

        assertEquals(Uri.parse("content://media/external/audio/7"), item.localConfiguration!!.uri)
        assertEquals("So What", item.mediaMetadata.title.toString())
    }

    @Test
    fun withTranscodedDownloadsTheDownloadsListStreamsTheTranscode() {
        store.edit().putBoolean("audio_transcode_download", true).apply()
        downloadRow("s1", "content://media/external/audio/7")

        val uri = MappingUtil.mapDownload(song("s1")).localConfiguration!!.uri

        assertEquals("/rest/stream", uri.path)
        assertEquals("s1", uri.getQueryParameter("id"))
    }
}
