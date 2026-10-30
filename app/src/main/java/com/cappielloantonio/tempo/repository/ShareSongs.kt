package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks
import java.util.function.Consumer

/**
 * The songs of a share from the Shares section (getShares). Navidrome lists an album share's
 * albums there, not their songs, and an album's id can't be streamed: each album's songs come with
 * the user's own login (getAlbum), in the share's order. These are the user's own shares, so their
 * albums are theirs to read; unlike the share's public page (SharePageLoader), this also plays a
 * share that has expired, which getShares still lists.
 */
object ShareSongs {
    /**
     * [entries] with each album replaced by its songs; an album that can't be had adds nothing.
     * Answers once, at once when there's no album.
     */
    @JvmStatic
    fun of(entries: List<Child>, onDone: Consumer<List<Child>>) {
        val albums = entries.filter { it.isDir }.map { it.id }.distinct()
        if (albums.isEmpty()) {
            onDone.accept(entries)
            return
        }

        val songs = HashMap<String, List<Child>>()
        for (id in albums) {
            App.getSubsonicClientInstance(false).browsingClient.getAlbum(id).enqueue(SubsonicCallbacks.onAnswer { response ->
                songs[id] = response?.album?.songs.orEmpty()
                if (songs.size == albums.size) onDone.accept(entries.flatMap { if (it.isDir) songs.getValue(it.id) else listOf(it) })
            })
        }
    }
}
