package com.audiotv.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "tracks",
    indices = [
        Index(value = ["smbPath"], unique = true),
        Index(value = ["albumKey"]),
        Index(value = ["albumArtist"]),
        Index(value = ["artist"]),
        Index(value = ["folderPath"]),
    ]
)
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val smbPath: String,
    val folderPath: String,
    val title: String,
    val artist: String,
    val albumArtist: String,
    val album: String,
    val albumKey: String,
    val trackNumber: Int = 0,
    val discNumber: Int = 1,
    val year: Int = 0,
    val genre: String = "",
    val durationMs: Long = 0L,
    val format: String = "",
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 0,
    val fileSizeBytes: Long = 0L,
    val lastModifiedMs: Long = 0L,
    val lrcSmbPath: String? = null,
    val artworkPath: String? = null,
    val dominantColor: Int = DEFAULT_DOMINANT_COLOR,
    val accentColor: Int = DEFAULT_ACCENT_COLOR,
    val addedAtMs: Long = System.currentTimeMillis(),
) {
    val estimatedBitrateKbps: Int
        get() = if (fileSizeBytes > 0L && durationMs > 0L) {
            ((fileSizeBytes * 8L) / durationMs).toInt()
        } else 0

    val qualityBadge: String
        get() = formatAudioQualityBadge(
            format = format,
            bitDepth = bitDepth,
            sampleRateHz = sampleRateHz,
            bitrateKbps = estimatedBitrateKbps,
        )

    companion object {
        const val DEFAULT_DOMINANT_COLOR: Int = 0xFF1C1C20.toInt()
        const val DEFAULT_ACCENT_COLOR: Int = 0xFF6C8CFF.toInt()

        fun buildAlbumKey(albumArtist: String, album: String): String =
            "${albumArtist.trim().lowercase()}::${album.trim().lowercase()}"

        fun formatAudioQualityBadge(
            format: String,
            bitDepth: Int,
            sampleRateHz: Int,
            bitrateKbps: Int,
        ): String {
            val parts = mutableListOf<String>()
            val fmtUpper = format.uppercase()
            if (fmtUpper == "DSF" || fmtUpper == "DFF") {
                val dsdLabel = when {
                    sampleRateHz >= 11_000_000 -> "DSD256"
                    sampleRateHz >= 5_500_000 -> "DSD128"
                    else -> "DSD64"
                }
                parts.add("$dsdLabel ($fmtUpper)")
                if (sampleRateHz > 0) {
                    parts.add(String.format("%.1fMHz", sampleRateHz / 1_000_000.0))
                }
                if (bitrateKbps > 0) {
                    parts.add("$bitrateKbps kbps")
                }
                return parts.joinToString(" • ")
            }

            if (fmtUpper.isNotBlank()) parts.add(fmtUpper)
            if (sampleRateHz > 0) {
                val khz = if (sampleRateHz % 1000 == 0) {
                    "${sampleRateHz / 1000}kHz"
                } else {
                    String.format("%.1fkHz", sampleRateHz / 1000.0)
                }
                if (bitDepth > 0) {
                    parts.add("${bitDepth}bit/$khz")
                } else {
                    parts.add(khz)
                }
            }
            if (bitrateKbps > 0) {
                parts.add("$bitrateKbps kbps")
            }
            return parts.joinToString(" • ")
        }
    }
}

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "position"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["playlistId"]),
        Index(value = ["trackId"]),
    ]
)
data class PlaylistTrackCrossRef(
    val playlistId: Long,
    val trackId: Long,
    val position: Int,
)

@Entity(
    tableName = "play_history",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["trackId"]),
        Index(value = ["playedAtMs"]),
    ]
)
data class PlayHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackId: Long,
    val playedAtMs: Long = System.currentTimeMillis(),
)

data class AlbumSummary(
    val albumKey: String,
    val album: String,
    val albumArtist: String,
    val year: Int,
    val trackCount: Int,
    val totalDurationMs: Long,
    val artworkPath: String?,
    val dominantColor: Int,
    val accentColor: Int,
)

data class ArtistSummary(
    val name: String,
    val albumCount: Int,
    val trackCount: Int,
    val artworkPath: String?,
    val artworkPathsCsv: String? = null,
    val dominantColor: Int,
    val accentColor: Int,
) {
    val distinctArtworkPaths: List<String>
        get() {
            val fromCsv = artworkPathsCsv
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.distinct()
                .orEmpty()
            return if (fromCsv.isNotEmpty()) fromCsv else listOfNotNull(artworkPath)
        }
}

data class PlaylistSummary(
    val id: Long,
    val name: String,
    val trackCount: Int,
    val totalDurationMs: Long,
    val artworkPath: String?,
    val artworkPathsCsv: String? = null,
    val dominantColor: Int,
    val accentColor: Int,
    val updatedAtMs: Long,
) {
    val distinctArtworkPaths: List<String>
        get() {
            val fromCsv = artworkPathsCsv
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.distinct()
                .orEmpty()
            return if (fromCsv.isNotEmpty()) fromCsv else listOfNotNull(artworkPath)
        }
}

data class TrackSyncSnapshot(
    val id: Long,
    val smbPath: String,
    val fileSizeBytes: Long,
    val lastModifiedMs: Long,
    val durationMs: Long,
    val lrcSmbPath: String?,
    val artworkPath: String?,
)
