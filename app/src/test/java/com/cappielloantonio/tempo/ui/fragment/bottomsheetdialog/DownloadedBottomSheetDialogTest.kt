package com.cappielloantonio.tempo.ui.fragment.bottomsheetdialog

import androidx.core.os.bundleOf
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadedBottomSheetDialogTest {
    private val screens = Screens()

    @After
    fun tearDown() = screens.close()

    // A random cover from an empty group threw (v1 review FRAG-10)
    @Test
    fun anEmptyGroupClosesTheSheet() {
        val sheet = DownloadedBottomSheetDialog().apply {
            arguments = bundleOf(Constants.DOWNLOAD_GROUP to ArrayList<Child>(), Constants.DOWNLOAD_GROUP_TITLE to "Album", Constants.DOWNLOAD_GROUP_SUBTITLE to "Artist")
        }

        sheet.show(screens.activity().get().supportFragmentManager, "sheet")
        screens.idle()

        assertFalse(sheet.isAdded)
    }

    // The group comes as ids: its songs are the downloads with them, in the group's order
    @Test
    fun aGroupsSongsAreTheDownloadsWithItsIdsInItsOrder() {
        val downloads = listOf(Child("a"), Child("b"), Child("c"))

        assertEquals(listOf("c", "a"), DownloadedBottomSheetDialog.withIds(downloads, listOf("c", "gone", "a")).map { it.id })
    }
}
