package com.cappielloantonio.tempo.ui.dialog

import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.media3.common.MediaMetadata
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.model.Download
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.InMemoryDatabase
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.util.MappingUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Track info (Robolectric), fed by MappingUtil as the player is: the details of a FLAC, an MP3 and a
 * radio station (rows this server can't show: it has no FLAC files and no stations), the summary
 * of where the sound comes from, and the dialog surviving its activity being re-created.
 */
@RunWith(AndroidJUnit4::class)
class TrackInfoDialogTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screens: Screens
    private lateinit var database: InMemoryDatabase

    @Before
    fun setUp() {
        screens = Screens()
        database = InMemoryDatabase()
        com.cappielloantonio.tempo.repository.DownloadIndex.resetForTesting()
    }

    @After
    fun tearDown() {
        database.close()
        screens.close()
    }

    private fun flac() = Child("s1").apply {
        title = "So What"
        artist = "Miles Davis"
        album = "Kind of Blue"
        track = 1
        discNumber = 1
        year = 1959
        genre = "Jazz"
        duration = 562
        size = 67_000_000L
        suffix = "flac"
        contentType = "audio/flac"
        bitrate = 1411
        samplingRate = 44_100
        bitDepth = 16
        path = "Miles Davis/Kind of Blue/01 So What.flac"
    }

    private var shown: TrackInfoDialog? = null

    /** Opens track info for [metadata] in a fresh activity; returns a reader of its fields by id. */
    private fun open(metadata: MediaMetadata): (Int) -> String {
        val activity = screens.activity().get()
        val dialog = TrackInfoDialog.newInstance(metadata)
        dialog.show(activity.supportFragmentManager, "info")
        screens.idle()
        shown = dialog
        return { id -> dialog.requireDialog().findViewById<TextView>(id).text.toString() }
    }

    @Test
    fun aFlacShowsItsFormatBitDepthAndSampleRate() {
        val field = open(MappingUtil.mapMediaItem(flac()).mediaMetadata)

        assertEquals("So What", field(R.id.trak_title_info_text_view))
        assertEquals("Miles Davis", field(R.id.trak_artist_info_text_view))
        assertEquals("Kind of Blue", field(R.id.album_value_sector))
        assertEquals("1", field(R.id.track_number_value_sector))
        assertEquals("1959", field(R.id.year_value_sector))
        assertEquals("flac", field(R.id.suffix_value_sector))
        assertEquals("audio/flac", field(R.id.content_type_value_sector))
        assertEquals("1411 kbps", field(R.id.bitrate_value_sector))
        assertEquals("44100 Hz", field(R.id.sampling_rate_value_sector))
        assertEquals("16 bits", field(R.id.bit_depth_value_sector))
        assertEquals("9:22", field(R.id.duration_value_sector))
        assertEquals("Miles Davis/Kind of Blue/01 So What.flac", field(R.id.path_value_sector))
    }

    @Test
    fun anMp3WithoutABitDepthShowsAPlaceholderForIt() {
        val mp3 = flac().apply { suffix = "mp3"; contentType = "audio/mpeg"; bitrate = 320; bitDepth = 0 }

        val field = open(MappingUtil.mapMediaItem(mp3).mediaMetadata)

        assertEquals("320 kbps", field(R.id.bitrate_value_sector))
        assertEquals("--", field(R.id.bit_depth_value_sector))
    }

    @Test
    fun withTheServerDecidingTheSummarySaysSo() {
        screens.store.edit().putBoolean("audio_transcode_priority", true).apply()

        val field = open(MappingUtil.mapMediaItem(flac()).mediaMetadata)

        assertEquals(screens.context.getString(R.string.track_info_summary_server_prioritized), field(R.id.trak_transcoding_info_text_view))
    }

    @Test
    fun aSongDownloadedThroughTheServerSaysItsADownload() {
        // A download row without a file plays from the server's download address
        screens.downloaded += "s1"
        database.db.downloadDao().insert(Download("s1").apply { downloadState = 1; downloadUri = "" })

        val field = open(MappingUtil.mapMediaItem(flac()).mediaMetadata)

        assertEquals(screens.context.getString(R.string.track_info_summary_downloaded_file), field(R.id.trak_transcoding_info_text_view))
    }

    @Test
    fun aSongPlayingFromItsDownloadedFileSaysItsADownload() {
        screens.downloaded += "s1"
        database.db.downloadDao().insert(Download("s1").apply { downloadState = 1; downloadUri = "content://media/external/audio/7" })
        screens.store.edit().putBoolean("audio_transcode_priority", true).apply()

        val field = open(MappingUtil.mapMediaItem(flac()).mediaMetadata)

        assertEquals(screens.context.getString(R.string.track_info_summary_downloaded_file), field(R.id.trak_transcoding_info_text_view))
    }

    @Test
    fun theDialogComesBackWithItsSongAfterTheActivityIsRecreated() {
        // A theme change or rotation re-creates it from its arguments (it used to throw)
        val controller = screens.activity()
        TrackInfoDialog.newInstance(MappingUtil.mapMediaItem(flac()).mediaMetadata).show(controller.get().supportFragmentManager, "info")
        screens.idle()

        controller.recreate()
        screens.idle()

        val again = controller.get().supportFragmentManager.findFragmentByTag("info") as TrackInfoDialog
        assertEquals("So What", again.requireDialog().findViewById<TextView>(R.id.trak_title_info_text_view).text.toString())
    }

    @Test
    @org.robolectric.annotation.SQLiteMode(org.robolectric.annotation.SQLiteMode.Mode.NATIVE)
    fun theAudioMuseRowsComeFromTheLocalCopy() {
        // Spec 2026-11-22 §5.5: Genre song (collapsed), Genre album (the file's), moods, instruments, vocals, tempo
        val library = com.cappielloantonio.tempo.testing.InMemoryLibrary()
        try {
            library.seed {
                album(com.cappielloantonio.tempo.library.db.AlbumRow(id = "al", name = "Kind of Blue"))
                song(com.cappielloantonio.tempo.library.db.SongRow(id = "s1", albumId = "al", title = "So What"))
                soundGenres("s1", "Jazz", "Bebop")
                genreTree(Triple("Jazz", null, false), Triple("Bebop", "Jazz", false))
                soundSource()
                value("s1", com.cappielloantonio.tempo.library.db.SongValueRow.KIND_MOOD, "calm")
                value("s1", com.cappielloantonio.tempo.library.db.SongValueRow.KIND_INSTRUMENT, "trumpet")
                label(com.cappielloantonio.tempo.library.db.SongValueRow.KIND_INSTRUMENT, "Trumpet")
                value("s1", com.cappielloantonio.tempo.library.db.SongValueRow.KIND_VOCALS, "instrumental")
                facts("s1") { bpm = 136 }
            }

            val field = open(MappingUtil.mapMediaItem(flac()).mediaMetadata)
            library.idle()

            assertEquals("Jazz › Bebop", field(R.id.genre_song_value_sector))
            assertEquals("Jazz", field(R.id.genre_value_sector))
            assertEquals("Calm", field(R.id.moods_value_sector))
            assertEquals("Trumpet", field(R.id.instruments_value_sector))
            assertEquals("Instrumental", field(R.id.vocals_value_sector))
            assertEquals("136 BPM", field(R.id.tempo_value_sector))
        } finally {
            library.close()
        }
    }

    @Test
    fun aSongNotInTheLocalCopyShowsDashes() {
        val field = open(MappingUtil.mapMediaItem(flac()).mediaMetadata)

        for (id in listOf(R.id.genre_song_value_sector, R.id.moods_value_sector, R.id.instruments_value_sector, R.id.vocals_value_sector, R.id.tempo_value_sector)) {
            assertEquals("--", field(id))
        }
        assertEquals("Jazz", field(R.id.genre_value_sector))
    }
}
