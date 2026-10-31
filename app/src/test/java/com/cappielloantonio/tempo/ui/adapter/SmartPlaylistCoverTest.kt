package com.cappielloantonio.tempo.ui.adapter

import com.cappielloantonio.tempo.smartplaylist.SmartListItem
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRow
import org.junit.Assert.assertEquals
import org.junit.Test

/** A Navidrome smart playlist's cover (owner, 2026-10-31): its mosaic, fetched again when it changes. */
class SmartPlaylistCoverTest {
    private fun row(coverVersion: String?) =
        SmartPlaylistRow("5PPT", "Tango", null, false, "test", null, 25, null, coverVersion)

    @Test
    fun theCoverIsNavidromesMosaicForThePlaylist() {
        assertEquals("pl-5PPT", SmartPlaylistAdapter.coverArtId(SmartListItem.Server(row(null))))
    }

    @Test
    fun theCoversVersionGoesAfterItsIdSoAChangedMosaicIsFetchedAgain() {
        assertEquals("pl-5PPT_6045a6f29d6fce2c", SmartPlaylistAdapter.coverArtId(SmartListItem.Server(row("6045a6f29d6fce2c"))))
    }
}
