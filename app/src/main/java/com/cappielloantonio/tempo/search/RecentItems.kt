package com.cappielloantonio.tempo.search

import androidx.annotation.Keep
import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken

/**
 * Something searched for or opened from the results (board 2): a song, album, artist, playlist or
 * genre with what its row shows, or a search's words ([Kind.QUERY], [id] = the words).
 *
 * Stored as JSON, so every name in it is fixed here: R8 renames fields and enum constants in release
 * builds, and a list written by one build would read as damaged in the next.
 */
@Keep
data class RecentItem(
    @SerializedName("kind") val kind: Kind,
    @SerializedName("id") val id: String,
    @SerializedName("title") val title: String,
    @SerializedName("subtitle") val subtitle: String? = null,
    @SerializedName("coverArt") val coverArt: String? = null,
) {
    @Keep
    enum class Kind {
        @SerializedName("QUERY") QUERY,
        @SerializedName("SONG") SONG,
        @SerializedName("ALBUM") ALBUM,
        @SerializedName("ARTIST") ARTIST,
        @SerializedName("PLAYLIST") PLAYLIST,
        @SerializedName("GENRE") GENRE,
    }

    companion object {
        @JvmStatic
        fun query(text: String) = RecentItem(Kind.QUERY, text.trim(), text.trim())
    }
}

/**
 * The start page's recent list, newest first, at most [MAX]: kept as JSON by [save] (the app's
 * preferences), not in the app database, so adding it wiped nothing. An item seen again moves to the
 * top; a search's words count as the same whatever their case.
 */
class RecentItems(private val load: () -> String?, private val save: (String) -> Unit) {
    private val gson = Gson()
    private val listType = object : TypeToken<List<RecentItem>>() {}.type

    @Synchronized
    fun all(): List<RecentItem> {
        val json = load() ?: return emptyList()
        return try {
            gson.fromJson<List<RecentItem>>(json, listType).orEmpty().filter { valid(it) }
        } catch (e: JsonParseException) {
            emptyList()
        }
    }

    // Gson fills missing fields with null whatever Kotlin says: a damaged entry is dropped
    @Suppress("SENSELESS_COMPARISON")
    private fun valid(item: RecentItem) = item.kind != null && item.id != null && item.title != null

    @Synchronized
    fun add(item: RecentItem) {
        if (item.id.isBlank()) return
        val rest = all().filterNot { same(it, item) }
        save(gson.toJson((listOf(item) + rest).take(MAX)))
    }

    @Synchronized
    fun remove(item: RecentItem) = save(gson.toJson(all().filterNot { same(it, item) }))

    @Synchronized
    fun clear() = save("[]")

    /** Whether nothing was ever kept: the old list of searched words can be brought over once. */
    fun neverKept(): Boolean = load() == null

    /** Keeps [words] (newest first) as searches: the list the app kept before this one. */
    @Synchronized
    fun adopt(words: List<String>) {
        if (!neverKept()) return
        save(gson.toJson(words.filter { it.isNotBlank() }.map { RecentItem.query(it) }.distinctBy { it.id.lowercase() }.take(MAX)))
    }

    private fun same(a: RecentItem, b: RecentItem) =
        a.kind == b.kind && if (a.kind == RecentItem.Kind.QUERY) a.id.equals(b.id, ignoreCase = true) else a.id == b.id

    companion object {
        const val MAX = 10
    }
}
