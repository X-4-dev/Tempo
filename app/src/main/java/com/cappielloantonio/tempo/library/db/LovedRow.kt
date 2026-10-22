package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo

/** A loved song or album's id with when it was loved (epoch ms). */
@Keep
data class LovedRow(
    @ColumnInfo(name = "id") var id: String = "",
    @ColumnInfo(name = "starred_at") var starredAt: Long = 0,
)
