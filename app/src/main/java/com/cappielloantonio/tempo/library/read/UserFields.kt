package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.subsonic.models.AlbumWithSongsID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.ArtistWithAlbumsID3
import com.cappielloantonio.tempo.subsonic.models.Child
import java.lang.reflect.Modifier

/**
 * What a page's background refresh takes from the server (plan deviation 23): stars, ratings, play
 * counts and last played, merged into a copy of the local item. The server's answer never changes
 * the content: names, songs and order stay the local copy's, and songs only on one side are left
 * as they are.
 */
object UserFields {
    @JvmStatic
    fun mergeAlbum(local: AlbumWithSongsID3, server: AlbumWithSongsID3?): AlbumWithSongsID3 {
        if (server == null) return local
        val merged = copyFields(local, AlbumWithSongsID3(), AlbumWithSongsID3::class.java)
        merged.starred = server.starred
        merged.userRating = server.userRating
        merged.playCount = server.playCount
        merged.played = server.played
        val serverSongs = server.songs.orEmpty().associateBy { it.id }
        merged.songs = local.songs?.map { song ->
            val answer = serverSongs[song.id] ?: return@map song
            copyFields(song, Child(song.id), Child::class.java).apply {
                starred = answer.starred
                userRating = answer.userRating
                playCount = answer.playCount
            }
        }
        return merged
    }

    @JvmStatic
    fun mergeArtist(local: ArtistID3, server: ArtistID3?): ArtistID3 {
        if (server == null) return local
        val merged = if (local is ArtistWithAlbumsID3) copyFields(local, ArtistWithAlbumsID3(), ArtistWithAlbumsID3::class.java)
        else copyFields(local, ArtistID3(), ArtistID3::class.java)
        merged.starred = server.starred
        return merged
    }

    /** Every field of [from] (up the class chain) into [into]: a shallow copy of a model without a copy method. */
    private fun <T : Any> copyFields(from: T, into: T, type: Class<*>): T {
        var current: Class<*>? = type
        while (current != null && current != Any::class.java) {
            for (field in current.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                field.isAccessible = true
                field.set(into, field.get(from))
            }
            current = current.superclass
        }
        return into
    }
}
