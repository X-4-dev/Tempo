package com.cappielloantonio.tempo.model

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A smart playlist generator: rules kept on this device for one server and user. Its songs live in its
 * queue (source GENERATOR, id = this id).
 */
@Keep
@Entity(tableName = "generator", indices = [Index("server_id", "user")])
data class GeneratorRow(
    @PrimaryKey(autoGenerate = true) var id: Long = 0,
    @ColumnInfo(name = "server_id") var serverId: String = "",
    var user: String = "",
    var name: String = "",
    var rules: String = "{}",
    /** A `GeneratorRefresh` name. */
    var refresh: String = "START",
    @ColumnInfo(name = "generated_at") var generatedAt: Long = 0,
    /** A generation waits for the library to finish its first sync. */
    var waiting: Boolean = false,
)
