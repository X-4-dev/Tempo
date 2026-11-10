package com.cappielloantonio.tempo.sonic

/** A song or an artist in a blend, with what the page shows of it. */
data class BlendItem(
    val kind: Kind,
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val coverArt: String? = null,
) {
    enum class Kind { SONG, ARTIST }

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
data class SonicBlend(
    val add: List<BlendItem> = emptyList(),
    val subtract: List<BlendItem> = emptyList(),
    val temperature: Double = DEFAULT_TEMPERATURE,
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

    /** The queue's name: "A + B − C", at most [NAME_LENGTH] characters. */
    fun queueName(): String {
        val name = buildString {
            append(add.joinToString(" + ") { it.title })
            for (item in subtract) append(" − ").append(item.title)
        }
        return if (name.length <= NAME_LENGTH) name else name.take(NAME_LENGTH - 1) + "…"
    }

    companion object {
        const val MAX_PER_SIDE = 10
        const val DEFAULT_TEMPERATURE = 1.0
        const val MAX_TEMPERATURE = 5.0
        private const val NAME_LENGTH = 60
    }
}
