package com.cappielloantonio.tempo.util

import android.content.Context
import android.content.ContextWrapper
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.Executor

@RunWith(AndroidJUnit4::class)
class FreshStartTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var cancels = 0
    private val cancelWork: (Context) -> Unit = { cancels++ }
    private val inline = Executor { it.run() }

    private val external: File get() = context.getExternalFilesDirs(null).filterNotNull().first()
    private val databases: File get() = context.getDatabasePath("x").parentFile!!

    @Before
    fun nothingLeftFromAnotherTest() {
        cancels = 0
    }

    private fun seed(dir: File, path: String): File =
        File(dir, path).apply { parentFile!!.mkdirs(); writeText("x") }

    private fun storeEpoch(epoch: Int) {
        context.getSharedPreferences("fresh_start", Context.MODE_PRIVATE).edit().putInt("reset_epoch", epoch).commit()
    }

    private fun storedEpoch() =
        context.getSharedPreferences("fresh_start", Context.MODE_PRIVATE).getInt("reset_epoch", 0)

    private fun seedEverything(): List<File> {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putString("server_id", "s").putString("password", "p").commit()
        context.getSharedPreferences("other", Context.MODE_PRIVATE).edit().putString("k", "v").commit()
        return listOf(
            seed(databases, "tempo_db"),
            seed(databases, "tempo_db-wal"),
            seed(databases, "library_x_test.db"),
            seed(databases, "exoplayer_internal.db"),
            seed(context.filesDir, "a/b.bin"),
            seed(context.cacheDir, "cache/img"),
            seed(external, "downloads/x.flac"),
            seed(external, "streaming_cache/y"),
        )
    }

    private fun trashIn(dir: File): List<File> =
        dir.listFiles()?.filter { it.name.contains("-fresh-start-trash-") } ?: emptyList()

    @Test
    fun anOlderInstallIsWipedCompletely() {
        val files = seedEverything()

        assertTrue(FreshStart.runIfDue(context, 1, cancelWork, inline))

        files.forEach { assertFalse("$it should be gone", it.exists()) }
        assertNull(PreferenceManager.getDefaultSharedPreferences(context).getString("server_id", null))
        assertNull(PreferenceManager.getDefaultSharedPreferences(context).getString("password", null))
        assertNull(context.getSharedPreferences("other", Context.MODE_PRIVATE).getString("k", null))
        for (dir in listOf(context.filesDir, context.cacheDir, external)) {
            assertTrue("$dir should still exist", dir.isDirectory)
            assertEquals("$dir should be empty", 0, dir.listFiles()!!.size)
        }
        assertEquals(1, cancels)
        assertEquals(1, storedEpoch())
    }

    @Test
    fun aCurrentInstallIsLeftAlone() {
        storeEpoch(1)
        val files = seedEverything()

        assertFalse(FreshStart.runIfDue(context, 1, cancelWork, inline))

        files.forEach { assertTrue("$it should be kept", it.exists()) }
        assertEquals("s", PreferenceManager.getDefaultSharedPreferences(context).getString("server_id", null))
        assertEquals(0, cancels)
    }

    @Test
    fun raisingTheEpochResetsAgain() {
        storeEpoch(1)
        val files = seedEverything()

        assertTrue(FreshStart.runIfDue(context, 2, cancelWork, inline))

        files.forEach { assertFalse(it.exists()) }
        assertEquals(2, storedEpoch())
    }

    @Test
    fun bigFoldersAreDeletedOffTheCallingThread() {
        val download = seed(external, "downloads/x.flac")
        val held = ArrayDeque<Runnable>()
        storeEpoch(1)

        FreshStart.runIfDue(context, 2, cancelWork) { held.add(it) }

        assertFalse(download.exists())
        assertTrue(trashIn(external.parentFile!!).isNotEmpty())
        while (held.isNotEmpty()) held.removeFirst().run()
        assertTrue(trashIn(external.parentFile!!).isEmpty())
    }

    @Test
    fun leftoverTrashIsClearedOnTheNextLaunch() {
        storeEpoch(1)
        val leftover = seed(context.filesDir.parentFile!!, ".files-fresh-start-trash-1/z").parentFile!!

        assertFalse(FreshStart.runIfDue(context, 1, cancelWork, inline))

        assertFalse(leftover.exists())
    }

    // ST-1: on a launch that resets nothing, only the epoch is read on the calling thread; looking for
    // leftover trash (every volume's files dirs, their parents' listings) waits for the background lane
    @Test
    fun aCurrentInstallLooksForTrashOffTheCallingThread() {
        storeEpoch(1)
        val leftover = seed(context.filesDir.parentFile!!, ".files-fresh-start-trash-1/z").parentFile!!
        var volumeLookups = 0
        val counting = object : ContextWrapper(context) {
            override fun getExternalFilesDirs(type: String?): Array<File> {
                volumeLookups++
                return super.getExternalFilesDirs(type)
            }
        }
        val held = ArrayDeque<Runnable>()

        assertFalse(FreshStart.runIfDue(counting, 1, cancelWork) { held.add(it) })

        assertEquals(0, volumeLookups)
        assertTrue(leftover.exists())
        while (held.isNotEmpty()) held.removeFirst().run()
        assertFalse(leftover.exists())
    }

    @Test
    fun everyStorageVolumeIsWiped() {
        // Robolectric has one volume: a removable card is a second files dir next to the first
        val card = File(external.parentFile!!.parentFile, "card2/files").apply { mkdirs() }
        val twoVolumes = object : ContextWrapper(context) {
            override fun getExternalFilesDirs(type: String?) = arrayOf(external, card)
        }
        val onCard = seed(card, "downloads/z.flac")
        storeEpoch(1)

        FreshStart.runIfDue(twoVolumes, 2, cancelWork, inline)

        assertFalse(onCard.exists())
    }

    @Test
    fun aResetThatDiesHalfwayRunsAgainOnTheNextLaunch() {
        seedEverything()
        storeEpoch(1)

        runCatching { FreshStart.runIfDue(context, 2, { throw IllegalStateException("killed") }, inline) }

        assertEquals(1, storedEpoch())
        assertTrue(FreshStart.runIfDue(context, 2, cancelWork, inline))
    }

    @Test
    fun aFreshInstallOnlyStoresTheEpoch() {
        assertFalse(FreshStart.runIfDue(context, 1, cancelWork, inline))

        assertEquals(1, storedEpoch())
    }

    // A real install from before the epoch has settings; a new one has nothing to reset (v1 review UTIL-5)
    @Test
    fun aFreshInstallDoesntStartWorkManager() {
        FreshStart.runIfDue(context, 1, cancelWork, inline)

        assertEquals(0, cancels)
    }
}
