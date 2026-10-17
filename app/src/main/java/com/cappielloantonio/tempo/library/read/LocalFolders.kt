package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.Artist
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Directory
import com.cappielloantonio.tempo.subsonic.models.Index
import com.cappielloantonio.tempo.subsonic.models.Indexes
import java.util.Date
import java.util.Locale

/**
 * The folder view from the local copy (plan deviation 26), shaped as Navidrome's Subsonic folder
 * view on the owner's server (checked 2026-10-17): the index is the album artists, an artist's
 * folder lists its albums, an album's folder its songs (whose parent is the album).
 */
object LocalFolders {
    /** Navidrome's default index groups, in its order. */
    private val GROUPS = listOf("#") + ('A'..'W').map { it.toString() } + listOf("X-Z", "[Unknown]")

    /**
     * The group of an artist, from Navidrome's orderArtistName (lower case, articles stripped,
     * accents folded): its first character upper-cased when A to W; X, Y and Z share "X-Z"; "[" is
     * "[Unknown]"; anything else (digits, punctuation, other scripts) "#".
     */
    @JvmStatic
    fun letter(sortName: String?, name: String?): String {
        val first = (sortName?.takeIf { it.isNotEmpty() } ?: FtsQuery.fold(name).orEmpty()).firstOrNull() ?: return "#"
        val upper = first.toString().uppercase(Locale.ROOT)
        return when {
            upper in listOf("X", "Y", "Z") -> "X-Z"
            first == '[' -> "[Unknown]"
            upper.length == 1 && upper[0] in 'A'..'W' -> upper
            else -> "#"
        }
    }

    /** [artists] (in index order) grouped by [letter], groups in Navidrome's order, empty ones left out. */
    @JvmStatic
    fun index(artists: List<ArtistRow>): Indexes {
        val byGroup = artists.groupBy { letter(it.sortName, it.name) }
        return Indexes().apply {
            indices = GROUPS.mapNotNull { group ->
                byGroup[group]?.let { rows ->
                    Index().apply {
                        name = group
                        this.artists = rows.map { row -> Artist().apply { id = row.id; name = row.name } }
                    }
                }
            }
        }
    }

    @JvmStatic
    fun artistFolder(artist: ArtistRow, albums: List<AlbumRow>): Directory = Directory().apply {
        id = artist.id
        name = artist.name
        children = albums.map { album ->
            Child(
                id = album.id,
                parentId = artist.id,
                isDir = true,
                title = album.name,
                album = album.name,
                artist = album.albumArtist,
                year = album.maxYear,
                genre = album.genre,
                coverArtId = album.coverArt,
                duration = album.duration,
                created = if (album.createdAt > 0) Date(album.createdAt) else null,
                albumId = album.id,
                artistId = album.albumArtistId,
            )
        }
    }

    @JvmStatic
    fun albumFolder(album: AlbumRow, songs: List<SongRow>): Directory = Directory().apply {
        id = album.id
        name = album.name
        parentId = album.albumArtistId
        children = songs.map(LocalMapping::song)
    }
}
