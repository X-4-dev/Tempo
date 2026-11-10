package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A song's smart playlist rule fields, keyed on `song.rowid` (stable: the sync upserts in place).
 * Times in epoch ms; 0 = never. A song without a row counts as unplayed, unrated and unloved.
 * The `song_facts_gone` trigger deletes the row with its song. Indexed by BPM for the search's range.
 */
@Keep
@Entity(tableName = "song_facts", indices = [Index("bpm")])
data class SongFactsRow(
    @PrimaryKey @ColumnInfo(name = "song_rowid") var songRowid: Long = 0,
    @ColumnInfo(name = "bpm") var bpm: Int? = null,
    @ColumnInfo(name = "original_year") var originalYear: Int = 0,
    @ColumnInfo(name = "compilation") var compilation: Boolean = false,
    @ColumnInfo(name = "play_count") var playCount: Long = 0,
    @ColumnInfo(name = "play_date") var playDate: Long = 0,
    @ColumnInfo(name = "rating") var rating: Int = 0,
    @ColumnInfo(name = "starred") var starred: Boolean = false,
    @ColumnInfo(name = "starred_at") var starredAt: Long = 0,
)
