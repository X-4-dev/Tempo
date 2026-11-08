package com.cappielloantonio.tempo.model

import android.os.Bundle
import android.os.Parcel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.UIUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.Date

/**
 * v1 review DATA-2: the queue, download and chronology rows keep their own columns ([SongColumns]),
 * not the server's model [Child]; [SongColumns.toChild] gives the song back. v1 review DATA-3: a row
 * parcelled for a song sheet kept its id alone; a song is now always a plain, final Child.
 */
@RunWith(AndroidJUnit4::class)
class SongColumnsTest {
    // Every field set to something other than its default
    private fun fullSong() = Child(
        "s1", "p1", true, "So What", "Kind of Blue", "Miles Davis", 1, 1959, "Jazz", "c1", 2_000L,
        "audio/mpeg", "mp3", "audio/ogg", "ogg", 562, 320, 44_100, 16, "a/b.mp3", true, 4, 3.5, 7L, 2,
        Date(1_000), Date(2_000), "al1", "ar1", "music", 9L, 300, 300,
    )

    // The instance fields (Java reflection: kotlin-reflect isn't a test dependency)
    private fun fields(type: Class<*>): List<Field> =
        type.declaredFields.filter { !Modifier.isStatic(it.modifiers) }.onEach { it.isAccessible = true }

    private val songFields = fields(Child::class.java)

    @Test
    fun theColumnsAreExactlyTheSongsFields() {
        assertEquals(songFields.map { it.name }.toSet(), fields(SongColumns::class.java).map { it.name }.toSet())
    }

    @Test
    fun aRowTakesEveryFieldAndGivesEveryOneBack() {
        val song = fullSong()
        for (row in listOf<SongColumns>(Queue(song), Download(song))) {
            val back = row.toChild()
            for (field in songFields) assertEquals("${row.javaClass.simpleName}.${field.name}", field.get(song), field.get(back))
        }
    }

    @Test
    fun aChronologyRowGivesEveryFieldBack() {
        val row = Chronology("s1")
        val song = fullSong()
        for (field in fields(SongColumns::class.java)) {
            if (field.name != "id") field.set(row, songFields.first { it.name == field.name }.get(song))
        }
        val back = row.toChild()
        for (field in songFields) assertEquals(field.name, field.get(song), field.get(back))
    }

    @Test
    fun aSongCantBeSubclassedSoItAlwaysParcelsWhole() {
        assertTrue(Modifier.isFinal(Child::class.java.modifiers))
    }

    @Test
    fun aRowsSongSurvivesABundleWhole() {
        val kept = restored(Bundle().apply { putParcelable(Constants.TRACK_OBJECT, Download(fullSong()).toChild()) })
        @Suppress("DEPRECATION")
        val song: Child = kept.getParcelable(Constants.TRACK_OBJECT)!!

        assertEquals("So What", song.title)
        assertEquals("Miles Davis", song.artist)
        assertEquals(562, song.duration)
        assertEquals(Date(2_000), song.starred)
        assertFalse(UIUtil.hasLostArguments(kept))
    }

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
}
