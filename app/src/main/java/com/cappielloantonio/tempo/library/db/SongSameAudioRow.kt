package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity

/**
 * Another track with the same audio as [songId] (spec 2026-11-09 T8). Both are Navidrome track ids,
 * not rowids: Quick Scan can write a re-keyed album's songs again under new rowids, which would lose
 * their groups. No trigger: readers skip ids not synced, and Full Scan's finish deletes the rows
 * whose [songId] is no longer a song ([SyncDao.deleteOrphanSameAudio]).
 */
@Keep
@Entity(tableName = "song_same_audio", primaryKeys = ["song_id", "other_id"])
data class SongSameAudioRow(
    @ColumnInfo(name = "song_id") var songId: String = "",
    @ColumnInfo(name = "other_id") var otherId: String = "",
)
