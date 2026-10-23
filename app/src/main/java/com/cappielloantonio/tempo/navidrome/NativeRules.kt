package com.cappielloantonio.tempo.navidrome

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/** What a synced row needs that the native API doesn't send as Subsonic does: cover ids, content types, times. */
object NativeRules {
    private val contentTypes = mapOf(
        "mp3" to "audio/mpeg",
        "flac" to "audio/flac",
        "m4a" to "audio/mp4",
        "mp4" to "audio/mp4",
        "aac" to "audio/aac",
        "ogg" to "audio/ogg",
        "oga" to "audio/ogg",
        "opus" to "audio/ogg",
        "wav" to "audio/x-wav",
        "aif" to "audio/x-aiff",
        "aiff" to "audio/x-aiff",
        "wma" to "audio/x-ms-wma",
        "ape" to "audio/x-ape",
        "wv" to "audio/x-wavpack",
        "mpc" to "audio/x-musepack",
        "dsf" to "audio/x-dsf",
    )

    /**
     * Subsonic's album `coverArt`: `al-<id>_<imageHash>`; none without a hash, as the server sends
     * none for an album without an image (plan Task 1.10 step 4: 2,000 albums compared).
     */
    @JvmStatic
    fun albumCover(albumId: String, imageHash: String?): String? =
        if (imageHash.isNullOrEmpty()) null else "al-${albumId}_$imageHash"

    /** Subsonic's song `coverArt`: its album and disc. */
    @JvmStatic
    fun songCover(albumId: String, disc: Int): String = "dc-$albumId:$disc"

    /** Subsonic's artist `coverArt`: `ar-<id>_<imageHash>`; none without a hash (35,187 artists compared). */
    @JvmStatic
    fun artistCover(artistId: String, imageHash: String?): String? =
        if (imageHash.isNullOrEmpty()) null else "ar-${artistId}_$imageHash"

    /** The server's content type when it gives one, else the suffix's; null for an unknown suffix. */
    @JvmStatic
    fun contentType(suffix: String?, given: String?): String? {
        if (!given.isNullOrBlank()) return given
        return suffix?.let { contentTypes[it.lowercase(Locale.ROOT)] }
    }

    /** An ISO-8601 time with offset as epoch milliseconds; 0 for none, an unparseable one or year 1. */
    @JvmStatic
    fun epochMillis(time: String?): Long {
        if (time.isNullOrBlank()) return 0
        val millis = try {
            OffsetDateTime.parse(time).toInstant().toEpochMilli()
        } catch (e: DateTimeParseException) {
            return 0
        }
        return if (millis < 0) 0 else millis
    }

    private val rfc3339 = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    /** Epoch milliseconds as RFC 3339 in UTC, to the millisecond (`changedSince`). */
    @JvmStatic
    fun rfc3339(millis: Long): String = rfc3339.format(Instant.ofEpochMilli(millis))
}
