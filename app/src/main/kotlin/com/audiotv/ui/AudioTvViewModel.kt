package com.audiotv.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.audiotv.AudioTvApplication
import com.audiotv.data.db.AlbumSummary
import com.audiotv.data.db.ArtistSummary
import com.audiotv.data.db.PlaylistEntity
import com.audiotv.data.db.PlaylistSummary
import com.audiotv.data.db.TrackEntity
import com.audiotv.indexing.LibrarySyncWorker
import com.audiotv.indexing.SyncState
import com.audiotv.lyrics.ParsedLyrics
import com.audiotv.playback.PlaybackUiState
import com.audiotv.smb.DiscoveredSmbServer
import com.audiotv.smb.SmbShareConfig
import com.audiotv.smb.SmbShareInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.random.Random

data class AmbientColors(
    val dominant: Int = TrackEntity.DEFAULT_DOMINANT_COLOR,
    val accent: Int = TrackEntity.DEFAULT_ACCENT_COLOR,
)

data class GlobalSearchResults(
    val query: String = "",
    val artists: List<ArtistSummary> = emptyList(),
    val albums: List<AlbumSummary> = emptyList(),
    val songs: List<TrackEntity> = emptyList(),
    val playlists: List<PlaylistSummary> = emptyList(),
) {
    val isEmpty: Boolean
        get() = artists.isEmpty() && albums.isEmpty() && songs.isEmpty() && playlists.isEmpty()
}

@OptIn(ExperimentalCoroutinesApi::class)
class AudioTvViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as AudioTvApplication
    private val container = app.container

    val smbConfigLoaded: StateFlow<SmbShareConfig?> = container.smbConfigRepository.configFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val smbConfig: StateFlow<SmbShareConfig> = smbConfigLoaded
        .map { it ?: SmbShareConfig() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SmbShareConfig())

    val lastSyncTimeMs: StateFlow<Long> = container.smbConfigRepository.lastSyncTimeMsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    val keepScreenOn: StateFlow<Boolean> = container.smbConfigRepository.keepScreenOnFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val syncState: StateFlow<SyncState> = container.libraryIndexer.syncState

    val playbackState: StateFlow<PlaybackUiState> = container.playbackController.state

    private val homeAlbumSeed = Random.nextLong()
    private val homeArtistSeed = Random.nextLong()

    val allAlbums: StateFlow<List<AlbumSummary>> = container.libraryDao.observeAlbums()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val homeAlbums: StateFlow<List<AlbumSummary>> = allAlbums
        .map { albums -> albums.shuffled(Random(homeAlbumSeed)).take(8) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allArtists: StateFlow<List<ArtistSummary>> = container.libraryDao.observeArtists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val homeArtists: StateFlow<List<ArtistSummary>> = allArtists
        .map { artists -> artists.shuffled(Random(homeArtistSeed)).take(8) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allTracks: StateFlow<List<TrackEntity>> = container.libraryDao.observeAllTracks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentTracks: StateFlow<List<TrackEntity>> = container.libraryDao.observeRecentTracks(20)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyPlayedTracks: StateFlow<List<TrackEntity>> = container.playHistoryDao.observeRecentlyPlayed(100)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlists: StateFlow<List<PlaylistSummary>> = container.playlistDao.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val trackCountLoaded: StateFlow<Int?> = container.libraryDao.observeTrackCount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val trackCount: StateFlow<Int> = trackCountLoaded
        .map { it ?: 0 }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val isStartupReady: StateFlow<Boolean> = combine(
        smbConfigLoaded,
        trackCountLoaded,
    ) { cfg, count -> cfg != null && count != null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _lanScannedServers = MutableStateFlow<List<DiscoveredSmbServer>>(emptyList())
    private val _isScanningNetwork = MutableStateFlow(false)
    val isScanningNetwork: StateFlow<Boolean> = _isScanningNetwork.asStateFlow()

    val discoveredServers: StateFlow<List<DiscoveredSmbServer>> = combine(
        container.lanServerDiscovery.discoverServers(),
        _lanScannedServers,
    ) { mdns, lan ->
        // Deduplicate by host IP, preferring the friendly mDNS name when both find the same host
        val merged = LinkedHashMap<String, DiscoveredSmbServer>()
        mdns.forEach { merged[it.host] = it }
        lan.forEach { server ->
            if (!merged.containsKey(server.host)) {
                merged[server.host] = server
            }
        }
        merged.values.toList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _availableShares = MutableStateFlow<List<SmbShareInfo>>(emptyList())
    val availableShares: StateFlow<List<SmbShareInfo>> = _availableShares.asStateFlow()

    private val _isLoadingShares = MutableStateFlow(false)
    val isLoadingShares: StateFlow<Boolean> = _isLoadingShares.asStateFlow()

    private val _sharesError = MutableStateFlow<String?>(null)
    val sharesError: StateFlow<String?> = _sharesError.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val filteredTracks: StateFlow<List<TrackEntity>> = _searchQuery
        .flatMapLatest { query ->
            if (query.isBlank()) container.libraryDao.observeAllTracks()
            else container.libraryDao.searchTracks(query.trim())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _globalSearchQuery = MutableStateFlow("")
    val globalSearchQuery: StateFlow<String> = _globalSearchQuery.asStateFlow()

    val globalSearchResults: StateFlow<GlobalSearchResults> = combine(
        _globalSearchQuery,
        allArtists,
        allAlbums,
        allTracks,
        playlists,
    ) { rawQuery, artists, albums, tracks, allPlaylists ->
        val q = rawQuery.trim()
        if (q.isEmpty()) {
            GlobalSearchResults(query = "")
        } else {
            GlobalSearchResults(
                query = q,
                artists = artists.filter { it.name.contains(q, ignoreCase = true) }.take(25),
                albums = albums.filter {
                    it.album.contains(q, ignoreCase = true) ||
                        it.albumArtist.contains(q, ignoreCase = true)
                }.take(25),
                songs = tracks.filter {
                    it.title.contains(q, ignoreCase = true) ||
                        it.artist.contains(q, ignoreCase = true) ||
                        it.album.contains(q, ignoreCase = true)
                }.take(50),
                playlists = allPlaylists.filter { it.name.contains(q, ignoreCase = true) }.take(25),
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GlobalSearchResults())

    private val _ambientColors = MutableStateFlow(AmbientColors())
    val ambientColors: StateFlow<AmbientColors> = _ambientColors.asStateFlow()

    private val _currentLyrics = MutableStateFlow<ParsedLyrics?>(null)
    val currentLyrics: StateFlow<ParsedLyrics?> = _currentLyrics.asStateFlow()

    private val _lyricsLoading = MutableStateFlow(false)
    val lyricsLoading: StateFlow<Boolean> = _lyricsLoading.asStateFlow()

    private val _connectionTestMessage = MutableStateFlow<Pair<Boolean, String>?>(null)
    val connectionTestMessage: StateFlow<Pair<Boolean, String>?> = _connectionTestMessage.asStateFlow()

    private val _isTestingConnection = MutableStateFlow(false)
    val isTestingConnection: StateFlow<Boolean> = _isTestingConnection.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()
    private var toastClearJob: Job? = null

    fun showToast(message: String) {
        toastClearJob?.cancel()
        _toastMessage.value = message
        toastClearJob = viewModelScope.launch {
            delay(2_600L)
            _toastMessage.value = null
        }
    }

    private var hasAutoSyncedOnLaunch = false

    init {
        // Keep SMB session manager synced with persisted/session config and auto-sync on app launch
        viewModelScope.launch {
            smbConfigLoaded.collect { config ->
                if (config != null && config.isConfigured) {
                    container.smbSessionManager.setConfig(config)
                    val hasAuthReady = config.isGuest || config.username.isNotBlank()
                    if (hasAuthReady) {
                        viewModelScope.launch(Dispatchers.IO) {
                            container.smbSessionManager.warmUp()
                        }
                    }
                    if (!hasAutoSyncedOnLaunch && hasAuthReady) {
                        hasAutoSyncedOnLaunch = true
                        triggerLibrarySync()
                    }
                }
            }
        }

        // Record each newly played track into persistent 100-song Recently Played history
        viewModelScope.launch(Dispatchers.IO) {
            playbackState
                .map { it.currentTrack?.id }
                .distinctUntilChanged()
                .collect { trackId ->
                    if (trackId != null && trackId > 0L) {
                        container.playHistoryDao.recordPlay(trackId)
                    }
                }
        }

        // Automatically fetch LRC lyrics whenever the active track changes
        viewModelScope.launch {
            playbackState
                .map { it.currentTrack?.lrcSmbPath }
                .distinctUntilChanged()
                .collect { lrcPath ->
                    if (lrcPath.isNullOrBlank()) {
                        _currentLyrics.value = null
                        _lyricsLoading.value = false
                    } else {
                        _lyricsLoading.value = true
                        _currentLyrics.value = container.lyricsRepository.loadLyrics(lrcPath)
                        _lyricsLoading.value = false
                    }
                }
        }
    }

    fun updateAmbientColors(dominant: Int, accent: Int) {
        _ambientColors.value = AmbientColors(dominant, accent)
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setGlobalSearchQuery(query: String) {
        _globalSearchQuery.value = query
    }

    fun observeAlbumTracks(albumKey: String): Flow<List<TrackEntity>> =
        container.libraryDao.observeTracksByAlbum(albumKey)

    fun observeArtistAlbums(artistName: String): Flow<List<AlbumSummary>> =
        container.libraryDao.observeAlbumsByArtist(artistName)

    fun observeArtistTracks(artistName: String): Flow<List<TrackEntity>> =
        container.libraryDao.observeTracksByArtist(artistName)

    fun observePlaylistTracks(playlistId: Long): Flow<List<TrackEntity>> =
        container.playlistDao.observePlaylistTracks(playlistId)

    // Playback actions
    fun playTracks(tracks: List<TrackEntity>, startIndex: Int = 0) {
        container.playbackController.playTracks(tracks, startIndex)
    }

    fun playShuffled(tracks: List<TrackEntity>) {
        if (tracks.isEmpty()) return
        container.playbackController.playTracks(tracks.shuffled(), 0)
    }

    fun addTrackToQueue(track: TrackEntity) {
        container.playbackController.addToQueue(listOf(track))
        showToast("Added \"${track.title}\" to Up Next")
    }

    fun addAlbumToQueue(albumName: String, tracks: List<TrackEntity>) {
        if (tracks.isEmpty()) return
        container.playbackController.addToQueue(tracks)
        showToast("Added \"$albumName\" (${tracks.size} songs) to Up Next")
    }

    fun playQueueIndex(index: Int) = container.playbackController.playQueueIndex(index)
    fun togglePlayPause() = container.playbackController.togglePlayPause()
    fun skipNext() = container.playbackController.skipNext()
    fun skipPrevious() = container.playbackController.skipPrevious()
    fun seekTo(ms: Long) = container.playbackController.seekTo(ms)
    fun seekBy(deltaMs: Long) = container.playbackController.seekBy(deltaMs)
    fun toggleShuffle() = container.playbackController.toggleShuffle()
    fun cycleRepeatMode() = container.playbackController.cycleRepeatMode()

    // Local playlist CRUD
    fun createPlaylist(name: String, initialTrackId: Long? = null) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val playlistId = container.playlistDao.insertPlaylist(PlaylistEntity(name = trimmed))
            if (initialTrackId != null) {
                container.playlistDao.addTrackToPlaylist(playlistId, initialTrackId)
                val trackTitle = container.libraryDao.getTrackById(initialTrackId)?.title ?: "Track"
                showToast("Added \"$trackTitle\" to $trimmed")
            } else {
                showToast("Created playlist \"$trimmed\"")
            }
        }
    }

    fun renamePlaylist(playlistId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            container.playlistDao.renamePlaylist(playlistId, trimmed)
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val playlistName = container.playlistDao.getPlaylistName(playlistId)
            container.playlistDao.deletePlaylist(playlistId)
            if (playlistName != null) {
                showToast("Deleted playlist \"$playlistName\"")
            }
        }
    }

    fun addTrackToPlaylist(playlistId: Long, trackId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            container.playlistDao.addTrackToPlaylist(playlistId, trackId)
            val trackTitle = container.libraryDao.getTrackById(trackId)?.title ?: "Track"
            val playlistName = container.playlistDao.getPlaylistName(playlistId) ?: "playlist"
            showToast("Added \"$trackTitle\" to $playlistName")
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, trackId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val trackTitle = container.libraryDao.getTrackById(trackId)?.title ?: "Track"
            val playlistName = container.playlistDao.getPlaylistName(playlistId) ?: "playlist"
            container.playlistDao.removeTrackFromPlaylist(playlistId, trackId)
            showToast("Removed \"$trackTitle\" from $playlistName")
        }
    }

    // SMB discovery, share browsing, connection & sync actions
    fun scanNetworkForSmbServers() {
        if (_isScanningNetwork.value) return
        viewModelScope.launch {
            _isScanningNetwork.value = true
            _lanScannedServers.value = container.lanServerDiscovery.scanLocalSubnet()
            _isScanningNetwork.value = false
        }
    }

    fun fetchSharesForServer(config: SmbShareConfig) {
        if (config.host.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            _isLoadingShares.value = true
            _sharesError.value = null
            val result = container.smbSessionManager.listShares(config)
            result.fold(
                onSuccess = { shares ->
                    _availableShares.value = shares
                    if (shares.isEmpty()) {
                        _sharesError.value = "No shared folders found on ${config.host}."
                    }
                },
                onFailure = { err ->
                    _availableShares.value = emptyList()
                    _sharesError.value = err.message ?: "Unable to list shares."
                }
            )
            _isLoadingShares.value = false
        }
    }

    fun testSmbConnection(config: SmbShareConfig) {
        viewModelScope.launch(Dispatchers.IO) {
            _isTestingConnection.value = true
            _connectionTestMessage.value = null
            val result = container.smbSessionManager.testConnection(config)
            _connectionTestMessage.value = result.fold(
                onSuccess = { count -> true to "Connected! Found $count items in root folder." },
                onFailure = { err -> false to (err.message ?: "Unable to connect to SMB share.") }
            )
            _isTestingConnection.value = false
        }
    }

    fun saveAndSyncSmbConfig(config: SmbShareConfig, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            container.smbConfigRepository.saveConfig(config)
            container.smbSessionManager.setConfig(config)
            triggerLibrarySync()
            onSaved()
        }
    }

    fun triggerLibrarySync() {
        LibrarySyncWorker.enqueue(app)
    }

    fun setKeepScreenOn(enabled: Boolean) {
        viewModelScope.launch {
            container.smbConfigRepository.setKeepScreenOn(enabled)
        }
    }

    fun clearLocalLibrary() {
        viewModelScope.launch(Dispatchers.IO) {
            container.libraryDao.clearAllTracks()
            container.artworkCacheManager.clearAll()
            container.lyricsRepository.clearCache()
        }
    }
}
