package com.cappielloantonio.tempo.navidrome

import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.GenreRow
import com.cappielloantonio.tempo.library.db.SongRow

/** One page of a native listing: the rows to store, the ids the server lists as missing, and its `X-Total-Count`. */
class NativePage<T>(val items: List<T>, val missingIds: List<String>, val total: Int) {
    /** Rows the page held, missing ones included: what the offset moves by. */
    val received: Int get() = items.size + missingIds.size
}

data class GenreRef(val id: String, val name: String)

data class ArtistRef(val id: String, val name: String)

class SongItem(val row: SongRow, val genres: List<GenreRef>)

class AlbumItem(val row: AlbumRow, val genres: List<GenreRef>, val albumArtists: List<ArtistRef>)

class ArtistItem(val row: ArtistRow)

class GenreItem(val row: GenreRow)

/** Navidrome's `getScanStatus`: when it last finished a scan, and whether one is running. */
class ScanState(val lastScan: String?, val scanning: Boolean)
