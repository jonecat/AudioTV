package com.audiotv

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.request.crossfade
import com.audiotv.data.db.AudioTvDatabase
import com.audiotv.indexing.ArtworkCacheManager
import com.audiotv.indexing.LibraryIndexer
import com.audiotv.lyrics.LyricsRepository
import com.audiotv.playback.PlaybackController
import com.audiotv.smb.LanServerDiscovery
import com.audiotv.smb.SmbConfigRepository
import com.audiotv.smb.SmbSessionManager
import okio.Path.Companion.toOkioPath

class AppContainer(application: Application) {
    val database: AudioTvDatabase = AudioTvDatabase.create(application)
    val libraryDao = database.libraryDao()
    val playlistDao = database.playlistDao()
    val playHistoryDao = database.playHistoryDao()

    val smbConfigRepository = SmbConfigRepository(application)
    val smbSessionManager = SmbSessionManager()
    val lanServerDiscovery = LanServerDiscovery(application)

    val artworkCacheManager = ArtworkCacheManager(application)
    val libraryIndexer = LibraryIndexer(
        smbSessionManager = smbSessionManager,
        configRepository = smbConfigRepository,
        libraryDao = libraryDao,
        artworkCacheManager = artworkCacheManager,
    )

    val lyricsRepository = LyricsRepository(smbSessionManager)
    val playbackController = PlaybackController(application)
}

class AudioTvApplication : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.playbackController.connect()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .crossfade(250)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_cache").toOkioPath())
                    .maxSizeBytes(120L * 1024 * 1024)
                    .build()
            }
            .build()
    }
}
