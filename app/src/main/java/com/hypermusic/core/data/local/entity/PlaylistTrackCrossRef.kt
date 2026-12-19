package com.hypermusic.core.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.PrimaryKey
import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "PlaylistTracks",
    indices = [
        Index("playlistId"),
        Index("trackId")
    ]
)
data class PlaylistTrackCrossRef(
    val playlistId: String,
    val trackId: String,
    val position: Int,
    val addedAt: Long = System.currentTimeMillis(),
    @PrimaryKey(autoGenerate = true) val occurrenceId: Long = 0
)

data class PlaylistTrackEntry(
    @Embedded val track: TrackEntity,
    val position: Int,
    @ColumnInfo(name = "playlistAddedAt") val playlistAddedAt: Long,
    val occurrenceId: Long
)
