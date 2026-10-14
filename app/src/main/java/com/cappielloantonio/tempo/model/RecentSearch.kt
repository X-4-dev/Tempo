package com.cappielloantonio.tempo.model

import android.os.Parcelable
import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.parcelize.Parcelize

@Keep
@Parcelize
@Entity(tableName = "recent_search")
data class RecentSearch @JvmOverloads constructor(
    @PrimaryKey
    @ColumnInfo(name = "search")
    var search: String,
    // When it was last searched for: the list is newest first. 0 for searches saved before
    // version 13, which had no time.
    @ColumnInfo(name = "timestamp", defaultValue = "0")
    var timestamp: Long = System.currentTimeMillis()
) : Parcelable
