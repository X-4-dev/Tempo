package com.cappielloantonio.tempo.navidrome

import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.library.db.LibraryRow
import com.cappielloantonio.tempo.smartplaylist.PlaylistChanges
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
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.FilterReader
import java.io.IOException
import java.io.Reader
import java.net.SocketTimeoutException

class Credentials(val user: String, val password: String)

/**
 * Navidrome's native API (`/auth/login`, `/api/...`), used by the library sync only, plus the two
 * Subsonic calls the sync needs (`getScanStatus`, `getMusicFolders`). Blocking: call it off the
 * main thread.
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

    fun songs(start: Int, end: Int, albumIds: List<String> = emptyList()): NativePage<SongItem> =
        listing(paged("api/song", start, end).ids("album_id", albumIds).build(), NativeParser::songs)

    /** The songs the user rated, by id (9–37 s a page on a large library, sometimes past 60 s: background only). */
    fun ratedSongs(start: Int, end: Int): NativePage<SongItem> =
        listing(
            paged("api/song", start, end).addQueryParameter("has_rating", "true")
                .addQueryParameter("_sort", "id").addQueryParameter("_order", "ASC").build(),
            NativeParser::songs,
        )

    // ---- Smart playlists (spec 2026-10-21 §3) ----------------------------------------------------

    /**
     * The smart playlists the user can see, by name: every playlist, keeping those whose rules hold a
     * condition group. Never sends `smart`: Navidrome's filter of that name selects the ordinary ones,
     * whatever its value (handoff/SMART_PLAYLISTS.md).
     */
    fun smartPlaylists(): List<SmartPlaylistRow> {
        val url = url("api/playlist").addQueryParameter("_sort", "name").addQueryParameter("_order", "ASC").build()
        val rows = json(api(Request.Builder().url(url)), url.encodedPath) as? JsonArray ?: throw changed("api/playlist didn't answer a list")
        return rows.mapNotNull { row ->
            val rules = (row as? JsonObject)?.get("rules") as? JsonObject
            if (rules != null && (rules.has("all") || rules.has("any"))) playlistRow(row.asJsonObject) else null
        }
    }

    fun playlist(id: String): SmartPlaylistRow {
        val url = url("api/playlist").addPathSegment(id).build()
        val row = json(api(Request.Builder().url(url)), url.encodedPath) as? JsonObject ?: throw changed("api/playlist/{id} didn't answer a playlist")
        return playlistRow(row)
    }

    /** Creates a smart playlist owned by the signed-in user; answers its id. */
    fun createPlaylist(name: String, public: Boolean, rules: JsonObject): String {
        val body = JsonObject().apply {
            addProperty("name", name)
            addProperty("public", public)
            add("rules", rules)
        }
        val url = url("api/playlist").build()
        val answer = json(api(Request.Builder().url(url).post(jsonBody(body)), write = true), url.encodedPath)
        return (answer as? JsonObject)?.get("id")?.takeUnless { it.isJsonNull }?.asString ?: throw changed("api/playlist answered a create without an id")
    }

    /** Sends only the fields [changes] sets: the server leaves the others as they are. */
    fun updatePlaylist(id: String, changes: PlaylistChanges) {
        val body = JsonObject().apply {
            changes.name?.let { addProperty("name", it) }
            changes.public?.let { addProperty("public", it) }
            changes.rules?.let { add("rules", it) }
        }
        api(Request.Builder().url(url("api/playlist").addPathSegment(id).build()).put(jsonBody(body)), write = true).close()
    }

    fun deletePlaylist(id: String) {
        api(Request.Builder().url(url("api/playlist").addPathSegment(id).build()).delete(), write = true).close()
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
        )
    }

    /**
     * [body] typed exactly `application/json`: from a String OkHttp adds "; charset=utf-8", and
     * Navidrome then takes a create for an M3U import (emulator pass 2026-10-21).
     */
    private fun jsonBody(body: JsonObject): RequestBody = body.toString().toByteArray(Charsets.UTF_8).toRequestBody(JSON)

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
        return ScanState(lastScan, scanning)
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

    private fun <T> listing(url: HttpUrl, parse: (Reader, Int) -> NativePage<T>): NativePage<T> {
        api(Request.Builder().url(url)).use { response ->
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
     * body); answers a 2xx response. A refused [write] (4xx) is [NativeApiException.Refused].
     */
    private fun api(request: Request.Builder, write: Boolean = false): Response {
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
        if (write && response.code in 400..499) {
            val reason = errorText(response)
            response.close()
            throw NativeApiException.Refused(response.code, reason)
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
    private fun subsonic(method: String): JsonObject {
        val url = url("rest/$method").apply { subsonicParams().forEach { (name, value) -> addQueryParameter(name, value) } }.build()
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
        private const val MAX_REDIRECTS = 3
        private val JSON = "application/json".toMediaType()
        private val gson = Gson()

        /**
         * A client for the signed-in server and user, for smart playlists: as the library sync's, but
         * not in the background lane, since someone is waiting on it. Null without a login.
         */
        @JvmStatic
        fun forCurrentLogin(): NativeApi? {
            val serverId = Preferences.getServerId() ?: return null
            val user = Preferences.getUser() ?: return null
            return NativeApi(
                client = SubsonicHttpClient.nativeUiClient,
                baseUrl = { Preferences.getInUseServerAddress() },
                credentials = { Preferences.getPassword()?.let { Credentials(user, it) } },
                tokens = PreferencesTokenStore(serverId, user),
                subsonicParams = { App.getSubsonicClientInstance(false).params },
                serverVersion = { Preferences.getServerVersion() },
            )
        }
    }
}
