package com.cappielloantonio.tempo.repository

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.library.read.LocalMapping
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.navidrome.NativeApiException
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Share
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks
import com.cappielloantonio.tempo.util.Preferences
import com.cappielloantonio.tempo.util.ShareLinks
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.Executors
import java.util.function.Consumer

/**
 * A share link's songs, for anyone logged in to the share's server: the share's public page names
 * them (ShareLinks), and they come with the user's own login, [SONGS_PER_REQUEST] ids a request.
 * Songs the user can't get are left out.
 */
class SharePageLoader(
    private val fetchPage: (url: String) -> String?,
    /** The songs of these ids the user can get, in any order. */
    private val songs: (ids: List<String>) -> List<Child>,
) {
    /** The share with its songs in the share's order, or null when there is no page or no song. */
    fun load(address: String?, shareId: String): Share? {
        if (address == null) return null
        val page = ShareLinks.parsePage(fetchPage(address.trimEnd('/') + "/share/" + shareId)) ?: return null
        val found = page.songIds.distinct().chunked(SONGS_PER_REQUEST).flatMap(songs).associateBy { it.id }
        val entries = page.songIds.mapNotNull(found::get)
        if (entries.isEmpty()) return null
        return Share().apply {
            id = shareId
            description = page.description
            this.entries = entries
        }
    }

    companion object {
        private const val TAG = "SharePageLoader"

        /** Ids in one `/api/song` request: about 2.6 KB of URL, well inside a proxy's header limit. */
        const val SONGS_PER_REQUEST = 100
        private val worker = Executors.newSingleThreadExecutor()
        private val mainThread = Handler(Looper.getMainLooper())

        /** Loads the share off the main thread; answers on it, null when it couldn't be opened. */
        @JvmStatic
        fun load(shareId: String, onDone: Consumer<Share?>) {
            val address = Preferences.getInUseServerAddress()
            worker.execute {
                val share = try {
                    SharePageLoader(::fetch, ::getSongs).load(address, shareId)
                } catch (e: IOException) {
                    Log.w(TAG, "Share $shareId: ${e.message}")
                    null
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Share $shareId", e)
                    null
                }
                mainThread.post { onDone.accept(share) }
            }
        }

        // The page is public: no login goes with it. Redirects followed (an http address behind an
        // https proxy answers 301), which the native client doesn't
        private val pageClient by lazy {
            SubsonicHttpClient.nativeUiClient.newBuilder().followRedirects(true).followSslRedirects(true).build()
        }

        private fun fetch(url: String): String? =
            pageClient.newCall(Request.Builder().url(url).build()).execute().use {
                if (it.isSuccessful) it.body.string() else null
            }

        // All in one request through Navidrome's own API; one getSong each when that can't be used
        // (no stored password to log in with, or the server refused it)
        private fun getSongs(ids: List<String>): List<Child> {
            NativeApi.forCurrentLogin()?.let { api ->
                try {
                    return api.songs(0, ids.size, ids = ids).items.map { LocalMapping.song(it.row) }
                } catch (e: NativeApiException) {
                    Log.w(TAG, "Share songs, one by one instead: ${e.message}")
                }
            }
            return ids.mapNotNull(::getSong)
        }

        // One song that fails is left out, not the whole share
        private fun getSong(id: String): Child? = try {
            SubsonicCallbacks.responseOf(
                App.getSubsonicClientInstance(false).browsingClient.getSong(id).execute()
            )?.song
        } catch (e: IOException) {
            Log.w(TAG, "Share song $id: ${e.message}")
            null
        }
    }
}
