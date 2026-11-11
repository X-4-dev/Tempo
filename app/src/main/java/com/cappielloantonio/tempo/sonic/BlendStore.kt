package com.cappielloantonio.tempo.sonic

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.util.AccountScope
import com.cappielloantonio.tempo.util.prefs.PrefStore
import com.cappielloantonio.tempo.util.prefs.UiPrefs
import com.google.gson.JsonParseException

/**
 * The blend the user is building (spec 2026-11-09 T5), kept on the phone for each login (server and
 * user) so the page reopens with it after a restart, and published so the menus and the page share
 * one blend. Writes come from the main thread (menus, the page, the picker).
 */
object BlendStore {
    private val live = MutableLiveData<SonicBlend>()
    private val main = Handler(Looper.getMainLooper())

    init {
        // Another login, another blend: never show or send one account's items to another server
        // (published even when equal: the page drops its call and results on every switch)
        AccountScope.onSwitch { main.post { live.value = current() } }
    }

    /** This account's blend, as it changes; read again from the store each time it's asked for. */
    @JvmStatic
    fun live(): LiveData<SonicBlend> {
        publish(current())
        return live
    }

    @JvmStatic
    fun current(): SonicBlend = parse(UiPrefs.sonicBlend)

    /** Puts [item] last on [side] (moving it off the other); false, changing nothing, when [side] is full. */
    @JvmStatic
    fun put(item: BlendItem, side: BlendSide): Boolean {
        val next = current().with(item, side) ?: return false
        save(next)
        return true
    }

    @JvmStatic
    fun remove(item: BlendItem) = save(current().without(item))

    @JvmStatic
    fun setTemperature(t: Double) = save(current().withTemperature(t))

    @JvmStatic
    fun clear() = save(SonicBlend())

    private fun save(blend: SonicBlend) {
        UiPrefs.sonicBlend = PrefStore.gson.toJson(blend)
        publish(blend)
    }

    private fun publish(blend: SonicBlend) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (live.value != blend) live.value = blend
        } else {
            live.postValue(blend)
        }
    }

    // Gson fills what the text lacks with null whatever Kotlin declares: a damaged blend reads as
    // empty, a damaged item is dropped, and the rules of a blend (one side each, ten a side) hold
    @Suppress("SENSELESS_COMPARISON", "USELESS_ELVIS")
    private fun parse(json: String?): SonicBlend {
        if (json.isNullOrBlank()) return SonicBlend()
        val stored = try {
            PrefStore.gson.fromJson(json, SonicBlend::class.java)
        } catch (e: JsonParseException) {
            null
        } ?: return SonicBlend()
        fun valid(item: BlendItem?) = item != null && item.kind != null && item.id != null && item.title != null
        var blend = SonicBlend().withTemperature(stored.temperature.takeIf { !it.isNaN() } ?: SonicBlend.DEFAULT_TEMPERATURE)
        for (item in (stored.add ?: emptyList()).filter(::valid)) blend = blend.with(item, BlendSide.ADD) ?: blend
        for (item in (stored.subtract ?: emptyList()).filter(::valid)) blend = blend.with(item, BlendSide.SUBTRACT) ?: blend
        return blend
    }
}

/** What of a blend the phone's copy of the library no longer has. */
object BlendLibrary {
    /**
     * The items whose song or artist isn't synced, or whose song is outside the music folder [lib]
     * (as SonicResolve judges it). Sending one makes Navidrome refuse the whole call. With no local
     * copy ([db] null) nothing can be judged, so nothing is missing. Synchronous: off the main thread.
     */
    @JvmStatic
    fun missing(db: LibraryDatabase?, blend: SonicBlend, lib: Int?): Set<BlendItem> {
        if (db == null) return emptySet()
        val items = blend.add + blend.subtract
        if (items.isEmpty()) return emptySet()
        val dao = db.browseDao()
        val songIds = items.filter { it.kind == BlendItem.Kind.SONG }.map { it.id }
        val artistIds = items.filter { it.kind == BlendItem.Kind.ARTIST }.map { it.id }
        val songs = if (songIds.isEmpty()) emptyMap() else dao.songsByIds(songIds).associateBy { it.id }
        val artists = if (artistIds.isEmpty()) emptySet() else dao.artistsByIds(artistIds).map { it.id }.toSet()
        return items.filter { item ->
            when (item.kind) {
                BlendItem.Kind.SONG -> songs[item.id]?.let { lib != null && it.libraryId != lib } ?: true
                BlendItem.Kind.ARTIST -> item.id !in artists
            }
        }.toSet()
    }
}
