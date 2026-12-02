package com.cappielloantonio.tempo.navidrome

import com.cappielloantonio.tempo.library.db.GenreNodeRow
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.GenreRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRow

/** One page of a native listing: the rows to store, the ids the server lists as missing, and its `X-Total-Count`. */
class NativePage<T>(val items: List<T>, val missingIds: List<String>, val total: Int) {
    /** Rows the page held, missing ones included: what the offset moves by. */
    val received: Int get() = items.size + missingIds.size
}

data class GenreRef(val id: String, val name: String)

data class ArtistRef(val id: String, val name: String)

/** A song's smart playlist rule fields, as `/api/song` sends them (spec §12.1–12.2). Times in epoch ms; 0 = never. */
class SongFacts(
    val bpm: Int? = null,
    val originalYear: Int = 0,
    val compilation: Boolean = false,
    val playCount: Long = 0,
    val playDate: Long = 0,
    val rating: Int = 0,
    val starred: Boolean = false,
    val starredAt: Long = 0,
    val moods: List<String> = emptyList(),
    val releaseTypes: List<String> = emptyList(),
    val artists: List<ArtistRef> = emptyList(),
    val albumArtists: List<ArtistRef> = emptyList(),
    /** `tags.vocals` as read (AudioMuse's `Female`, `Male` or `Instrumental`); lower-casing is the writer's job. */
    val vocals: List<String> = emptyList(),
    /** `tags.instrument` and `tags.audiogenre` (AudioMuse, spec 2026-11-22 §3): sorted, and best first. */
    val instruments: List<String> = emptyList(),
    val audioGenres: List<String> = emptyList(),
)

class SongItem(val row: SongRow, val genres: List<GenreRef>, val facts: SongFacts = SongFacts())

class AlbumItem(val row: AlbumRow, val genres: List<GenreRef>, val albumArtists: List<ArtistRef>)

class ArtistItem(val row: ArtistRow)

class GenreItem(val row: GenreRow)

/**
 * One album artist's row of `/api/artistdata`: its bio (null for none), its similar library artists
 * and top songs by id, in order, and when they last changed and were fetched (epoch ms).
 */
class ArtistDataItem(
    val artistId: String,
    val biography: String?,
    val similarIds: List<String>,
    val topSongIds: List<String>,
    val changedAt: Long,
    val fetchedAt: Long?,
)

/**
 * Navidrome's `getScanStatus`: when it last finished a scan, and whether one is running; and the same
 * for AudioMuse imports (spec 2026-11-09 §4.2). A server without the import fields is never importing.
 */
class ScanState(val lastScan: String?, val scanning: Boolean, val importing: Boolean = false, val lastImport: String? = null) {
    /** A scan or an import is running: a sync waits for either (§5.1). */
    val busy: Boolean get() = scanning || importing
}

/**
 * One track of `/api/songtags`: its effective moods, vocals and BPM (§4.3), and since 2026-11-22 its
 * instruments (sorted) and sound genres (every level, best first); [changedAt] in epoch ms.
 */
class SongTagsItem(
    val id: String,
    val moods: List<String>,
    val vocals: String?,
    val bpm: Int?,
    val changedAt: Long,
    val instruments: List<String> = emptyList(),
    val audioGenres: List<String> = emptyList(),
)

/** `/api/audiogenretree` (spec 2026-11-22 §3): the import's stamp (ms; null before any import) and the nodes. */
class GenreTreeItem(val changedAt: Long?, val nodes: List<GenreNodeRow>)

/** One artist or album of `/api/artistsoundslike` / `/api/albumsoundslike`: ids in the server's rank; `[]` is a tombstone. */
class SoundsLikeItem(val id: String, val soundsLike: List<String>, val changedAt: Long)

/** One track of `/api/songsameaudio`: the other tracks with the same audio; `[]` is a tombstone. */
class SameAudioItem(val id: String, val sameAudio: List<String>, val changedAt: Long)

/**
 * `/api/playlist` read once: the smart playlists, and the ids of the ordinary ones not synced from a
 * file, whose songs can change: the user's own, and other users' (an admin may change those).
 */
class PlaylistListing(val smart: List<SmartPlaylistRow>, val own: Set<String>, val others: Set<String>)
