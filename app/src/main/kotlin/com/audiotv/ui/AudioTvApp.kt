package com.audiotv.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.audiotv.data.db.AlbumSummary
import com.audiotv.data.db.ArtistSummary
import com.audiotv.data.db.PlaylistSummary
import com.audiotv.data.db.TrackEntity
import com.audiotv.ui.components.AmbientBackdrop
import com.audiotv.ui.components.MiniPlayerBar
import com.audiotv.ui.screens.AddToPlaylistDialog
import com.audiotv.ui.screens.AlbumDetailScreen
import com.audiotv.ui.screens.AlbumsScreen
import com.audiotv.ui.screens.ArtistDetailScreen
import com.audiotv.ui.screens.ArtistsScreen
import com.audiotv.ui.screens.HomeScreen
import com.audiotv.ui.screens.NowPlayingScreen
import com.audiotv.ui.screens.PlaylistDetailScreen
import com.audiotv.ui.screens.PlaylistsScreen
import com.audiotv.ui.screens.SearchScreen
import com.audiotv.ui.screens.SmbSetupScreen
import com.audiotv.ui.screens.SongsScreen
import com.audiotv.ui.theme.AudioTvColors

private enum class TopDestination(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Home),
    SEARCH("Search", Icons.Rounded.Search),
    ALBUMS("Albums", Icons.Rounded.Album),
    ARTISTS("Artists", Icons.Rounded.Person),
    SONGS("Songs", Icons.Rounded.MusicNote),
    PLAYLISTS("Playlists", Icons.AutoMirrored.Rounded.QueueMusic),
    NOW_PLAYING("Now Playing", Icons.Rounded.GraphicEq),
    SMB_SERVER("SMB Server", Icons.Rounded.SettingsEthernet),
}

private sealed interface DetailRoute {
    data class Album(val album: AlbumSummary) : DetailRoute
    data class Artist(val artist: ArtistSummary) : DetailRoute
    data class Playlist(val playlist: PlaylistSummary) : DetailRoute
    data object RecentlyPlayed : DetailRoute
}

@Composable
fun AudioTvApp(viewModel: AudioTvViewModel) {
    val smbConfigLoaded by viewModel.smbConfigLoaded.collectAsStateWithLifecycle()
    val smbConfig by viewModel.smbConfig.collectAsStateWithLifecycle()
    val isStartupReady by viewModel.isStartupReady.collectAsStateWithLifecycle()
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val homeAlbums by viewModel.homeAlbums.collectAsStateWithLifecycle()
    val allAlbums by viewModel.allAlbums.collectAsStateWithLifecycle()
    val homeArtists by viewModel.homeArtists.collectAsStateWithLifecycle()
    val allArtists by viewModel.allArtists.collectAsStateWithLifecycle()
    val recentlyPlayedTracks by viewModel.recentlyPlayedTracks.collectAsStateWithLifecycle()
    val filteredTracks by viewModel.filteredTracks.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val globalSearchQuery by viewModel.globalSearchQuery.collectAsStateWithLifecycle()
    val globalSearchResults by viewModel.globalSearchResults.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val trackCount by viewModel.trackCount.collectAsStateWithLifecycle()
    val lastSyncTimeMs by viewModel.lastSyncTimeMs.collectAsStateWithLifecycle()
    val keepScreenOn by viewModel.keepScreenOn.collectAsStateWithLifecycle()
    val discoveredServers by viewModel.discoveredServers.collectAsStateWithLifecycle()
    val isScanningNetwork by viewModel.isScanningNetwork.collectAsStateWithLifecycle()
    val availableShares by viewModel.availableShares.collectAsStateWithLifecycle()
    val isLoadingShares by viewModel.isLoadingShares.collectAsStateWithLifecycle()
    val sharesError by viewModel.sharesError.collectAsStateWithLifecycle()
    val ambientColors by viewModel.ambientColors.collectAsStateWithLifecycle()
    val currentLyrics by viewModel.currentLyrics.collectAsStateWithLifecycle()
    val lyricsLoading by viewModel.lyricsLoading.collectAsStateWithLifecycle()
    val isTestingConnection by viewModel.isTestingConnection.collectAsStateWithLifecycle()
    val connectionTestMessage by viewModel.connectionTestMessage.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()

    val context = LocalContext.current
    var selectedDestination by remember { mutableStateOf(TopDestination.HOME) }
    var detailStack by remember { mutableStateOf<List<DetailRoute>>(emptyList()) }
    var isNowPlayingOpen by remember { mutableStateOf(false) }
    var trackForPlaylistDialog by remember { mutableStateOf<TrackEntity?>(null) }
    var showExitDialog by remember { mutableStateOf(false) }
    var hasInitializedRoute by remember { mutableStateOf(false) }
    var initialContentFocusPending by remember { mutableStateOf(false) }
    var contentFocusTrigger by remember { mutableIntStateOf(0) }

    // Persistent scroll states hoisted above detail & Now Playing transitions so backing out
    // always returns to the exact scroll position on every screen.
    val homeListState = rememberLazyListState()
    val searchListState = rememberLazyListState()
    val albumsGridState = rememberLazyGridState()
    val artistsGridState = rememberLazyGridState()
    val songsListState = rememberLazyListState()
    val playlistsGridState = rememberLazyGridState()
    val detailListStates = remember { mutableMapOf<String, LazyListState>() }

    // Remember the last clicked item per section so D-pad focus snaps right back onto it on Back
    var restoreFocusAlbumKey by remember { mutableStateOf<String?>(null) }
    var restoreFocusArtistName by remember { mutableStateOf<String?>(null) }
    var restoreFocusTrackId by remember { mutableStateOf<Long?>(null) }
    var restoreFocusPlaylistId by remember { mutableStateOf<Long?>(null) }

    val activeDetail: DetailRoute? = detailStack.lastOrNull()

    fun pushDetail(route: DetailRoute) {
        detailStack = detailStack + route
    }

    fun popDetail() {
        if (detailStack.isNotEmpty()) {
            detailStack = detailStack.dropLast(1)
            contentFocusTrigger++
        }
    }

    // Wait until both DataStore config and Room track count have loaded before routing
    LaunchedEffect(isStartupReady) {
        if (isStartupReady && !hasInitializedRoute) {
            hasInitializedRoute = true
            val cfg = smbConfigLoaded
            if (trackCount == 0 && (cfg == null || !cfg.isConfigured)) {
                selectedDestination = TopDestination.SMB_SERVER
            } else {
                selectedDestination = TopDestination.HOME
            }
            initialContentFocusPending = true
        }
    }

    // Show clean startup loading bar until local library & SMB config are determined
    if (!isStartupReady || !hasInitializedRoute) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AudioTvColors.Background),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = AudioTvColors.TextSecondary,
                    modifier = Modifier.size(56.dp),
                )
                Text(
                    text = "Loading library...",
                    style = MaterialTheme.typography.headlineMedium,
                    color = AudioTvColors.TextPrimary,
                )
                LinearProgressIndicator(
                    color = AudioTvColors.TextSecondary,
                    trackColor = AudioTvColors.SurfaceElevated,
                    modifier = Modifier
                        .width(320.dp)
                        .height(6.dp),
                )
            }
        }
        return
    }

    // Handle TV remote Back button: Now Playing -> Detail breadcrumb stack -> Section -> Home -> Exit Modal
    BackHandler(enabled = true) {
        when {
            showExitDialog -> {
                showExitDialog = false
            }
            isNowPlayingOpen -> {
                isNowPlayingOpen = false
                contentFocusTrigger++
            }
            detailStack.isNotEmpty() -> {
                popDetail()
            }
            selectedDestination != TopDestination.HOME -> {
                selectedDestination = TopDestination.HOME
                contentFocusTrigger++
            }
            else -> {
                showExitDialog = true
            }
        }
    }

    // Full-screen Now Playing mode (preserves underlying section & detail breadcrumb stack!)
    if (isNowPlayingOpen) {
        NowPlayingScreen(
            playbackState = playbackState,
            lyrics = currentLyrics,
            lyricsLoading = lyricsLoading,
            keepScreenOn = keepScreenOn,
            onBack = {
                isNowPlayingOpen = false
                contentFocusTrigger++
            },
            onTogglePlayPause = viewModel::togglePlayPause,
            onSkipNext = viewModel::skipNext,
            onSkipPrevious = viewModel::skipPrevious,
            onSeekTo = viewModel::seekTo,
            onSeekBy = viewModel::seekBy,
            onToggleShuffle = viewModel::toggleShuffle,
            onCycleRepeat = viewModel::cycleRepeatMode,
            onPlayQueueIndex = viewModel::playQueueIndex,
            onAddCurrentToPlaylist = { trackForPlaylistDialog = it },
        )
    } else {
        // Keep the TV awake while audio is actively playing (even when browsing library screens),
        // and allow normal TV sleep whenever playback is paused, stopped, or idle.
        val hostView = androidx.compose.ui.platform.LocalView.current
        androidx.compose.runtime.DisposableEffect(playbackState.isPlaying, keepScreenOn) {
            val window = (context as? Activity)?.window
            val shouldStayAwake = playbackState.isPlaying && keepScreenOn
            hostView.keepScreenOn = shouldStayAwake
            if (shouldStayAwake) {
                window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            onDispose {
                hostView.keepScreenOn = false
                window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        var isRailExpanded by remember { mutableStateOf(false) }
        val contentFocusRequester = remember { FocusRequester() }

        val railWidth by animateDpAsState(
            targetValue = if (isRailExpanded) 216.dp else 76.dp,
            animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
            label = "railWidth"
        )
        val labelAlpha by animateFloatAsState(
            targetValue = if (isRailExpanded) 1f else 0f,
            animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
            label = "railLabelAlpha"
        )
        val scrimAlpha by animateFloatAsState(
            targetValue = if (isRailExpanded) 0.50f else 0f,
            animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
            label = "railScrimAlpha"
        )

        LaunchedEffect(selectedDestination, contentFocusTrigger, initialContentFocusPending, homeAlbums.isNotEmpty()) {
            val shouldFocusInitial = initialContentFocusPending &&
                (selectedDestination != TopDestination.HOME || homeAlbums.isNotEmpty() || trackCount == 0)
            val hasPendingItemRestore = activeDetail == null && when (selectedDestination) {
                TopDestination.ALBUMS -> restoreFocusAlbumKey != null
                TopDestination.ARTISTS -> restoreFocusArtistName != null
                TopDestination.SONGS -> restoreFocusTrackId != null
                TopDestination.PLAYLISTS -> restoreFocusPlaylistId != null
                else -> false
            }
            if (contentFocusTrigger > 0 || shouldFocusInitial) {
                isRailExpanded = false
                if (!hasPendingItemRestore) {
                    withFrameNanos { }
                    withFrameNanos { }
                    val focused = runCatching { contentFocusRequester.requestFocus() }.isSuccess
                    if (focused && shouldFocusInitial) {
                        initialContentFocusPending = false
                    }
                }
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            AmbientBackdrop(
                dominantColor = ambientColors.dominant,
                accentColor = ambientColors.accent,
            )

            // Main content area permanently inset by 76dp so the collapsed icon rail NEVER overlaps content
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 76.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(contentFocusRequester)
                        .focusGroup()
                ) {
                        when (val detail = activeDetail) {
                            is DetailRoute.Album -> {
                                val tracks by viewModel.observeAlbumTracks(detail.album.albumKey)
                                    .collectAsStateWithLifecycle(initialValue = emptyList())
                                val albumListState = detailListStates.getOrPut("album:${detail.album.albumKey}") {
                                    LazyListState()
                                }
                                AlbumDetailScreen(
                                    album = detail.album,
                                    tracks = tracks,
                                    currentPlayingTrackId = playbackState.currentTrack?.id,
                                    onBack = { popDetail() },
                                    onPlayTracks = { list, idx ->
                                        viewModel.playTracks(list, idx)
                                        isNowPlayingOpen = true
                                    },
                                    onAddAlbumToQueue = { list ->
                                        viewModel.addAlbumToQueue(detail.album.album, list)
                                    },
                                    onAddTrackToQueue = viewModel::addTrackToQueue,
                                    onAddTrackToPlaylist = { trackForPlaylistDialog = it },
                                    onFocusPalette = viewModel::updateAmbientColors,
                                    listState = albumListState,
                                )
                            }

                            is DetailRoute.Artist -> {
                                val artistAlbums by viewModel.observeArtistAlbums(detail.artist.name)
                                    .collectAsStateWithLifecycle(initialValue = emptyList())
                                val artistTracks by viewModel.observeArtistTracks(detail.artist.name)
                                    .collectAsStateWithLifecycle(initialValue = emptyList())
                                val artistListState = detailListStates.getOrPut("artist:${detail.artist.name}") {
                                    LazyListState()
                                }
                                ArtistDetailScreen(
                                    artist = detail.artist,
                                    albums = artistAlbums,
                                    tracks = artistTracks,
                                    currentPlayingTrackId = playbackState.currentTrack?.id,
                                    onBack = { popDetail() },
                                    onAlbumClick = { album -> pushDetail(DetailRoute.Album(album)) },
                                    onPlayTracks = { list, idx ->
                                        viewModel.playTracks(list, idx)
                                        isNowPlayingOpen = true
                                    },
                                    onShuffleTracks = { list ->
                                        viewModel.playShuffled(list)
                                        isNowPlayingOpen = true
                                    },
                                    onAddTrackToQueue = viewModel::addTrackToQueue,
                                    onAddTrackToPlaylist = { trackForPlaylistDialog = it },
                                    onFocusPalette = viewModel::updateAmbientColors,
                                    listState = artistListState,
                                )
                            }

                            is DetailRoute.Playlist -> {
                                val playlistTracks by viewModel.observePlaylistTracks(detail.playlist.id)
                                    .collectAsStateWithLifecycle(initialValue = emptyList())
                                val playlistListState = detailListStates.getOrPut("playlist:${detail.playlist.id}") {
                                    LazyListState()
                                }
                                PlaylistDetailScreen(
                                    playlist = detail.playlist,
                                    tracks = playlistTracks,
                                    currentPlayingTrackId = playbackState.currentTrack?.id,
                                    onBack = { popDetail() },
                                    onPlayTracks = { list, idx ->
                                        viewModel.playTracks(list, idx)
                                        isNowPlayingOpen = true
                                    },
                                    onShuffleTracks = { list ->
                                        viewModel.playShuffled(list)
                                        isNowPlayingOpen = true
                                    },
                                    onRemoveTrack = { trackId ->
                                        viewModel.removeTrackFromPlaylist(detail.playlist.id, trackId)
                                    },
                                    onAddTrackToQueue = viewModel::addTrackToQueue,
                                    onFocusPalette = viewModel::updateAmbientColors,
                                    listState = playlistListState,
                                )
                            }

                            is DetailRoute.RecentlyPlayed -> {
                                val firstTrack = recentlyPlayedTracks.firstOrNull()
                                val recentlyPlayedSummary = PlaylistSummary(
                                    id = -1L,
                                    name = "Recently Played",
                                    trackCount = recentlyPlayedTracks.size,
                                    totalDurationMs = recentlyPlayedTracks.sumOf { it.durationMs },
                                    artworkPath = firstTrack?.artworkPath,
                                    dominantColor = firstTrack?.dominantColor ?: TrackEntity.DEFAULT_DOMINANT_COLOR,
                                    accentColor = firstTrack?.accentColor ?: TrackEntity.DEFAULT_ACCENT_COLOR,
                                    updatedAtMs = System.currentTimeMillis(),
                                )
                                val recentListState = detailListStates.getOrPut("recent") { LazyListState() }
                                PlaylistDetailScreen(
                                    playlist = recentlyPlayedSummary,
                                    tracks = recentlyPlayedTracks,
                                    currentPlayingTrackId = playbackState.currentTrack?.id,
                                    onBack = { popDetail() },
                                    onPlayTracks = { list, idx ->
                                        viewModel.playTracks(list, idx)
                                        isNowPlayingOpen = true
                                    },
                                    onShuffleTracks = { list ->
                                        viewModel.playShuffled(list)
                                        isNowPlayingOpen = true
                                    },
                                    onRemoveTrack = null,
                                    onAddTrackToQueue = viewModel::addTrackToQueue,
                                    onAddTrackToPlaylist = { trackForPlaylistDialog = it },
                                    onFocusPalette = viewModel::updateAmbientColors,
                                    listState = recentListState,
                                )
                            }

                            null -> when (selectedDestination) {
                                TopDestination.HOME -> HomeScreen(
                                    featuredAlbums = homeAlbums,
                                    totalAlbumCount = allAlbums.size,
                                    featuredArtists = homeArtists,
                                    totalArtistCount = allArtists.size,
                                    playlists = playlists,
                                    recentlyPlayedTracks = recentlyPlayedTracks,
                                    syncState = syncState,
                                    isShareConfigured = smbConfig.isConfigured,
                                    onAlbumClick = { pushDetail(DetailRoute.Album(it)) },
                                    onViewAllAlbums = {
                                        detailStack = emptyList()
                                        selectedDestination = TopDestination.ALBUMS
                                        contentFocusTrigger++
                                    },
                                    onArtistClick = { pushDetail(DetailRoute.Artist(it)) },
                                    onViewAllArtists = {
                                        detailStack = emptyList()
                                        selectedDestination = TopDestination.ARTISTS
                                        contentFocusTrigger++
                                    },
                                    onPlaylistClick = { pushDetail(DetailRoute.Playlist(it)) },
                                    onViewAllPlaylists = {
                                        detailStack = emptyList()
                                        selectedDestination = TopDestination.PLAYLISTS
                                        contentFocusTrigger++
                                    },
                                    onRecentlyPlayedTrackClick = { list, idx ->
                                        viewModel.playTracks(list, idx)
                                        isNowPlayingOpen = true
                                    },
                                    onViewAllRecentlyPlayed = {
                                        pushDetail(DetailRoute.RecentlyPlayed)
                                    },
                                    onFocusPalette = viewModel::updateAmbientColors,
                                    onOpenSmbSetup = { selectedDestination = TopDestination.SMB_SERVER },
                                    onSyncNow = viewModel::triggerLibrarySync,
                                    listState = homeListState,
                                )

                                TopDestination.SEARCH -> SearchScreen(
                                    query = globalSearchQuery,
                                    results = globalSearchResults,
                                    currentPlayingTrackId = playbackState.currentTrack?.id,
                                    onQueryChange = viewModel::setGlobalSearchQuery,
                                    onArtistClick = { pushDetail(DetailRoute.Artist(it)) },
                                    onAlbumClick = { pushDetail(DetailRoute.Album(it)) },
                                    onPlaylistClick = { pushDetail(DetailRoute.Playlist(it)) },
                                    onPlayTrack = { list, idx ->
                                        viewModel.playTracks(list, idx)
                                        isNowPlayingOpen = true
                                    },
                                    onAddTrackToQueue = viewModel::addTrackToQueue,
                                    onAddTrackToPlaylist = { trackForPlaylistDialog = it },
                                    onFocusPalette = viewModel::updateAmbientColors,
                                    listState = searchListState,
                                )

                                TopDestination.ALBUMS -> AlbumsScreen(
                                    albums = allAlbums,
                                    onAlbumClick = { album ->
                                        restoreFocusAlbumKey = album.albumKey
                                        pushDetail(DetailRoute.Album(album))
                                    },
                                    onFocusPalette = viewModel::updateAmbientColors,
                                    gridState = albumsGridState,
                                    restoreFocusAlbumKey = restoreFocusAlbumKey,
                                    onFocusRestored = { restoreFocusAlbumKey = null },
                                )

                                TopDestination.ARTISTS -> ArtistsScreen(
                                    artists = allArtists,
                                    onArtistClick = { artist ->
                                        restoreFocusArtistName = artist.name
                                        pushDetail(DetailRoute.Artist(artist))
                                    },
                                    onFocusPalette = viewModel::updateAmbientColors,
                                    gridState = artistsGridState,
                                    restoreFocusArtistName = restoreFocusArtistName,
                                    onFocusRestored = { restoreFocusArtistName = null },
                                )

                                TopDestination.SONGS -> SongsScreen(
                                    tracks = filteredTracks,
                                    searchQuery = searchQuery,
                                    currentPlayingTrackId = playbackState.currentTrack?.id,
                                    onSearchQueryChange = viewModel::setSearchQuery,
                                    onPlayTrack = { list, idx ->
                                        restoreFocusTrackId = list.getOrNull(idx)?.id
                                        viewModel.playTracks(list, idx)
                                        isNowPlayingOpen = true
                                    },
                                    onShuffleAll = { list ->
                                        viewModel.playShuffled(list)
                                        isNowPlayingOpen = true
                                    },
                                    onAddTrackToQueue = viewModel::addTrackToQueue,
                                    onAddTrackToPlaylist = { trackForPlaylistDialog = it },
                                    onFocusPalette = viewModel::updateAmbientColors,
                                    listState = songsListState,
                                    restoreFocusTrackId = restoreFocusTrackId,
                                    onFocusRestored = { restoreFocusTrackId = null },
                                )

                                TopDestination.PLAYLISTS -> PlaylistsScreen(
                                    playlists = playlists,
                                    onPlaylistClick = { playlist ->
                                        restoreFocusPlaylistId = playlist.id
                                        pushDetail(DetailRoute.Playlist(playlist))
                                    },
                                    onCreatePlaylist = { name -> viewModel.createPlaylist(name) },
                                    onDeletePlaylist = viewModel::deletePlaylist,
                                    onFocusPalette = viewModel::updateAmbientColors,
                                    gridState = playlistsGridState,
                                    restoreFocusPlaylistId = restoreFocusPlaylistId,
                                    onFocusRestored = { restoreFocusPlaylistId = null },
                                )

                                TopDestination.SMB_SERVER -> SmbSetupScreen(
                                    savedConfig = smbConfig,
                                    discoveredServers = discoveredServers,
                                    isScanningNetwork = isScanningNetwork,
                                    availableShares = availableShares,
                                    isLoadingShares = isLoadingShares,
                                    sharesError = sharesError,
                                    syncState = syncState,
                                    trackCount = trackCount,
                                    lastSyncTimeMs = lastSyncTimeMs,
                                    keepScreenOn = keepScreenOn,
                                    isTestingConnection = isTestingConnection,
                                    connectionTestMessage = connectionTestMessage,
                                    onScanNetwork = viewModel::scanNetworkForSmbServers,
                                    onBrowseShares = viewModel::fetchSharesForServer,
                                    onTestConnection = viewModel::testSmbConnection,
                                    onSaveAndSync = { cfg ->
                                        viewModel.saveAndSyncSmbConfig(cfg) {
                                            detailStack = emptyList()
                                            selectedDestination = TopDestination.HOME
                                        }
                                    },
                                    onSyncNow = viewModel::triggerLibrarySync,
                                    onKeepScreenOnChange = viewModel::setKeepScreenOn,
                                    onClearLibrary = viewModel::clearLocalLibrary,
                                )

                                TopDestination.NOW_PLAYING -> Unit
                            }
                        }
                    }

                if (playbackState.currentTrack != null) {
                    Box(modifier = Modifier.padding(horizontal = 36.dp, vertical = 8.dp)) {
                        MiniPlayerBar(
                            playbackState = playbackState,
                            onOpenNowPlaying = { isNowPlayingOpen = true },
                        )
                    }
                }
            }

            // Soft GPU-composited scrim when rail is expanded
            if (scrimAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 76.dp)
                        .graphicsLayer { alpha = scrimAlpha }
                        .background(AudioTvColors.Background)
                )
            }

            // Lightweight GPU-animated side navigation rail (zero content reflow)
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(railWidth)
                    .clipToBounds()
                    .background(AudioTvColors.Background.copy(alpha = 0.96f))
                    .onFocusChanged { focusState ->
                        isRailExpanded = focusState.hasFocus
                    }
                    .padding(horizontal = 12.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.Start,
            ) {
                TopDestination.entries.forEach { dest ->
                    val isSelected = selectedDestination == dest && detailStack.isEmpty()
                    Surface(
                        onClick = {
                            isRailExpanded = false
                            if (dest == TopDestination.NOW_PLAYING) {
                                isNowPlayingOpen = true
                            } else {
                                detailStack = emptyList()
                                selectedDestination = dest
                                contentFocusTrigger++
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = ClickableSurfaceDefaults.shape(RectangleShape),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = if (isSelected) AudioTvColors.SurfaceElevated else Color.Transparent,
                            contentColor = if (isSelected) AudioTvColors.TextPrimary else AudioTvColors.TextMuted,
                            focusedContainerColor = AudioTvColors.TextPrimary,
                            focusedContentColor = AudioTvColors.Background,
                        ),
                        border = ClickableSurfaceDefaults.border(
                            focusedBorder = Border(BorderStroke(2.dp, AudioTvColors.FocusBorder), shape = RectangleShape)
                        ),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Icon(
                                imageVector = dest.icon,
                                contentDescription = dest.label,
                                modifier = Modifier.size(24.dp),
                            )
                            Text(
                                text = dest.label,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.graphicsLayer { alpha = labelAlpha },
                            )
                        }
                    }
                }
            }
        }
    }

    trackForPlaylistDialog?.let { track ->
        AddToPlaylistDialog(
            track = track,
            playlists = playlists,
            onDismiss = { trackForPlaylistDialog = null },
            onSelectPlaylist = { playlistId ->
                viewModel.addTrackToPlaylist(playlistId, track.id)
                trackForPlaylistDialog = null
            },
            onCreateAndAdd = { newName ->
                viewModel.createPlaylist(newName, initialTrackId = track.id)
                trackForPlaylistDialog = null
            }
        )
    }

    if (showExitDialog) {
        val cancelFocusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { cancelFocusRequester.requestFocus() }
        }
        Dialog(onDismissRequest = { showExitDialog = false }) {
            Column(
                modifier = Modifier
                    .width(420.dp)
                    .background(AudioTvColors.Surface)
                    .border(1.5.dp, AudioTvColors.GlassBorder, RectangleShape)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = "Exit AudioTV?",
                    style = MaterialTheme.typography.headlineMedium,
                    color = AudioTvColors.TextPrimary,
                )
                Text(
                    text = "Are you sure you want to close the application?",
                    style = MaterialTheme.typography.bodyLarge,
                    color = AudioTvColors.TextSecondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(
                        onClick = { showExitDialog = false },
                        modifier = Modifier.focusRequester(cancelFocusRequester),
                    ) {
                        Text("Cancel")
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Button(
                        onClick = {
                            showExitDialog = false
                            (context as? Activity)?.finish()
                        },
                        colors = ButtonDefaults.colors(
                            containerColor = AudioTvColors.Primary,
                            contentColor = AudioTvColors.OnPrimary,
                            focusedContainerColor = AudioTvColors.TextPrimary,
                            focusedContentColor = AudioTvColors.Background,
                        ),
                    ) {
                        Text("Exit")
                    }
                }
            }
        }
    }

    // TV Toast notification overlay (visible across all screens including Now Playing)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = 36.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = toastMessage != null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(240)),
        ) {
            toastMessage?.let { msg ->
                Box(
                    modifier = Modifier
                        .background(AudioTvColors.SurfaceElevated)
                        .border(1.5.dp, AudioTvColors.GlassBorder, RectangleShape)
                        .padding(horizontal = 24.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.titleMedium,
                        color = AudioTvColors.TextPrimary,
                    )
                }
            }
        }
    }
}
