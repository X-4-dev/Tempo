package com.cappielloantonio.tempo.navidrome

import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.library.db.LibraryRow
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRow
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import com.cappielloantonio.tempo.util.Preferences
import com.cappielloantonio.tempo.util.Util
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.FilterReader
import java.io.IOException
import java.io.Reader
import java.net.SocketTimeoutException

class Credentials(val user: String, val password: String)

/**
 * Navidrome's native API (`/auth/login`, `/api/...`), used by the library sync, smart playlists and
 * [com.cappielloantonio.tempo.repository.LastScan], plus the two Subsonic calls the sync needs
 * (`getScanStatus`, `getMusicFolders`). Blocking: call it off the main thread.
 *
 * Every `/api` request carries the token, and every answer's renewed token is kept. A `401` logs
 * in again and retries once; requests refused together log in once. Failures come as
 * [NativeApiException]: [NativeApiException.Retryable] (network, 5xx; [NativeApiException.TimedOut]
 * for timeouts and 504), [NativeApiException.SignInAgain], or [NativeApiException.ResponseChanged]
 * with the server's version. Their text never holds a request URL (Subsonic URLs carry credentials).
 */
class NativeApi(
    private val client: OkHttpClient,
    private val baseUrl: () -> String?,
    private val credentials: () -> Credentials?,
    private val tokens: TokenStore,
    private val subsonicParams: () -> Map<String, String>,
    private val serverVersion: () -> String?,
) {
    private val loginLock = Any()

    /** Logs in with the stored user name and password; returns the token and keeps it. */
    fun login(): String = synchronized(loginLock) { logIn() }

    fun genres(): NativePage<GenreItem> = listing(url("api/genre").build(), NativeParser::genres)

    fun albumArtists(start: Int, end: Int, ids: List<String> = emptyList()): NativePage<ArtistItem> =
        listing(paged("api/artist", start, end).addQueryParameter("role", "albumartist").ids("id", ids).build(), NativeParser::artists)

    fun albums(start: Int, end: Int, byImportedAt: Boolean = false, ids: List<String> = emptyList()): NativePage<AlbumItem> {
        val url = paged("api/album", start, end).ids("id", ids)
        if (byImportedAt) url.addQueryParameter("_sort", "importedAt").addQueryParameter("_order", "DESC")
        return listing(url.build(), NativeParser::albums)
    }

    /** Songs, all or those of [albumIds] or with [ids] (in the server's order, not the ids'). */
    fun songs(start: Int, end: Int, albumIds: List<String> = emptyList(), ids: List<String> = emptyList()): NativePage<SongItem> =
        listing(paged("api/song", start, end).ids("album_id", albumIds).ids("id", ids).build(), NativeParser::songs)

    /** The songs the user rated, by id (9–37 s a page on a large library, sometimes past 60 s: background only). */
    fun ratedSongs(start: Int, end: Int): NativePage<SongItem> =
        listing(
            paged("api/song", start, end).addQueryParameter("has_rating", "true")
                .addQueryParameter("_sort", "id").addQueryParameter("_order", "ASC").build(),
            NativeParser::songs,
        )

    /** The albums the user rated, by id (0.7 s a page on the test server, 2026-10-29: background only). */
    fun ratedAlbums(start: Int, end: Int): NativePage<AlbumItem> =
        listing(
            paged("api/album", start, end).addQueryParameter("has_rating", "true")
                .addQueryParameter("_sort", "id").addQueryParameter("_order", "ASC").build(),
            NativeParser::albums,
        )

    /**
     * Album artists' bios, similar artists and top songs, by artist id; only rows changed at or after
     * [changedSince] (RFC 3339) when it's given. A server without the listing answers
     * [NativeApiException.NotSupported].
     */
    fun artistData(start: Int, end: Int, changedSince: String? = null): NativePage<ArtistDataItem> =
        changes("api/artistdata", start, end, changedSince, NativeParser::artistData)

    /** Tracks whose AudioMuse moods, vocals or BPM changed (spec 2026-11-09 §4.3); [NativeApiException.NotSupported] without the listing. */
    fun songTags(start: Int, end: Int, changedSince: String? = null): NativePage<SongTagsItem> =
        changes("api/songtags", start, end, changedSince, NativeParser::songTagsListing)

    /**
     * AudioMuse's sound genre tree (spec 2026-11-22 §3); a server without it answers
     * [NativeApiException.NotSupported]. Not paged: 274 nodes.
     */
    fun audioGenreTree(): GenreTreeItem {
        val url = url("api/audiogenretree").build()
        api(Request.Builder().url(url), notFoundIsUnsupported = true).use { response ->
            try {
                return NativeParser.genreTree(StreamReader(response.body.charStream()))
            } catch (e: TransportFailure) {
                throw transport(e.cause)
            } catch (e: NativeApiException.ResponseChanged) {
                throw changed("${url.encodedPath}: ${e.message}")
            }
        }
    }

    /** Album artists' "Sounds like" artists, ranked (§4.3). */
    fun artistSoundsLike(start: Int, end: Int, changedSince: String? = null): NativePage<SoundsLikeItem> =
        changes("api/artistsoundslike", start, end, changedSince, NativeParser::soundsLike)

    /** Albums' "Sounds like" albums, ranked (§4.3). */
    fun albumSoundsLike(start: Int, end: Int, changedSince: String? = null): NativePage<SoundsLikeItem> =
        changes("api/albumsoundslike", start, end, changedSince, NativeParser::soundsLike)

    /** Tracks' same-audio groups (§4.3). */
    fun songSameAudio(start: Int, end: Int, changedSince: String? = null): NativePage<SameAudioItem> =
        changes("api/songsameaudio", start, end, changedSince, NativeParser::sameAudio)

    /** A paged listing of changes at or after [changedSince], like [artistData]; a 404 is [NativeApiException.NotSupported]. */
    private fun <T> changes(path: String, start: Int, end: Int, changedSince: String?, parse: (Reader, Int) -> NativePage<T>): NativePage<T> {
        val url = paged(path, start, end)
        if (changedSince != null) url.addQueryParameter("changedSince", changedSince)
        return listing(url.build(), parse, notFoundIsUnsupported = true)
    }

    // ---- Smart playlists (spec 2026-10-21 §3) ----------------------------------------------------

    /**
     * Every playlist the user can see, in one request. The smart ones by name: those whose rules hold
     * a condition group. Never sends `smart`: Navidrome's filter of that name selects the ordinary
     * ones, whatever its value (archive/handoff/SMART_PLAYLISTS.md). And the ids of the ordinary ones
     * whose songs can change at all (not synced from a file), the user's own and other users': an
     * admin sees and may change every user's (Navidrome's checkWritable), though Subsonic marks them
     * read-only.
     */
    fun playlistListing(): PlaylistListing {
        val user = credentials()?.user
        val url = url("api/playlist").addQueryParameter("_sort", "name").addQueryParameter("_order", "ASC").build()
        val rows = json(api(Request.Builder().url(url)), url.encodedPath) as? JsonArray ?: throw changed("api/playlist didn't answer a list")
        val smart = mutableListOf<SmartPlaylistRow>()
        val own = mutableSetOf<String>()
        val others = mutableSetOf<String>()
        for (element in rows) {
            val row = element as? JsonObject ?: continue
            val rules = row["rules"] as? JsonObject
            if (rules != null && (rules.has("all") || rules.has("any"))) {
                smart += playlistRow(row)
            } else if (rules == null && row["sync"]?.takeUnless { it.isJsonNull }?.asBoolean != true) {
                val id = row["id"]?.takeUnless { it.isJsonNull }?.asString ?: continue
                // Navidrome matches user names without regard to case at login, so the owner is too
                val owner = row["ownerName"]?.takeUnless { it.isJsonNull }?.asString
                if (user != null && user.equals(owner, ignoreCase = true)) own += id else others += id
            }
        }
        return PlaylistListing(smart, own, others)
    }

    /** Whether the signed-in user is an admin, by Subsonic's `getUser` `adminRole`. */
    fun isAdmin(): Boolean {
        val user = credentials()?.user ?: throw NativeApiException.SignInAgain()
        val answer = subsonic("getUser", mapOf("username" to user)).getAsJsonObject("user") ?: throw changed("getUser without user")
        return answer["adminRole"]?.takeUnless { it.isJsonNull }?.asBoolean ?: false
    }

    fun playlist(id: String): SmartPlaylistRow {
        val url = url("api/playlist").addPathSegment(id).build()
        val row = json(api(Request.Builder().url(url)), url.encodedPath) as? JsonObject ?: throw changed("api/playlist/{id} didn't answer a playlist")
        return playlistRow(row)
    }

    private fun playlistRow(row: JsonObject): SmartPlaylistRow {
        fun text(name: String) = row[name]?.takeUnless { it.isJsonNull }?.asString
        return SmartPlaylistRow(
            id = text("id") ?: throw changed("a playlist without an id"),
            name = text("name") ?: "",
            comment = text("comment"),
            public = row["public"]?.takeUnless { it.isJsonNull }?.asBoolean ?: false,
            ownerName = text("ownerName"),
            path = text("path"),
            songCount = row["songCount"]?.takeUnless { it.isJsonNull }?.asInt ?: 0,
            rules = row["rules"] as? JsonObject,
            coverVersion = text("imageHash") ?: text("updatedAt"),
        )
    }

    /** A whole JSON body, read and closed. */
    private fun json(response: Response, path: String): JsonElement = response.use {
        try {
            JsonParser.parseString(it.body.string())
        } catch (e: IOException) {
            throw transport(e)
        } catch (e: JsonParseException) {
            throw changed("$path answered something that isn't JSON")
        }
    }

    fun scanStatus(): ScanState {
        val status = subsonic("getScanStatus").getAsJsonObject("scanStatus") ?: throw changed("getScanStatus without scanStatus")
        val lastScan = status["lastScan"]?.takeUnless { it.isJsonNull }?.asString
        val scanning = status["scanning"]?.takeUnless { it.isJsonNull }?.asBoolean ?: false
        val importing = status["importing"]?.takeUnless { it.isJsonNull }?.asBoolean ?: false
        val lastImport = status["lastImport"]?.takeUnless { it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
        return ScanState(lastScan, scanning, importing, lastImport)
    }

    fun musicFolders(): List<LibraryRow> {
        val folders = subsonic("getMusicFolders").getAsJsonObject("musicFolders")?.getAsJsonArray("musicFolder") ?: return emptyList()
        return folders.map { folder ->
            val row = folder.asJsonObject
            LibraryRow(row["id"].asInt, row["name"]?.takeUnless { it.isJsonNull }?.asString)
        }
    }

    // ---- Requests ------------------------------------------------------------------------------

    private fun base(): String = baseUrl()?.trimEnd('/') ?: throw NativeApiException.SignInAgain()

    private fun url(path: String): HttpUrl.Builder = "${base()}/$path".toHttpUrl().newBuilder()

    private fun paged(path: String, start: Int, end: Int): HttpUrl.Builder =
        url(path).addQueryParameter("_start", start.toString()).addQueryParameter("_end", end.toString())

    private fun HttpUrl.Builder.ids(name: String, ids: List<String>): HttpUrl.Builder = apply {
        ids.forEach { addQueryParameter(name, it) }
    }

    private fun <T> listing(url: HttpUrl, parse: (Reader, Int) -> NativePage<T>, notFoundIsUnsupported: Boolean = false): NativePage<T> {
        api(Request.Builder().url(url), notFoundIsUnsupported).use { response ->
            val total = response.header("X-Total-Count")?.toIntOrNull() ?: throw changed("${url.encodedPath} without X-Total-Count")
            try {
                return parse(StreamReader(response.body.charStream()), total)
            } catch (e: TransportFailure) {
                throw transport(e.cause)
            } catch (e: NativeApiException.ResponseChanged) {
                throw changed("${url.encodedPath}: ${e.message}")
            }
        }
    }

    /**
     * An `/api` request with the token, re-logging in once on a 401 (re-sent with the same method and
     * body); answers a 2xx response. With [notFoundIsUnsupported], a 404 is [NativeApiException.NotSupported].
     */
    private fun api(request: Request.Builder, notFoundIsUnsupported: Boolean = false): Response {
        val sent = tokens.get() ?: login()
        var response = send(withToken(request, sent))
        if (response.code == 401) {
            response.close()
            response = send(withToken(request, logInAgain(sent)))
            if (response.code == 401) {
                response.close()
                throw NativeApiException.SignInAgain()
            }
        }
        response.header("X-Nd-Authorization")?.takeIf { it.isNotBlank() }?.let(tokens::set)
        val path = response.request.url.encodedPath
        if (notFoundIsUnsupported && response.code == 404) {
            response.close()
            throw NativeApiException.NotSupported(path)
        }
        return checked(response, path)
    }

    private fun withToken(request: Request.Builder, token: String): Request =
        request.header("x-nd-authorization", "Bearer $token").build()

    /** Logs in unless another request already did since [sent] was refused. */
    private fun logInAgain(sent: String): String = synchronized(loginLock) {
        val now = tokens.get()
        if (now != null && now != sent) now else logIn()
    }

    private fun logIn(): String {
        val credentials = credentials() ?: throw NativeApiException.SignInAgain()
        val body = gson.toJson(mapOf("username" to credentials.user, "password" to credentials.password))
        val request = Request.Builder().url(url("auth/login").build()).post(body.toRequestBody(JSON)).build()
        send(request).use { response ->
            if (response.code == 401 || response.code == 403) throw NativeApiException.SignInAgain(refusal(response))
            if (!response.isSuccessful) throw NativeApiException.Retryable(IOException("login answered HTTP ${response.code}"))
            val token = try {
                JsonParser.parseString(response.body.string()).asJsonObject["token"]?.takeUnless { it.isJsonNull }?.asString
            } catch (e: IOException) {
                throw transport(e)
            } catch (e: RuntimeException) {
                null
            }
            if (token.isNullOrEmpty()) throw changed("login answered without a token")
            tokens.set(token)
            return token
        }
    }

    /** The `error` of a refused login's body (`{"error": "Invalid username or password"}`), else its HTTP code. */
    private fun refusal(response: Response): String = errorText(response) ?: "HTTP ${response.code}"

    /** The `error` of a refusal's body (`{"error": "playlist not found"}`), if it has one. */
    private fun errorText(response: Response): String? {
        val error = try {
            JsonParser.parseString(response.body.string()).asJsonObject["error"]?.takeUnless { it.isJsonNull }?.asString
        } catch (e: Exception) {
            null
        }
        return error?.takeIf { it.isNotBlank() }
    }

    /** A Subsonic call with the client's credentials; answers its `subsonic-response`. */
    private fun subsonic(method: String, params: Map<String, String> = emptyMap()): JsonObject {
        val url = url("rest/$method").apply { (subsonicParams() + params).forEach { (name, value) -> addQueryParameter(name, value) } }.build()
        checked(send(Request.Builder().url(url).build()), "/rest/$method").use { response ->
            val answer = try {
                JsonParser.parseString(response.body.string()).asJsonObject.getAsJsonObject("subsonic-response")
            } catch (e: IOException) {
                throw transport(e)
            } catch (e: JsonParseException) {
                null
            } catch (e: IllegalStateException) {
                null
            } ?: throw changed("$method didn't answer a subsonic-response")
            if (answer["status"]?.asString != "ok") {
                val code = answer.getAsJsonObject("error")?.get("code")?.asInt
                if (code == 40 || code == 41) throw NativeApiException.SignInAgain()
                throw changed("$method failed with error $code")
            }
            return answer
        }
    }

    /** Sends [request], following up to three redirects on the same host; network failures become [NativeApiException]. */
    private fun send(request: Request): Response {
        var current = request
        var redirects = 0
        while (true) {
            val response = try {
                client.newCall(current).execute()
            } catch (e: IOException) {
                throw transport(e)
            }
            if (!response.isRedirect) return response

            val location = response.header("Location")
            response.close()
            val target = location?.let { current.url.resolve(it) } ?: throw changed("a redirect without a location")
            if (target.host != current.url.host) throw changed("redirected to another host: ${target.host}")
            if (!keepsTheScheme(current.url, target)) throw changed("redirected from https to http")
            if (++redirects > MAX_REDIRECTS) throw changed("too many redirects")
            current = current.newBuilder().url(target).build()
        }
    }

    private fun checked(response: Response, path: String): Response {
        if (response.isSuccessful) return response
        response.close()
        throw when {
            response.code == 504 -> NativeApiException.TimedOut(IOException("HTTP 504 from $path"))
            response.code >= 500 -> NativeApiException.Retryable(IOException("HTTP ${response.code} from $path"))
            else -> changed("HTTP ${response.code} from $path")
        }
    }

    private fun transport(e: IOException): NativeApiException.Retryable {
        val redacted = IOException(Util.redactCredentials(e.toString()))
        return if (e is SocketTimeoutException) NativeApiException.TimedOut(redacted) else NativeApiException.Retryable(redacted)
    }

    private fun changed(detail: String) = NativeApiException.ResponseChanged(serverVersion(), Util.redactCredentials(detail))

    /** Hands the parser a body whose transport failures it won't take for malformed JSON. */
    private class StreamReader(reader: Reader) : FilterReader(reader) {
        override fun read(): Int = guard { super.read() }

        override fun read(buffer: CharArray, offset: Int, length: Int): Int = guard { super.read(buffer, offset, length) }

        override fun skip(n: Long): Long = guard { super.skip(n) }

        override fun ready(): Boolean = guard { super.ready() }

        private inline fun <T> guard(block: () -> T): T = try {
            block()
        } catch (e: IOException) {
            throw TransportFailure(e)
        }
    }

    companion object {
        /**
         * A redirect may move from http to https, never back: the login's password and the token
         * header would follow it in clear text (v1 review NET-10).
         */
        internal fun keepsTheScheme(from: okhttp3.HttpUrl, to: okhttp3.HttpUrl): Boolean = !from.isHttps || to.isHttps

        private const val MAX_REDIRECTS = 3
        private val JSON = "application/json".toMediaType()
        private val gson = Gson()

        /**
         * A client for the signed-in server and user, for smart playlists: as the library sync's, but
         * not in the background lane, since someone is waiting on it. Null without a login.
         */
        @JvmStatic
        @JvmOverloads
        fun forCurrentLogin(client: OkHttpClient = SubsonicHttpClient.nativeUiClient): NativeApi? {
            val serverId = Preferences.getServerId() ?: return null
            val user = Preferences.getUser() ?: return null
            return forLogin(serverId, user, client)
        }

        /**
         * A client for [serverId]'s [user], whatever happens to the login meanwhile (code health
         * LIB-R1). The address and credentials are read as each request goes, so a switch between
         * the server's local and public addresses is followed, but only while that login is the one
         * in use: after a switch to another, the address is gone ([NativeApiException.SignInAgain])
         * and nothing is sent. The sync's address and password used to be the current login's
         * while its token was the first one's: a switch mid-sync sent A's token to B's address.
         */
        @JvmStatic
        @JvmOverloads
        fun forLogin(serverId: String, user: String, client: OkHttpClient = SubsonicHttpClient.nativeUiClient): NativeApi =
            NativeApi(
                client = client,
                baseUrl = { if (isInUse(serverId, user)) Preferences.getInUseServerAddress() else null },
                credentials = { if (isInUse(serverId, user)) Preferences.getPassword()?.let { Credentials(user, it) } else null },
                tokens = PreferencesTokenStore(serverId, user),
                subsonicParams = { if (isInUse(serverId, user)) App.getSubsonicClientInstance(false).params else emptyMap() },
                serverVersion = { Preferences.getServerVersion() },
            )

        /** Whether [serverId]'s [user] is the login in use. */
        @JvmStatic
        fun isInUse(serverId: String, user: String): Boolean =
            Preferences.getServerId() == serverId && Preferences.getUser() == user
    }
}
