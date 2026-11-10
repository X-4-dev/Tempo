package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Where an AudioMuse listing's sync stands (spec 2026-11-09 §5.2), one row per listing: [mark] is
 * the `lastImport` (ms) it was last read up to, null until it has been; [pass] the key of a Quick
 * Scan pass under way (`mark|lastImport|lastScan`) and [offset] how far it got, so a killed run
 * carries on.
 */
@Keep
@Entity(tableName = "listing_pass")
data class ListingPassRow(
    /** A [com.cappielloantonio.tempo.library.Stage] name. */
    @PrimaryKey @ColumnInfo(name = "listing") var listing: String = "",
    @ColumnInfo(name = "mark") var mark: Long? = null,
    @ColumnInfo(name = "next_offset") var offset: Int = 0,
    @ColumnInfo(name = "pass") var pass: String? = null,
)
