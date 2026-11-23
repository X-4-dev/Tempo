package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One node of AudioMuse's sound genre tree (`/api/audiogenretree`, spec 2026-11-22 §5.1): [name] as the
 * server spells it, [nameKey] lower-cased for lookups, [parent] by name (null at the top), [promoted]
 * when the node is shown as a top-level genre although it has a parent (Electronic's styles, Punk).
 */
@Keep
@Entity(tableName = "genre_node", indices = [Index(value = ["name_key"], unique = true)])
data class GenreNodeRow(
    @PrimaryKey @ColumnInfo(name = "name") var name: String = "",
    @ColumnInfo(name = "name_key") var nameKey: String = "",
    @ColumnInfo(name = "parent") var parent: String? = null,
    @ColumnInfo(name = "level") var level: Int = 0,
    @ColumnInfo(name = "promoted") var promoted: Boolean = false,
)
