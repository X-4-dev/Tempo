package com.cappielloantonio.tempo.sonic

import androidx.annotation.Keep
import com.google.gson.annotations.SerializedName

/**
 * A song or an artist in a blend, with what the page shows of it. Kept as JSON (BlendStore), so
 * every stored name is fixed here: R8 renames fields and enum constants in release builds.
 */
@Keep
data class BlendItem(
    @SerializedName("kind") val kind: Kind,
    @SerializedName("id") val id: String,
    @SerializedName("title") val title: String,
    @SerializedName("subtitle") val subtitle: String? = null,
    @SerializedName("coverArt") val coverArt: String? = null,
) {
    @Keep
    enum class Kind {
        @SerializedName("SONG") SONG,
        @SerializedName("ARTIST") ARTIST,
    }

    /** The same song or artist, whatever its shown text. */
    fun sameAs(other: BlendItem): Boolean = kind == other.kind && id == other.id
}

/** The side of a blend an item goes on: more like it, or less. */
enum class BlendSide { ADD, SUBTRACT }

/**
 * AudioMuse's Song Alchemy as the user builds it (spec 2026-11-09 T5): songs and artists to sound
 * like ([add]) and not like ([subtract]), and how varied the answer may be. An item is on one side
 * at most, and a side holds at most [MAX_PER_SIDE].
 */
@Keep
data class SonicBlend(
    @SerializedName("add") val add: List<BlendItem> = emptyList(),
    @SerializedName("subtract") val subtract: List<BlendItem> = emptyList(),
    @SerializedName("temperature") val temperature: Double = DEFAULT_TEMPERATURE,
) {
    /** The blend with [item] last on [side] (moved off the other side), or null when [side] is full. */
    fun with(item: BlendItem, side: BlendSide): SonicBlend? {
        val rest = without(item)
        val target = if (side == BlendSide.ADD) rest.add else rest.subtract
        if (target.size >= MAX_PER_SIDE) return null
        return if (side == BlendSide.ADD) rest.copy(add = rest.add + item) else rest.copy(subtract = rest.subtract + item)
    }

    fun without(item: BlendItem): SonicBlend =
        copy(add = add.filterNot { it.sameAs(item) }, subtract = subtract.filterNot { it.sameAs(item) })

    fun withTemperature(t: Double): SonicBlend = copy(temperature = t.coerceIn(0.0, MAX_TEMPERATURE))

    /** AudioMuse needs at least one item to sound like. */
    fun canMake(): Boolean = add.isNotEmpty()

    fun isEmpty(): Boolean = add.isEmpty() && subtract.isEmpty()

    /** The blend without [missing] (items the library no longer has), what Make sends. */
    fun sendable(missing: Set<BlendItem>): SonicBlend {
        if (missing.isEmpty()) return this
        fun gone(item: BlendItem) = missing.any { it.sameAs(item) }
        return copy(add = add.filterNot(::gone), subtract = subtract.filterNot(::gone))
    }

    /** The queue's name: "A + B − C", at most [NAME_LENGTH] characters. */
    fun queueName(): String {
        val name = buildString {
            append(add.joinToString(" + ") { it.title })
            for (item in subtract) append(" − ").append(item.title)
        }
        if (name.length <= NAME_LENGTH) return name
        // Never half of a surrogate pair (an emoji in a title)
        val cut = if (name[NAME_LENGTH - 2].isHighSurrogate()) NAME_LENGTH - 2 else NAME_LENGTH - 1
        return name.take(cut) + "…"
    }

    companion object {
        const val MAX_PER_SIDE = 10
        const val DEFAULT_TEMPERATURE = 1.0
        const val MAX_TEMPERATURE = 5.0
        private const val NAME_LENGTH = 60
    }
}
