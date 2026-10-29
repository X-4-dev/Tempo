package com.cappielloantonio.tempo.repository

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.cappielloantonio.tempo.App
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
 * them (ShareLinks), and each comes with the user's own login. Songs the user can't get are left out.
 */
class SharePageLoader(
    private val fetchPage: (url: String) -> String?,
    private val song: (id: String) -> Child?,
) {
    /** The share with its songs in the share's order, or null when there is no page or no song. */
    fun load(address: String?, shareId: String): Share? {
        if (address == null) return null
        val page = ShareLinks.parsePage(fetchPage(address.trimEnd('/') + "/share/" + shareId)) ?: return null
        val songs = page.songIds.mapNotNull(song)
        if (songs.isEmpty()) return null
        return Share().apply {
            id = shareId
            description = page.description
            entries = songs
        }
    }

    companion object {
        private const val TAG = "SharePageLoader"
        private val worker = Executors.newSingleThreadExecutor()
        private val mainThread = Handler(Looper.getMainLooper())

        /** Loads the share off the main thread; answers on it, null when it couldn't be opened. */
        @JvmStatic
        fun load(shareId: String, onDone: Consumer<Share?>) {
            val address = Preferences.getInUseServerAddress()
            worker.execute {
                val share = try {
                    SharePageLoader(::fetch, ::getSong).load(address, shareId)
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
