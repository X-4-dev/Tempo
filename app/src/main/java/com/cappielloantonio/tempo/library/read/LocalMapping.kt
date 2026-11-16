package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.BrowseDao
import com.cappielloantonio.tempo.library.db.GenreRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.AlbumWithSongsID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.ArtistWithAlbumsID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Genre
import com.cappielloantonio.tempo.subsonic.models.ItemGenre
import com.cappielloantonio.tempo.subsonic.models.SimilarArtistID3
import java.util.Date

/**
 * Local rows as the models the Subsonic answers gave, so the pages read them unchanged. Stars come
 * from [LocalStarred].
 */
object LocalMapping {
    @JvmStatic
    fun album(r: AlbumRow): AlbumID3 = fillAlbum(AlbumID3(), r)

    /** One album with its genre names (the year and genres line), as [albumWithSongs] has them. */
    @JvmStatic
    fun album(r: AlbumRow, genres: List<String>): AlbumID3 = fillAlbum(AlbumID3(), r).apply { this.genres = genreItems(genres) }

    private fun <T : AlbumID3> fillAlbum(album: T, r: AlbumRow): T = album.apply {
        id = r.id
        name = r.name
        sortName = r.sortName
        year = r.maxYear
        artist = r.albumArtist
        artistId = r.albumArtistId
        coverArtId = r.coverArt
        created = if (r.createdAt > 0) Date(r.createdAt) else null
        genre = r.genre
        songCount = r.songCount
        duration = r.duration
        isCompilation = r.compilation
        releaseTypes = listOfNotNull(r.releaseType)
    }

    @JvmStatic
    fun artist(r: ArtistRow): ArtistID3 = fillArtist(ArtistID3(), r)

    /** An artist as the artist page's similar artists have it (`ArtistInfo2.similarArtists`). */
    @JvmStatic
    fun similarArtist(r: ArtistRow): SimilarArtistID3 = fillArtist(SimilarArtistID3(), r)

    private fun <T : ArtistID3> fillArtist(artist: T, r: ArtistRow): T = artist.apply {
        id = r.id
        name = r.name
        albumCount = r.albumCount
        coverArtId = r.coverArt
    }

    /** A playable song; its parent is its album, as Navidrome's folder view has it (plan deviation 15). */
    @JvmStatic
    fun song(r: SongRow): Child = Child(
        id = r.id,
        parentId = r.albumId,
        isDir = false,
        title = r.title,
        album = r.album,
        artist = r.artist,
        track = r.track,
        year = r.year,
        genre = r.genre,
        coverArtId = r.coverArt,
        size = r.size,
        contentType = r.contentType,
        suffix = r.suffix,
        duration = r.duration,
        bitrate = r.bitRate,
        samplingRate = r.sampleRate,
        bitDepth = r.bitDepth,
        path = r.path,
        discNumber = r.disc,
        created = if (r.createdAt > 0) Date(r.createdAt) else null,
        albumId = r.albumId,
        artistId = r.artistId,
        type = "music",
    )

    /**
     * Gives [songs] the user's ratings from the local copy, in place (a song not rated keeps none).
     * A list that is played goes through the minimum rating (owner, 2026-11-11), which has nothing
     * to judge a song by without it. Synchronous: call it off the main thread.
     */
    @JvmStatic
    fun <T : List<Child>> rate(dao: BrowseDao, songs: T): T {
        if (songs.isEmpty()) return songs
        val ratings = dao.ratingsOfSongs(songs.map { it.id }).associate { it.id to it.number }
        for (song in songs) ratings[song.id]?.let { song.userRating = it }
        return songs
    }

    @JvmStatic
    fun genre(r: GenreRow): Genre = Genre().apply {
        genre = r.name
        songCount = r.songCount
        albumCount = r.albumCount
    }

    @JvmStatic
    @JvmOverloads
    fun albumWithSongs(a: AlbumRow, songs: List<SongRow>, genres: List<String> = emptyList()): AlbumWithSongsID3 =
        fillAlbum(AlbumWithSongsID3(), a).apply {
            this.songs = songs.map(::song)
            this.genres = genreItems(genres)
        }

    private fun genreItems(names: List<String>): List<ItemGenre> = names.map { name -> ItemGenre().apply { this.name = name } }

    @JvmStatic
    fun artistWithAlbums(a: ArtistRow, albums: List<AlbumRow>): ArtistWithAlbumsID3 =
        fillArtist(ArtistWithAlbumsID3(), a).apply { this.albums = albums.map(::album) }
}
