package com.audiotv.indexing

import android.util.Log
import com.audiotv.data.db.LibraryDao
import com.audiotv.data.db.TrackEntity
import com.audiotv.smb.SmbConfigRepository
import com.audiotv.smb.SmbRemoteFile
import com.audiotv.smb.SmbSessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class SyncState(
    val isSyncing: Boolean = false,
    val foldersScanned: Int = 0,
    val scannedFiles: Int = 0,
    val indexedTracks: Int = 0,
    val currentFolder: String = "",
    val errorMessage: String? = null,
)

/**
 * Performs fast, incremental SMB music library indexing into the local Room DB:
 * - Skips unchanged files by comparing (smbPath, fileSizeBytes, lastModifiedMs)
 * - Prefers folder artwork (cover.jpg/folder.jpg) and deduplicates embedded artwork per album
 * - Pairs each audio file with its sibling .lrc lyrics file automatically
 * - Prunes deleted tracks from Room once the walk finishes
 */
class LibraryIndexer(
    private val smbSessionManager: SmbSessionManager,
    private val configRepository: SmbConfigRepository,
    private val libraryDao: LibraryDao,
    private val artworkCacheManager: ArtworkCacheManager,
) {
    private val _syncState = MutableStateFlow(SyncState())
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    suspend fun syncLibrary(): Result<Int> = withContext(Dispatchers.IO) {
        if (_syncState.value.isSyncing) return@withContext Result.success(0)

        val config = configRepository.getCurrentConfig()
        if (!config.isConfigured) {
            return@withContext Result.failure(IllegalStateException("SMB share not configured"))
        }

        smbSessionManager.setConfig(config)
        _syncState.value = SyncState(isSyncing = true, currentFolder = config.displayAddress)

        try {
            val existingByPath = libraryDao.getSyncSnapshots().associateBy { it.smbPath }
            val seenPaths = HashSet<String>(existingByPath.size)
            val albumArtworkCache = HashMap<String, CachedArtworkResult>()
            val pendingBatch = ArrayList<TrackEntity>(BATCH_SIZE)

            var foldersScanned = 0
            var scannedCount = 0
            var upsertedCount = 0

            val rootFolder = config.basePath.trim('/', '\\')
            val folderQueue = ArrayDeque<String>()
            folderQueue.add(rootFolder)

            Log.i(TAG, "Starting SMB library sync on ${config.displayAddress}")

            while (folderQueue.isNotEmpty()) {
                val folder = folderQueue.removeFirst()
                val isRoot = foldersScanned == 0
                foldersScanned++

                _syncState.value = _syncState.value.copy(
                    currentFolder = folder.ifBlank { config.shareName },
                    foldersScanned = foldersScanned,
                    scannedFiles = scannedCount,
                    indexedTracks = upsertedCount,
                )

                val entries = if (isRoot) {
                    // Do NOT swallow errors on the root folder — surface connection/auth/path errors clearly
                    smbSessionManager.listDirectory(folder)
                } else {
                    runCatching { smbSessionManager.listDirectory(folder) }
                        .onFailure { Log.w(TAG, "Skipping unreadable folder '$folder': ${it.message}") }
                        .getOrElse { emptyList() }
                }

                val subDirs = mutableListOf<SmbRemoteFile>()
                val audioFiles = mutableListOf<SmbRemoteFile>()
                val lrcByBaseName = HashMap<String, String>()
                var folderCoverFile: SmbRemoteFile? = null

                for (entry in entries) {
                    if (entry.isDirectory) {
                        if (!shouldSkipDirectory(entry.name)) {
                            subDirs.add(entry)
                        }
                    } else {
                        val lowerName = entry.name.lowercase()
                        when {
                            lowerName.endsWith(".lrc") -> {
                                lrcByBaseName[lowerName.removeSuffix(".lrc")] = entry.relativePath
                            }
                            isFolderCoverImage(lowerName) && folderCoverFile == null -> {
                                folderCoverFile = entry
                            }
                            AudioMetadataParser.isSupportedAudioFile(entry.name) -> {
                                audioFiles.add(entry)
                            }
                        }
                    }
                }

                subDirs.forEach { folderQueue.add(it.relativePath) }

                // Read folder cover image at most once per folder
                var folderCoverBytes: ByteArray? = null
                if (audioFiles.isNotEmpty() && folderCoverFile != null) {
                    folderCoverBytes = smbSessionManager.readSmallFile(folderCoverFile.relativePath)
                }

                for (audioFile in audioFiles) {
                    scannedCount++
                    seenPaths.add(audioFile.relativePath)

                    val baseNameLower = audioFile.name.substringBeforeLast('.').lowercase()
                    val matchedLrc = lrcByBaseName[baseNameLower]

                    val existing = existingByPath[audioFile.relativePath]
                    if (existing != null &&
                        existing.fileSizeBytes == audioFile.sizeBytes &&
                        existing.lastModifiedMs == audioFile.lastModifiedMs &&
                        existing.durationMs > 0L &&
                        (existing.artworkPath != null || folderCoverBytes == null)
                    ) {
                        if (existing.lrcSmbPath != matchedLrc) {
                            libraryDao.updateLrcPath(existing.id, matchedLrc)
                        }
                        continue
                    }

                    // Only ask for embedded art if we don't already have folder art
                    val needEmbeddedArt = folderCoverBytes == null
                    val metadata = runCatching {
                        smbSessionManager.openReadOnlyFile(audioFile.relativePath).use { openFile ->
                            AudioMetadataParser.parse(
                                source = openFile,
                                relativePath = audioFile.relativePath,
                                extractArtwork = needEmbeddedArt
                            )
                        }
                    }.getOrElse {
                        AudioMetadataParser.parse(
                            source = EmptyByteSource,
                            relativePath = audioFile.relativePath,
                            extractArtwork = false
                        )
                    }

                    val albumArtist = metadata.albumArtist ?: metadata.artist ?: "Unknown Artist"
                    val album = metadata.album ?: "Unknown Album"
                    val albumKey = TrackEntity.buildAlbumKey(albumArtist, album)

                    var cachedArt = albumArtworkCache[albumKey]
                    if (cachedArt == null) {
                        val artBytes = folderCoverBytes ?: metadata.embeddedArtwork
                        if (artBytes != null) {
                            cachedArt = artworkCacheManager.getOrStoreArtwork(albumKey, artBytes)
                            if (cachedArt != null) {
                                albumArtworkCache[albumKey] = cachedArt
                            }
                        }
                    }

                    val track = TrackEntity(
                        id = existing?.id ?: 0L,
                        smbPath = audioFile.relativePath,
                        folderPath = folder,
                        title = metadata.title ?: audioFile.name.substringBeforeLast('.'),
                        artist = metadata.artist ?: albumArtist,
                        albumArtist = albumArtist,
                        album = album,
                        albumKey = albumKey,
                        trackNumber = metadata.trackNumber,
                        discNumber = metadata.discNumber,
                        year = metadata.year,
                        genre = metadata.genre,
                        durationMs = metadata.durationMs,
                        format = audioFile.name.substringAfterLast('.', "").uppercase(),
                        sampleRateHz = metadata.sampleRateHz,
                        bitDepth = metadata.bitDepth,
                        fileSizeBytes = audioFile.sizeBytes,
                        lastModifiedMs = audioFile.lastModifiedMs,
                        lrcSmbPath = matchedLrc,
                        artworkPath = cachedArt?.filePath ?: existing?.artworkPath,
                        dominantColor = cachedArt?.dominantColor ?: TrackEntity.DEFAULT_DOMINANT_COLOR,
                        accentColor = cachedArt?.accentColor ?: TrackEntity.DEFAULT_ACCENT_COLOR,
                    )
                    pendingBatch.add(track)
                    upsertedCount++

                    if (pendingBatch.size >= BATCH_SIZE) {
                        libraryDao.upsertTracks(pendingBatch)
                        pendingBatch.clear()
                        _syncState.value = _syncState.value.copy(
                            scannedFiles = scannedCount,
                            indexedTracks = upsertedCount,
                        )
                    }
                }
            }

            if (pendingBatch.isNotEmpty()) {
                libraryDao.upsertTracks(pendingBatch)
                pendingBatch.clear()
            }

            // Prune tracks that were removed from the SMB share
            val deletedPaths = existingByPath.keys.filter { it !in seenPaths }
            deletedPaths.chunked(200).forEach { chunk ->
                libraryDao.deleteByPaths(chunk)
            }

            artworkCacheManager.enforceDiskBudget()
            configRepository.updateLastSyncTime(System.currentTimeMillis())

            _syncState.value = SyncState(
                isSyncing = false,
                foldersScanned = foldersScanned,
                scannedFiles = scannedCount,
                indexedTracks = upsertedCount,
                currentFolder = "",
                errorMessage = null,
            )
            Log.i(TAG, "SMB sync complete: $foldersScanned folders, $scannedCount audio files, $upsertedCount updated")
            Result.success(scannedCount)
        } catch (t: Throwable) {
            Log.e(TAG, "SMB sync failed: ${t.message}", t)
            _syncState.value = _syncState.value.copy(
                isSyncing = false,
                errorMessage = t.message ?: "SMB sync failed",
            )
            Result.failure(t)
        }
    }

    private fun shouldSkipDirectory(name: String): Boolean {
        val lower = name.lowercase()
        return lower.startsWith(".") ||
            lower == "@eadir" ||
            lower == "#recycle" ||
            lower == "\$recycle.bin" ||
            lower == "system volume information"
    }

    private fun isFolderCoverImage(lowerName: String): Boolean {
        val ext = lowerName.substringAfterLast('.', "")
        if (ext !in setOf("jpg", "jpeg", "png", "webp")) return false
        val base = lowerName.substringBeforeLast('.')
        return base in setOf("cover", "folder", "front", "album", "albumart", "artwork", "thumb")
    }

    private object EmptyByteSource : com.audiotv.smb.RandomAccessByteSource {
        override val length: Long = 0L
        override fun read(fileOffset: Long, buffer: ByteArray, bufferOffset: Int, length: Int): Int = -1
        override fun close() = Unit
    }

    companion object {
        private const val TAG = "AudioTV-Sync"
        private const val BATCH_SIZE = 20
    }
}
