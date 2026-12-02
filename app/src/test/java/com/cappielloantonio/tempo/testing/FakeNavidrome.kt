package com.cappielloantonio.tempo.testing

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * Stands in for a Navidrome server's native API (and the two Subsonic calls the sync makes), on a
 * MockWebServer. Rows start from the responses recorded from the owner's server
 * (`src/test/resources/navidrome/`), so they carry every field a real one does: lyrics, tags,
 * participants, MusicBrainz ids. Listings are served in list order (the server's "default order"),
 * sliced by `_start`/`_end`, with `X-Total-Count`.
 */
class FakeNavidrome : AutoCloseable {
    private val server = MockWebServer()

    /** Served under this path, as a server behind a reverse proxy at `https://host/nd/` is. */
    @Volatile var pathPrefix: String = ""

    val baseUrl: String get() = server.url(pathPrefix).toString().trimEnd('/')

    @Volatile var lastScan: String = "2026-10-11T21:50:03.085972352Z"
    @Volatile var scanning: Boolean = false
    /** AudioMuse import state (spec 2026-11-09 §4.2); [lastImport] null leaves both fields out, as an older server. */
    @Volatile var importing: Boolean = false
    @Volatile var lastImport: String? = null
    @Volatile var musicFolders: List<Pair<Int, String>> = listOf(1 to "Music")

    val songs: MutableList<JsonObject> = Collections.synchronizedList(mutableListOf())
    val albums: MutableList<JsonObject> = Collections.synchronizedList(mutableListOf())
    val artists: MutableList<JsonObject> = Collections.synchronizedList(mutableListOf())
    val genres: MutableList<JsonObject> = Collections.synchronizedList(mutableListOf())
    /** `/api/artistdata` rows, served by id as the server orders them. */
    val artistData: MutableList<JsonObject> = Collections.synchronizedList(mutableListOf())
    /** False for a server without the artist data listing (production before the fork's fill): 404. */
    @Volatile var artistDataListed: Boolean = true
    /** The AudioMuse listings (§4.3), served by id; `changedSince` is "at or after". */
    val songTags: MutableList<JsonObject> = Collections.synchronizedList(mutableListOf())
    val artistSoundsLike: MutableList<JsonObject> = Collections.synchronizedList(mutableListOf())
    val albumSoundsLike: MutableList<JsonObject> = Collections.synchronizedList(mutableListOf())
    val songSameAudio: MutableList<JsonObject> = Collections.synchronizedList(mutableListOf())
    /** `/api/audiogenretree`'s answer (spec 2026-11-22 §3); null: a server without it (404). */
    @Volatile var genreTree: JsonObject? = null
    /** Paths that answer 404, as a server without that listing does. */
    val unlisted: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    /** Playlists as `/api/playlist` lists them, ordinary (`rules` null) and smart. */
    val playlists: MutableList<JsonObject> = Collections.synchronizedList(mutableListOf())
    /** The `ownerName` a created playlist gets. */
    @Volatile var signedInAs: String = "test"
    /** Subsonic `getUser`'s `adminRole` for the signed-in user. */
    @Volatile var admin: Boolean = false

    /** The token logins hand out and every answer renews to. */
    @Volatile var token: String = "test-token"
    @Volatile var acceptLogin: Boolean = true
    /** Every /api request is refused with 401, whatever its token. */
    @Volatile var rejectTokens: Boolean = false
    /** At most this many rows per answer, as a server capping page sizes would. */
    @Volatile var pageCap: Int? = null
    /** Added to a path's `X-Total-Count` (a total that disagrees with the rows served). */
    val extraTotal: MutableMap<String, Int> = Collections.synchronizedMap(mutableMapOf())
    /** Each answer waits this long first, so requests overlap visibly. */
    @Volatile var answerDelayMs: Long = 0

    private val issuedTokens = Collections.synchronizedSet(mutableSetOf<String>())
    private val oneShots = Collections.synchronizedList(mutableListOf<Pair<String, (RecordedRequest) -> MockResponse?>>())
    private val strip = Collections.synchronizedList(mutableListOf<Pair<String, String>>())
    private val hooks = Collections.synchronizedMap(mutableMapOf<String, (RecordedRequest) -> Unit>())
    private val recorded = Collections.synchronizedList(mutableListOf<RecordedRequest>())
    private val inFlight = AtomicInteger()
    private val peak = AtomicInteger()
    @Volatile private var expireOnce = false

    val requests: List<RecordedRequest> get() = synchronized(recorded) { recorded.toList() }

    /** Requests to this path (without [pathPrefix]), oldest first. */
    fun requests(path: String): List<RecordedRequest> = requests.filter { pathOf(it) == path }

    /** The most requests the server was answering at once. */
    val maxConcurrent: Int get() = peak.get()

    private val songTemplate = template("songs.json")
    private val albumTemplate = template("albums.json")
    private val artistTemplate = template("artists.json")

    init {
        issuedTokens += token
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                recorded += request
                val now = inFlight.incrementAndGet()
                peak.accumulateAndGet(now) { a, b -> maxOf(a, b) }
                try {
                    if (answerDelayMs > 0) Thread.sleep(answerDelayMs)
                    hooks[pathOf(request)]?.invoke(request)
                    return answer(request)
                } finally {
                    inFlight.decrementAndGet()
                }
            }
        }
        server.start()
    }

    override fun close() {
        server.close()
        // Idle connections and their threads would otherwise outlive the test, holding what it built
        // (a Robolectric screen with them: the suite ran out of 2 GB, 2026-10-21)
        synchronized(clients) {
            clients.forEach {
                it.dispatcher.executorService.shutdown()
                it.connectionPool.evictAll()
            }
            clients.clear()
        }
    }

    private val clients = mutableListOf<okhttp3.OkHttpClient>()

    /** A native API client for this server, signed in as [user]; shut down when the server closes. */
    fun nativeApi(user: String = "test", password: String = "test"): com.cappielloantonio.tempo.navidrome.NativeApi {
        val client = com.cappielloantonio.tempo.subsonic.SubsonicHttpClient.nativeClient(
            com.cappielloantonio.tempo.subsonic.SubsonicHttpClient.connections(), com.cappielloantonio.tempo.subsonic.BackgroundLane()
        )
        synchronized(clients) { clients += client }
        return com.cappielloantonio.tempo.navidrome.NativeApi(
            client = client,
            baseUrl = { baseUrl },
            credentials = { com.cappielloantonio.tempo.navidrome.Credentials(user, password) },
            tokens = object : com.cappielloantonio.tempo.navidrome.TokenStore {
                @Volatile private var token: String? = null
                override fun get(): String? = token
                override fun set(token: String?) {
                    this.token = token
                }
            },
            subsonicParams = { emptyMap() },
            serverVersion = { "dev" },
        )
    }

    // ---- Rows ----------------------------------------------------------------------------------

    fun song(
        id: String,
        albumId: String,
        title: String = "T$id",
        genres: List<Pair<String, String>> = emptyList(),
        missing: Boolean = false,
        disc: Int = 1,
        moods: List<String> = emptyList(),
        vocals: String? = null,
        instruments: List<String> = emptyList(),
        audioGenres: List<String> = emptyList(),
    ): JsonObject =
        songTemplate.deepCopy().apply {
            val tags = getAsJsonObject("tags") ?: JsonObject().also { add("tags", it) }
            if (instruments.isNotEmpty()) tags.add("instrument", JsonArray().apply { instruments.forEach(::add) })
            if (audioGenres.isNotEmpty()) tags.add("audiogenre", JsonArray().apply { audioGenres.forEach(::add) })
            if (moods.isNotEmpty()) tags.add("mood", JsonArray().apply { moods.forEach(::add) })
            if (vocals != null) tags.add("vocals", JsonArray().apply { add(vocals) })
            addProperty("id", id)
            addProperty("albumId", albumId)
            addProperty("title", title)
            addProperty("orderTitle", title.lowercase())
            addProperty("discNumber", disc)
            addProperty("missing", missing)
            add("genres", refs(genres))
            if (genres.isEmpty()) remove("genre") else addProperty("genre", genres.first().second)
        }

    fun album(id: String, name: String = "A$id", artistId: String = "ar1", importedAt: String = "2026-10-01T00:00:00Z", missing: Boolean = false, genres: List<Pair<String, String>> = emptyList()): JsonObject =
        albumTemplate.deepCopy().apply {
            addProperty("id", id)
            addProperty("name", name)
            addProperty("orderAlbumName", name.lowercase())
            addProperty("albumArtistId", artistId)
            addProperty("albumArtist", "R$artistId")
            addProperty("importedAt", importedAt)
            addProperty("missing", missing)
            add("genres", refs(genres))
            if (genres.isEmpty()) remove("genre") else addProperty("genre", genres.first().second)
            add("participants", JsonObject().apply { add("albumartist", refs(listOf(artistId to "R$artistId"))) })
        }

    fun artist(id: String, name: String = "R$id"): JsonObject =
        artistTemplate.deepCopy().apply {
            addProperty("id", id)
            addProperty("name", name)
            addProperty("orderArtistName", name.lowercase())
        }

    /** An `/api/artistdata` row as the server sends it (archive/handoff/OFFLINE_ARTIST_DATA.md 5.2): "" for no bio. */
    fun artistData(
        id: String,
        bio: String = "",
        similarIds: List<String> = emptyList(),
        topSongIds: List<String> = emptyList(),
        changedAt: String = "2026-10-23T13:03:37.650716544Z",
    ): JsonObject = JsonObject().apply {
        addProperty("id", id)
        addProperty("biography", bio)
        add("similarIds", JsonArray().apply { similarIds.forEach(::add) })
        add("topSongIds", JsonArray().apply { topSongIds.forEach(::add) })
        addProperty("changedAt", changedAt)
        addProperty("fetchedAt", changedAt)
    }

    /** An `/api/songtags` row (§4.3). */
    fun songTags(
        id: String, moods: List<String>, vocals: String?, bpm: Int?, changedAt: String,
        instruments: List<String> = emptyList(), audioGenres: List<String> = emptyList(),
    ): JsonObject = JsonObject().apply {
        addProperty("id", id)
        add("instruments", JsonArray().apply { instruments.forEach(::add) })
        add("audioGenres", JsonArray().apply { audioGenres.forEach(::add) })
        add("moods", JsonArray().apply { moods.forEach(::add) })
        if (vocals == null) add("vocals", com.google.gson.JsonNull.INSTANCE) else addProperty("vocals", vocals)
        if (bpm == null) add("bpm", com.google.gson.JsonNull.INSTANCE) else addProperty("bpm", bpm)
        addProperty("changedAt", changedAt)
    }

    /** An `/api/audiogenretree` answer: nodes as (name, parent, promoted), levels from the parents. */
    fun genreTree(changedAt: String?, vararg nodes: Triple<String, String?, Boolean>): JsonObject = JsonObject().apply {
        if (changedAt == null) add("changedAt", com.google.gson.JsonNull.INSTANCE) else addProperty("changedAt", changedAt)
        val levels = HashMap<String, Int>()
        add("nodes", JsonArray().apply {
            for ((name, parent, promoted) in nodes) {
                val level = if (parent == null) 1 else levels.getValue(parent) + 1
                levels[name] = level
                add(JsonObject().apply {
                    addProperty("name", name)
                    if (parent == null) add("parent", com.google.gson.JsonNull.INSTANCE) else addProperty("parent", parent)
                    addProperty("level", level)
                    addProperty("promoted", promoted)
                })
            }
        })
    }

    /** An `/api/artistsoundslike` or `/api/albumsoundslike` row; `[]` for a tombstone. */
    fun soundsLike(id: String, ids: List<String>, changedAt: String): JsonObject = JsonObject().apply {
        addProperty("id", id)
        add("soundsLike", JsonArray().apply { ids.forEach(::add) })
        addProperty("changedAt", changedAt)
    }

    /** An `/api/songsameaudio` row; `[]` for a tombstone. */
    fun sameAudio(id: String, ids: List<String>, changedAt: String): JsonObject = JsonObject().apply {
        addProperty("id", id)
        add("sameAudio", JsonArray().apply { ids.forEach(::add) })
        addProperty("changedAt", changedAt)
    }

    fun genre(id: String, name: String): JsonObject = JsonObject().apply {
        addProperty("id", id)
        addProperty("name", name)
    }

    /** A playlist row with the fields the server sends (archive/handoff/SMART_PLAYLISTS.md); [rules] null for an ordinary one. */
    fun playlist(
        id: String,
        name: String,
        rules: JsonObject?,
        owner: String = signedInAs,
        path: String = "",
        public: Boolean = false,
        songCount: Int = 0,
        comment: String = "",
        sync: Boolean = false,
    ): JsonObject = JsonObject().apply {
        addProperty("id", id)
        addProperty("name", name)
        addProperty("comment", comment)
        addProperty("songCount", songCount)
        addProperty("ownerName", owner)
        addProperty("ownerId", "u-$owner")
        addProperty("public", public)
        addProperty("path", path)
        addProperty("sync", sync)
        add("rules", rules?.deepCopy() ?: com.google.gson.JsonNull.INSTANCE)
        add("evaluatedAt", com.google.gson.JsonNull.INSTANCE)
    }

    // ---- Failures ------------------------------------------------------------------------------

    /** The next request to [path] answers [code] with [body], as a refused write does (`{"error": "…"}`). */
    fun refuseNext(path: String, code: Int, body: String) {
        oneShots += path to { _ -> MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").addHeader("X-Nd-Authorization", token).body(body).build() }
    }

    /** The next /api request is refused with 401, as an expired token is. */
    fun expireTokenOnce() {
        expireOnce = true
    }

    /** The next request to [path] answers [code] with no body. */
    fun failNext(path: String, code: Int) {
        oneShots += path to { _ -> MockResponse.Builder().code(code).addHeader("X-Nd-Authorization", token).build() }
    }

    /** Requests to [path] are answered as usual [answered] times, then the next one answers [code] with no body. */
    fun failLater(path: String, answered: Int, code: Int) {
        if (answered == 0) return failNext(path, code)
        oneShots += path to { request ->
            answer(request).also { failLater(path, answered - 1, code) }
        }
    }

    /** The next request to [path] answers 200 with its body cut off mid-array. */
    fun cutOffNext(path: String) {
        oneShots += path to { request ->
            val full = answer(request)
            val body = okio.Buffer().also { full.body!!.writeTo(it) }.readUtf8()
            full.newBuilder().body(body.substring(0, body.length / 2)).build()
        }
    }

    /** The next request to [path] loses its connection partway through the body. */
    fun disconnectMidBodyNext(path: String) {
        oneShots += path to { request ->
            answer(request).newBuilder().onResponseBody(mockwebserver3.SocketEffect.ShutdownConnection).build()
        }
    }

    /** The next answer to [path] comes without its `X-Total-Count`. */
    fun noTotalNext(path: String) {
        oneShots += path to { request -> answer(request).newBuilder().removeHeader("X-Total-Count").build() }
    }

    /** The next answer to [path] has [field] removed from every row. */
    fun stripFieldNext(path: String, field: String) {
        strip += path to field
    }

    /** The next request to [path] is redirected with [code] to [location]. */
    fun redirectNext(path: String, code: Int, location: String) {
        oneShots += path to { _ -> MockResponse.Builder().code(code).addHeader("Location", location).build() }
    }

    /** Runs [hook] before each answer to [path] (e.g. to move lastScan, or to block). */
    fun beforeAnswer(path: String, hook: (RecordedRequest) -> Unit) {
        hooks[path] = hook
    }

    // ---- Serving -------------------------------------------------------------------------------

    private fun pathOf(request: RecordedRequest): String =
        request.url.encodedPath.removePrefix(pathPrefix.trimEnd('/'))

    private fun answer(request: RecordedRequest): MockResponse {
        val path = pathOf(request)
        takeOneShot(path)?.let { shot -> shot(request)?.let { return it } }

        return when {
            path == "/auth/login" -> login()
            path.startsWith("/api/") -> api(request, path)
            path == "/rest/getScanStatus" -> json(
                """{"subsonic-response":{"status":"ok","version":"1.16.1","type":"navidrome","serverVersion":"0.58.0","openSubsonic":true,""" +
                    """"scanStatus":{"scanning":$scanning,"count":${songs.size},"folderCount":1,"lastScan":${Gson().toJson(lastScan)},"scanType":"quick"""" +
                    (if (lastImport != null || importing) ""","importing":$importing""" else "") +
                    (lastImport?.let { ""","lastImport":${Gson().toJson(it)}""" } ?: "") + "}}}"
            )
            path == "/rest/getMusicFolders" -> json(
                """{"subsonic-response":{"status":"ok","version":"1.16.1","type":"navidrome","serverVersion":"0.58.0","openSubsonic":true,""" +
                    """"musicFolders":{"musicFolder":${Gson().toJson(musicFolders.map { mapOf("id" to it.first, "name" to it.second) })}}}}"""
            )
            path == "/rest/getUser" -> json(
                """{"subsonic-response":{"status":"ok","version":"1.16.1","type":"navidrome","serverVersion":"0.58.0","openSubsonic":true,""" +
                    """"user":{"username":${Gson().toJson(request.url.queryParameter("username"))},"adminRole":$admin,"streamRole":true,"playlistRole":true}}}"""
            )
            else -> MockResponse.Builder().code(404).build()
        }
    }

    private fun takeOneShot(path: String): ((RecordedRequest) -> MockResponse?)? = synchronized(oneShots) {
        val index = oneShots.indexOfFirst { it.first == path }
        if (index < 0) null else oneShots.removeAt(index).second
    }

    private fun login(): MockResponse {
        if (!acceptLogin) return MockResponse.Builder().code(401).body("""{"error":"Invalid username or password"}""").build()
        issuedTokens += token
        val body = template("login.json", array = false).apply { addProperty("token", token) }
        return json(body.toString())
    }

    private fun api(request: RecordedRequest, path: String): MockResponse {
        val bearer = request.headers["x-nd-authorization"]?.removePrefix("Bearer ")
        if (rejectTokens || bearer == null || bearer !in issuedTokens || expireOnce.also { expireOnce = false }) {
            return MockResponse.Builder().code(401).body("""{"error":"Unauthorized"}""").build()
        }
        issuedTokens += token
        if (path == "/api/playlist" || path.startsWith("/api/playlist/")) return playlistApi(request, path)
        if (path in unlisted) return MockResponse.Builder().code(404).addHeader("X-Nd-Authorization", token).build()

        if (path == "/api/audiogenretree") {
            val tree = genreTree ?: return MockResponse.Builder().code(404).addHeader("X-Nd-Authorization", token).build()
            return MockResponse.Builder().code(200).addHeader("X-Nd-Authorization", token).addHeader("Content-Type", "application/json").body(tree.toString()).build()
        }
        val url = request.url
        var rows: List<JsonObject> = when (path) {
            "/api/song" -> synchronized(songs) { songs.toList() }
            "/api/album" -> synchronized(albums) { albums.toList() }
            "/api/artist" -> synchronized(artists) { artists.toList() }
            "/api/genre" -> synchronized(genres) { genres.toList() }
            "/api/artistdata" -> {
                if (!artistDataListed) return MockResponse.Builder().code(404).addHeader("X-Nd-Authorization", token).build()
                val since = url.queryParameter("changedSince")?.let(java.time.Instant::parse)
                synchronized(artistData) { artistData.toList() }.sortedBy { it["id"].asString }
                    .filter { since == null || !java.time.Instant.parse(it["changedAt"].asString).isBefore(since) }
            }
            "/api/songtags" -> changedSince(songTags, url)
            "/api/artistsoundslike" -> changedSince(artistSoundsLike, url)
            "/api/albumsoundslike" -> changedSince(albumSoundsLike, url)
            "/api/songsameaudio" -> changedSince(songSameAudio, url)
            else -> return MockResponse.Builder().code(404).build()
        }

        val albumIds = url.queryParameterValues("album_id").filterNotNull()
        if (albumIds.isNotEmpty()) rows = rows.filter { it["albumId"].asString in albumIds }
        val ids = url.queryParameterValues("id").filterNotNull()
        if (ids.isNotEmpty()) rows = rows.filter { it["id"].asString in ids }
        if (url.queryParameter("_sort") == "importedAt" && url.queryParameter("_order") == "DESC") {
            rows = rows.sortedByDescending { it["importedAt"].asString }
        }
        if (url.queryParameter("has_rating") == "true") rows = rows.filter { (it["rating"]?.takeUnless { r -> r.isJsonNull }?.asInt ?: 0) > 0 }
        if (url.queryParameter("_sort") == "id") rows = rows.sortedBy { it["id"].asString }

        val total = rows.size + (extraTotal[path] ?: 0)
        val start = url.queryParameter("_start")?.toInt() ?: 0
        var end = url.queryParameter("_end")?.toInt() ?: rows.size
        pageCap?.let { end = minOf(end, start + it) }
        val page = rows.subList(minOf(start, rows.size), minOf(maxOf(end, start), rows.size)).map { it.deepCopy() }

        synchronized(strip) {
            strip.filter { it.first == path }.forEach { (_, field) -> page.forEach { row -> row.remove(field) } }
            strip.removeAll { it.first == path }
        }

        return json(JsonArray().apply { page.forEach(::add) }.toString(), total)
    }

    /** A listing's rows by id, those changed at or after `changedSince` when it's given. */
    private fun changedSince(rows: MutableList<JsonObject>, url: okhttp3.HttpUrl): List<JsonObject> {
        val since = url.queryParameter("changedSince")?.let { java.time.OffsetDateTime.parse(it).toInstant() }
        return synchronized(rows) { rows.toList() }.sortedBy { it["id"].asString }
            .filter { since == null || !java.time.OffsetDateTime.parse(it["changedAt"].asString).toInstant().isBefore(since) }
    }

    /** `/api/playlist` as Navidrome answers it: the list, and one playlist by id (Tempo never writes them). */
    private fun playlistApi(request: RecordedRequest, path: String): MockResponse {
        if (path == "/api/playlist") {
            var rows = synchronized(playlists) { playlists.map { it.deepCopy() } }
            // As the real server: any `smart` value selects the ordinary playlists (archive/handoff/SMART_PLAYLISTS.md)
            if (request.url.queryParameter("smart") != null) rows = rows.filter { it["rules"].isJsonNull }
            return json(JsonArray().apply { rows.forEach(::add) }.toString(), rows.size)
        }

        val id = path.removePrefix("/api/playlist/")
        val row = synchronized(playlists) { playlists.firstOrNull { it["id"].asString == id } }
            ?: return MockResponse.Builder().code(404).addHeader("X-Nd-Authorization", token).body("""{"error":"playlist not found"}""").build()
        return json(row.toString())
    }

    private fun json(body: String, total: Int? = null): MockResponse =
        MockResponse.Builder()
            .addHeader("Content-Type", "application/json")
            .addHeader("X-Nd-Authorization", token)
            .apply { if (total != null) addHeader("X-Total-Count", total) }
            .body(body)
            .build()

    private fun refs(pairs: List<Pair<String, String>>): JsonArray = JsonArray().apply {
        pairs.forEach { (id, name) -> add(JsonObject().apply { addProperty("id", id); addProperty("name", name) }) }
    }

    companion object {
        /** A recorded response under `src/test/resources/navidrome/`, as text. */
        @JvmStatic
        fun resource(name: String): String =
            FakeNavidrome::class.java.getResourceAsStream("/navidrome/$name")!!.bufferedReader().use { it.readText() }

        private fun template(name: String, array: Boolean = true): JsonObject {
            val parsed = JsonParser.parseString(resource(name))
            return if (array) parsed.asJsonArray[0].asJsonObject else parsed.asJsonObject
        }
    }
}
