package com.cappielloantonio.tempo.smartplaylist

/** When a generator regenerates by itself (spec §10.4): never, at each start, or at a start once a day or a week has passed. */
enum class GeneratorRefresh {
    ASK, START, DAILY, WEEKLY;

    companion object {
        /** A stored name; an unknown one (a corrupted row) reads as the default. */
        @JvmStatic
        fun of(name: String?): GeneratorRefresh = values().firstOrNull { it.name == name } ?: START
    }
}
