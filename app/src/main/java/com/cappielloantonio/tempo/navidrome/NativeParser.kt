package com.cappielloantonio.tempo.navidrome

import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.GenreRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.IOException
import java.io.Reader

/**
 * Reads the native listings one row at a time with Gson's [JsonReader], keeping only the fields
 * the local library stores; everything else (lyrics, tags, MusicBrainz ids, other participants)
 * is skipped unread. A page that doesn't parse, or a row without a required field, fails with
 * [NativeApiException.ResponseChanged]; a [TransportFailure] from the reader passes through.
 */
object NativeParser {
    fun songs(reader: Reader, total: Int): NativePage<SongItem> = page(reader, total, ::song)

    fun albums(reader: Reader, total: Int): NativePage<AlbumItem> = page(reader, total, ::album)

    fun artists(reader: Reader, total: Int): NativePage<ArtistItem> = page(reader, total, ::artist)

    fun genres(reader: Reader, total: Int): NativePage<GenreItem> = page(reader, total, ::genre)

    fun artistData(reader: Reader, total: Int): NativePage<ArtistDataItem> = page(reader, total, ::artistData)

    /** A row read: its id, whether the server lists it as missing, and the item (null if missing). */
    private class Parsed<T>(val id: String?, val missing: Boolean, val build: () -> T)

    private fun <T> page(reader: Reader, total: Int, row: (JsonReader) -> Parsed<T>): NativePage<T> {
        val items = ArrayList<T>()
        val missing = ArrayList<String>()
        try {
            val json = JsonReader(reader)
            json.beginArray()
            while (json.hasNext()) {
                val parsed = row(json)
                val id = parsed.id ?: throw changed("a row without id")
                if (parsed.missing) missing += id else items += parsed.build()
            }
            json.endArray()
        } catch (e: IOException) {
            throw changed(e.toString())
        } catch (e: IllegalStateException) {
            throw changed(e.toString())
        } catch (e: NumberFormatException) {
            throw changed(e.toString())
        }
        return NativePage(items, missing, total)
    }

    private fun changed(detail: String) = NativeApiException.ResponseChanged(null, detail)

    private fun song(json: JsonReader): Parsed<SongItem> {
        val row = SongRow()
        var albumId: String? = null
        var title: String? = null
        var genres: List<GenreRef> = emptyList()
        val facts = FactsBuilder()
        var missing = false
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "id" -> row.id = text(json) ?: ""
                "title" -> title = text(json)
                "bpm" -> facts.bpm = intOrNull(json)
                "originalYear" -> facts.originalYear = int(json)
                "compilation" -> facts.compilation = bool(json)
                "playCount" -> facts.playCount = long(json)
                "playDate" -> facts.playDate = NativeRules.epochMillis(text(json))
                "rating" -> facts.rating = int(json)
                "starred" -> facts.starred = bool(json)
                "starredAt" -> facts.starredAt = NativeRules.epochMillis(text(json))
                "mbzAlbumType" -> facts.mbzAlbumType = text(json)
                "tags" -> songTags(json, facts)
                "participants" -> songParticipants(json, facts)
                "albumId" -> albumId = text(json)
                "album" -> row.album = text(json)
                "artist" -> row.artist = text(json)
                "artistId" -> row.artistId = text(json)
                "albumArtistId" -> row.albumArtistId = text(json)
                "trackNumber" -> row.track = int(json)
                "discNumber" -> row.disc = int(json)
                "year" -> row.year = int(json)
                "duration" -> row.duration = seconds(json)
                "bitRate" -> row.bitRate = int(json)
                "sampleRate" -> row.sampleRate = int(json)
                "bitDepth" -> row.bitDepth = int(json)
                "channels" -> row.channels = int(json)
                "suffix" -> row.suffix = text(json)
                "contentType" -> row.contentType = text(json)
                "size" -> row.size = long(json)
                "path" -> row.path = text(json)
                "orderTitle" -> row.sortTitle = text(json)
                "rgTrackGain" -> row.rgTrackGain = double(json)
                "rgTrackPeak" -> row.rgTrackPeak = double(json)
                "rgAlbumGain" -> row.rgAlbumGain = double(json)
                "rgAlbumPeak" -> row.rgAlbumPeak = double(json)
                "genre" -> row.genre = text(json)
                "createdAt" -> row.createdAt = NativeRules.epochMillis(text(json))
                "genres" -> genres = genreRefs(json)
                "libraryId" -> row.libraryId = intOrNull(json)
                "missing" -> missing = bool(json)
                else -> json.skipValue()
            }
        }
        json.endObject()
        return Parsed(row.id.ifEmpty { null }, missing) {
            row.title = title ?: throw changed("song ${row.id} without title")
            row.albumId = albumId ?: throw changed("song ${row.id} without albumId")
            row.coverArt = NativeRules.songCover(row.albumId!!, row.disc)
            row.contentType = NativeRules.contentType(row.suffix, row.contentType)
            SongItem(row, genres, facts.build())
        }
    }

    private fun album(json: JsonReader): Parsed<AlbumItem> {
        val row = AlbumRow()
        var name: String? = null
        var genres: List<GenreRef> = emptyList()
        var albumArtists: List<ArtistRef> = emptyList()
        var imageHash: String? = null
        var missing = false
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "id" -> row.id = text(json) ?: ""
                "name" -> name = text(json)
                "orderAlbumName" -> row.sortName = text(json)
                "albumArtistId" -> row.albumArtistId = text(json)
                "albumArtist" -> row.albumArtist = text(json)
                "orderAlbumArtistName" -> row.albumArtistSort = text(json)
                "minYear" -> row.minYear = int(json)
                "maxYear" -> row.maxYear = int(json)
                "date" -> row.date = text(json)
                "songCount" -> row.songCount = int(json)
                "duration" -> row.duration = seconds(json)
                "mbzAlbumType" -> row.releaseType = text(json)
                "compilation" -> row.compilation = bool(json)
                "imageHash" -> imageHash = text(json)
                "importedAt" -> row.importedAt = NativeRules.epochMillis(text(json))
                "createdAt" -> row.createdAt = NativeRules.epochMillis(text(json))
                "libraryId" -> row.libraryId = intOrNull(json)
                "genre" -> row.genre = text(json)
                "genres" -> genres = genreRefs(json)
                "participants" -> albumArtists = albumArtistsOf(json)
                "rating" -> row.rating = int(json)
                "missing" -> missing = bool(json)
                else -> json.skipValue()
            }
        }
        json.endObject()
        return Parsed(row.id.ifEmpty { null }, missing) {
            row.name = name ?: throw changed("album ${row.id} without name")
            row.coverArt = NativeRules.albumCover(row.id, imageHash)
            AlbumItem(row, genres, albumArtists)
        }
    }

    private fun artist(json: JsonReader): Parsed<ArtistItem> {
        val row = ArtistRow()
        var name: String? = null
        var imageHash: String? = null
        var missing = false
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "id" -> row.id = text(json) ?: ""
                "name" -> name = text(json)
                "orderArtistName" -> row.sortName = text(json)
                "libraryId" -> row.libraryId = intOrNull(json)
                "imageHash" -> imageHash = text(json)
                "stats" -> albumArtistStats(json, row)
                "missing" -> missing = bool(json)
                else -> json.skipValue()
            }
        }
        json.endObject()
        return Parsed(row.id.ifEmpty { null }, missing) {
            row.name = name ?: throw changed("artist ${row.id} without name")
            row.coverArt = NativeRules.artistCover(row.id, imageHash)
            ArtistItem(row)
        }
    }

    private fun genre(json: JsonReader): Parsed<GenreItem> {
        val row = GenreRow()
        var name: String? = null
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "id" -> row.id = text(json) ?: ""
                "name" -> name = text(json)
                else -> json.skipValue()
            }
        }
        json.endObject()
        return Parsed(row.id.ifEmpty { null }, false) {
            row.name = name ?: throw changed("genre ${row.id} without name")
            GenreItem(row)
        }
    }

    /** An `/api/artistdata` row; the server sends "" for no bio, kept as null. */
    private fun artistData(json: JsonReader): Parsed<ArtistDataItem> {
        var id: String? = null
        var biography: String? = null
        var similarIds: List<String> = emptyList()
        var topSongIds: List<String> = emptyList()
        var changedAt = 0L
        var fetchedAt: Long? = null
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "id" -> id = text(json)
                "biography" -> biography = text(json)?.takeIf { it.isNotBlank() }
                "similarIds" -> similarIds = strings(json)
                "topSongIds" -> topSongIds = strings(json)
                "changedAt" -> changedAt = NativeRules.epochMillis(text(json))
                "fetchedAt" -> fetchedAt = text(json)?.let(NativeRules::epochMillis)
                else -> json.skipValue()
            }
        }
        json.endObject()
        return Parsed(id?.ifEmpty { null }, false) {
            ArtistDataItem(id!!, biography, similarIds, topSongIds, changedAt, fetchedAt)
        }
    }

    /** A song's rule fields as they're read; the album type is `tags.releasetype`, else `mbzAlbumType`. */
    private class FactsBuilder {
        var bpm: Int? = null
        var originalYear = 0
        var compilation = false
        var playCount = 0L
        var playDate = 0L
        var rating = 0
        var starred = false
        var starredAt = 0L
        var moods: List<String> = emptyList()
        var releaseTypes: List<String> = emptyList()
        var mbzAlbumType: String? = null
        var artists: List<ArtistRef> = emptyList()
        var albumArtists: List<ArtistRef> = emptyList()

        fun build() = SongFacts(
            bpm, originalYear, compilation, playCount, playDate, rating, starred, starredAt, moods,
            releaseTypes.ifEmpty { listOfNotNull(mbzAlbumType?.takeIf { it.isNotBlank() }) },
            artists, albumArtists,
        )
    }

    /** `tags`: only `mood` and `releasetype`, each a list of strings. */
    private fun songTags(json: JsonReader, facts: FactsBuilder) {
        if (json.peek() == JsonToken.NULL) return json.nextNull()
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "mood" -> facts.moods = strings(json)
                "releasetype" -> facts.releaseTypes = strings(json)
                else -> json.skipValue()
            }
        }
        json.endObject()
    }

    /** `participants`: every credited `artist` and `albumartist`. */
    private fun songParticipants(json: JsonReader, facts: FactsBuilder) {
        if (json.peek() == JsonToken.NULL) return json.nextNull()
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "artist" -> facts.artists = refs(json).map { (id, name) -> ArtistRef(id, name) }
                "albumartist" -> facts.albumArtists = refs(json).map { (id, name) -> ArtistRef(id, name) }
                else -> json.skipValue()
            }
        }
        json.endObject()
    }

    private fun strings(json: JsonReader): List<String> {
        if (json.peek() == JsonToken.NULL) return emptyList<String>().also { json.nextNull() }
        val values = ArrayList<String>()
        json.beginArray()
        while (json.hasNext()) text(json)?.takeIf { it.isNotBlank() }?.let(values::add)
        json.endArray()
        return values
    }

    /** `[{id, name}]`; refs without an id are dropped. */
    private fun genreRefs(json: JsonReader): List<GenreRef> = refs(json).map { (id, name) -> GenreRef(id, name) }

    /** `participants`: only its `albumartist` list. */
    private fun albumArtistsOf(json: JsonReader): List<ArtistRef> {
        if (json.peek() == JsonToken.NULL) return emptyList<ArtistRef>().also { json.nextNull() }
        var artists = emptyList<ArtistRef>()
        json.beginObject()
        while (json.hasNext()) {
            if (json.nextName() == "albumartist") artists = refs(json).map { (id, name) -> ArtistRef(id, name) } else json.skipValue()
        }
        json.endObject()
        return artists
    }

    /** `stats`: the album-artist counts. */
    private fun albumArtistStats(json: JsonReader, row: ArtistRow) {
        if (json.peek() == JsonToken.NULL) return json.nextNull()
        json.beginObject()
        while (json.hasNext()) {
            if (json.nextName() != "albumartist" || json.peek() == JsonToken.NULL) {
                json.skipValue()
                continue
            }
            json.beginObject()
            while (json.hasNext()) {
                when (json.nextName()) {
                    "albumCount" -> row.albumCount = int(json)
                    "songCount" -> row.songCount = int(json)
                    else -> json.skipValue()
                }
            }
            json.endObject()
        }
        json.endObject()
    }

    private fun refs(json: JsonReader): List<Pair<String, String>> {
        if (json.peek() == JsonToken.NULL) return emptyList<Pair<String, String>>().also { json.nextNull() }
        val refs = ArrayList<Pair<String, String>>()
        json.beginArray()
        while (json.hasNext()) {
            var id: String? = null
            var name: String? = null
            json.beginObject()
            while (json.hasNext()) {
                when (json.nextName()) {
                    "id" -> id = text(json)
                    "name" -> name = text(json)
                    else -> json.skipValue()
                }
            }
            json.endObject()
            if (!id.isNullOrEmpty()) refs += id to (name ?: "")
        }
        json.endArray()
        return refs
    }

    private fun text(json: JsonReader): String? =
        if (json.peek() == JsonToken.NULL) null.also { json.nextNull() } else json.nextString()

    private fun int(json: JsonReader): Int =
        if (json.peek() == JsonToken.NULL) 0.also { json.nextNull() } else json.nextInt()

    private fun intOrNull(json: JsonReader): Int? =
        if (json.peek() == JsonToken.NULL) null.also { json.nextNull() } else json.nextInt()

    private fun long(json: JsonReader): Long =
        if (json.peek() == JsonToken.NULL) 0L.also { json.nextNull() } else json.nextLong()

    private fun double(json: JsonReader): Double? =
        if (json.peek() == JsonToken.NULL) null.also { json.nextNull() } else json.nextDouble()

    /** Seconds sent as a float, truncated. */
    private fun seconds(json: JsonReader): Int {
        val value = double(json) ?: return 0
        if (value.isNaN() || value < 0 || value > Int.MAX_VALUE) throw NumberFormatException("duration $value")
        return value.toInt()
    }

    private fun bool(json: JsonReader): Boolean =
        if (json.peek() == JsonToken.NULL) false.also { json.nextNull() } else json.nextBoolean()
}
