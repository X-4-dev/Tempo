package com.cappielloantonio.tempo.library.db

import androidx.room.TypeConverter

/** How the last or running sync ended (`sync_state.result`), stored by name (code health LIB-D4). */
enum class ScanResult {
    RUNNING, DONE, DONE_PARTIAL, STOPPED, FAILED, UP_TO_DATE;

    /** A scan that didn't finish: stopped, failed, or still marked running after the process died. */
    val interrupted: Boolean get() = this == RUNNING || this == STOPPED || this == FAILED
}

/** A sync's kind (`sync_state.kind`, `last_success_kind`), stored as its [value]; also the worker's input. */
enum class ScanKind(val value: String) {
    FULL("full"), QUICK("quick");

    companion object {
        @JvmStatic
        fun of(value: String?): ScanKind? = values().firstOrNull { it.value == value }
    }
}

/**
 * The columns stay TEXT holding what they held, so the schema and its identity hash don't change.
 * A value no build writes reads as null rather than throwing as Room's own enum converter would.
 */
class ScanConverters {
    @TypeConverter
    fun resultOf(value: String?): ScanResult? = ScanResult.values().firstOrNull { it.name == value }

    @TypeConverter
    fun nameOf(result: ScanResult?): String? = result?.name

    @TypeConverter
    fun kindOf(value: String?): ScanKind? = ScanKind.of(value)

    @TypeConverter
    fun valueOf(kind: ScanKind?): String? = kind?.value
}
