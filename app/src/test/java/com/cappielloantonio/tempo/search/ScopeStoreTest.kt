package com.cappielloantonio.tempo.search

import android.content.Context
import android.os.Bundle
import android.os.Parcel
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Long scope lists wait in a file, so saved state stays small (code review 2026-10-29). */
@RunWith(AndroidJUnit4::class)
class ScopeStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun ids(count: Int) = List(count) { "song-id-number-$it" }

    private fun savedSize(scope: SearchScope?): Int {
        val parcel = Parcel.obtain()
        try {
            Bundle().apply { putSerializable("scope", scope) }.writeToParcel(parcel, 0)
            return parcel.dataSize()
        } finally {
            parcel.recycle()
        }
    }

    @Test
    fun aShortListStaysInTheScope() {
        val scope = SearchScope.songs("Playlist", ids(ScopeStore.INLINE))
        assertSame(scope, ScopeStore.slim(context, scope))
        assertSame(scope, ScopeStore.resolve(context, scope))
    }

    @Test
    fun aLongListGoesToAFileAndComesBack() {
        val scope = SearchScope.songs("Big playlist", ids(20_000))

        val slim = ScopeStore.slim(context, scope)!!

        assertEquals(emptyList<String>(), slim.ids)
        // 20 000 ids took hundreds of kB of saved state each time a copy was saved; the file's name a few dozen bytes
        assertTrue("${savedSize(slim)} bytes", savedSize(slim) < 2_000)
        assertTrue("${savedSize(scope)} bytes", savedSize(scope) > 100 * savedSize(slim))
        assertEquals(scope.ids, ScopeStore.resolve(context, slim)!!.ids)
        // Saved again after it came back: by its file's name only
        assertEquals(emptyList<String>(), ScopeStore.resolve(context, slim)!!.forState().ids)
    }

    @Test
    fun aListWhoseFileHasGoneIsNoScope() {
        val slim = ScopeStore.slim(context, SearchScope.songs("Big playlist", ids(ScopeStore.INLINE + 1)))!!
        File(File(context.cacheDir, "search_scopes"), slim.stored!!).delete()

        assertNull(ScopeStore.resolve(context, slim))
    }

    @Test
    fun aNameThatIsNoFileOfOursReadsNothing() {
        assertNull(ScopeStore.resolve(context, SearchScope(SearchScope.Kind.SONGS, "x", stored = "../shared_prefs/app")))
    }

    @Test
    fun onlyTheNewestFilesAreKept() {
        repeat(ScopeStore.KEEP + 5) { ScopeStore.slim(context, SearchScope.songs("P$it", ids(ScopeStore.INLINE + 1))) }

        assertTrue(File(context.cacheDir, "search_scopes").listFiles()!!.size <= ScopeStore.KEEP)
    }
}
