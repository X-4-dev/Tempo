package com.cappielloantonio.tempo.util

import android.os.Bundle
import android.os.Parcel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.model.Chronology
import com.cappielloantonio.tempo.model.Download
import com.cappielloantonio.tempo.subsonic.models.Child
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Date

/**
 * v1 review DATA-3: Parcelize writes only the primary-constructor properties of the class it is on.
 * A Download or Chronology row (handed to the song sheet from Downloads and Home's Top songs) parcels
 * its id alone, so after process death the sheet showed a song with no title or artist.
 */
@RunWith(AndroidJUnit4::class)
class EntityParcelTest {
    private fun song() = Child("s1", title = "So What", artist = "Miles Davis", album = "Kind of Blue", duration = 562, starred = Date(1_000))

    /** Through a Parcel, as a Bundle is written when the process is killed. */
    private fun restored(bundle: Bundle): Bundle {
        val parcel = Parcel.obtain()
        try {
            bundle.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            return Bundle.CREATOR.createFromParcel(parcel).apply { classLoader = Child::class.java.classLoader }
        } finally {
            parcel.recycle()
        }
    }

    @Suppress("DEPRECATION")
    private fun Bundle.song(): Child = getParcelable(Constants.TRACK_OBJECT)!!

    @Test
    fun aDownloadRowParcelsItsIdAloneSoTheGuardCatchesIt() {
        val parcel = Parcel.obtain()
        val back = try {
            parcel.writeParcelable(Download(song()), 0)
            parcel.setDataPosition(0)
            @Suppress("DEPRECATION")
            parcel.readParcelable<Child>(Child::class.java.classLoader)!!
        } finally {
            parcel.recycle()
        }

        assertEquals(Download::class.java, back.javaClass)
        assertEquals("s1", back.id)
        assertEquals(null, back.title)
        assertTrue(UIUtil.hasLostArguments(Bundle().apply { putParcelable(Constants.TRACK_OBJECT, back) }))
    }

    @Test
    fun aRowCopiedForTheBundleSurvivesWhole() {
        for (row in listOf<Child>(Download(song()), Chronology("s1").apply { title = "So What"; artist = "Miles Davis"; album = "Kind of Blue"; duration = 562; starred = Date(1_000) })) {
            val kept = restored(Bundle().apply { putParcelable(Constants.TRACK_OBJECT, row.forBundle()) }).song()

            assertEquals(Child::class.java, kept.javaClass)
            assertEquals("So What", kept.title)
            assertEquals("Miles Davis", kept.artist)
            assertEquals("Kind of Blue", kept.album)
            assertEquals(562, kept.duration)
            assertEquals(Date(1_000), kept.starred)
            assertFalse(UIUtil.hasLostArguments(Bundle().apply { putParcelable(Constants.TRACK_OBJECT, kept) }))
        }
    }

    @Test
    fun aPlainSongIsItsOwnCopyAndKeepsItsFields() {
        val song = song()
        assertSame(song, song.forBundle())
        assertEquals("So What", restored(Bundle().apply { putParcelable(Constants.TRACK_OBJECT, song) }).song().title)
    }
}
