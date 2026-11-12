package com.cappielloantonio.tempo.library.sync

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.LocalListening
import com.cappielloantonio.tempo.library.read.LocalListeningLists
import com.cappielloantonio.tempo.library.read.LocalStarred
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import com.cappielloantonio.tempo.subsonic.base.ApiResponse
import com.cappielloantonio.tempo.util.Preferences
import retrofit2.Response

/**
 * The listening check as a WorkManager job, queued after start-up settles once the library has had
 * its first sync: Home's listening sections and the generators read what it stores. When it changed
 * loves or plays, the stars and Home's listening sections are read again. A failure is logged and
 * left for the next start.
 */
class ListeningCheckWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        runIfWanted(inputData.getString(SyncScheduler.KEY_SERVER_ID), inputData.getString(SyncScheduler.KEY_USER), ::check)
        return Result.success()
    }

    private fun check(serverId: String, user: String) {
        val db = LocalLibrary.get().databaseFor(serverId, user) ?: return

        val api = NativeApi.forLogin(serverId, user, SubsonicHttpClient.nativeClient)
        try {
            val check = ListeningCheck(
                db, api, SubsonicListening,
                clock = { System.currentTimeMillis() },
                // Every start (owner, 2026-10-29), so a rating set elsewhere reaches the search's Rated 4+
                // at once: the pass reads every rated song and album (2.8 s and 0.7 s a page on the test
                // server) through the background lane, after start-up has settled, and a Home request
                // took the same 0.53–0.59 s while it ran on the server (emulator pass 2026-10-29)
                ratingsDue = { true },
            )
            val outcome = check.run()
            Log.i(TAG, "Listening check: $outcome, loves changed: ${check.lovesChanged}, plays changed: ${check.playsChanged}")
            if (check.lovesChanged) LocalStarred.remember(LocalListeningLists.starred(db))
            if (check.lovesChanged || check.playsChanged) LocalListening.checkChanged(check.lovesChanged, check.playsChanged)
        } catch (e: Exception) {
            Log.w(TAG, "The listening check failed; it runs again at the next start", e)
        }
    }

    /** getAlbumList2 (type recent, every library) and getStarred2 through the Subsonic client, on the worker's thread. */
    private object SubsonicListening : ListeningSubsonic {
        override fun recentAlbums(offset: Int, size: Int): List<RecentAlbum> {
            val response = App.getSubsonicClientInstance(false).albumSongListClient
                .getAlbumList2InFolder("recent", size, offset, null, null, null).execute()
            return recentAlbumsOf(response)
        }

        override fun starred(): StarredIds {
            val response = App.getSubsonicClientInstance(false).albumSongListClient.getStarred2().execute()
            val starred = response.body()?.subsonicResponse?.starred2
                ?: throw IllegalStateException("getStarred2 answered HTTP ${response.code()} without loves")
            return StarredIds(
                songs = starred.songs.orEmpty().associate { it.id to (it.starred?.time ?: 0) },
                albums = starred.albums.orEmpty().filter { it.id != null }.associate { it.id!! to (it.starred?.time ?: 0) },
                artists = starred.artists.orEmpty().filter { it.id != null }.associate { it.id!! to (it.starred?.time ?: 0) },
            )
        }
    }

    companion object {
        private const val TAG = "ListeningCheckWorker"

        /**
         * The albums of a getAlbumList2 answer. One that is no album list (a proxy's 502, a Subsonic
         * error) fails the check, as a getStarred2 without loves does: read as "nothing played", it
         * let the check move its mark on, and the plays made elsewhere since the last check were
         * never read (code review 2026-11-11, F19). Navidrome sends the list, empty, when nothing was played.
         */
        @VisibleForTesting
        fun recentAlbumsOf(response: Response<ApiResponse>): List<RecentAlbum> {
            val body = if (response.isSuccessful) response.body() else null
            val list = body?.subsonicResponse?.albumList2
                ?: throw IllegalStateException("getAlbumList2 answered HTTP ${response.code()} without an album list")
            return list.albums.orEmpty().mapNotNull { album -> album.id?.let { RecentAlbum(it, album.played?.time ?: 0) } }
        }

        /** Runs [check] for the login, when the login it was queued for is still signed in. */
        @VisibleForTesting
        fun runIfWanted(serverId: String?, user: String?, check: (String, String) -> Unit) {
            if (serverId == null || user == null) return
            if (serverId != Preferences.getServerId() || user != Preferences.getUser()) return
            check(serverId, user)
        }
    }
}
