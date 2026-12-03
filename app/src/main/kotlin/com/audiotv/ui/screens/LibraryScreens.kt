package com.audiotv.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.audiotv.data.db.AlbumSummary
import com.audiotv.data.db.ArtistSummary
import com.audiotv.data.db.PlaylistSummary
import com.audiotv.data.db.TrackEntity
import com.audiotv.indexing.SyncState
import com.audiotv.ui.GlobalSearchResults
import com.audiotv.ui.components.AddToQueueIcon
import com.audiotv.ui.components.AlbumArtworkImage
import com.audiotv.ui.components.ArtworkCard
import com.audiotv.ui.components.TvTextField
import com.audiotv.ui.components.ViewAllCard
import com.audiotv.ui.components.formatDuration
import com.audiotv.ui.theme.AudioTvColors
import com.audiotv.ui.theme.contrastingOnColor
import com.audiotv.ui.theme.ensureAccessibleOnDark

@Composable
fun HomeScreen(
    featuredAlbums: List<AlbumSummary>,
    totalAlbumCount: Int,
    featuredArtists: List<ArtistSummary>,
    totalArtistCount: Int,
    playlists: List<PlaylistSummary>,
    recentlyPlayedTracks: List<TrackEntity>,
    syncState: SyncState,
    isShareConfigured: Boolean,
    onAlbumClick: (AlbumSummary) -> Unit,
    onViewAllAlbums: () -> Unit,
    onArtistClick: (ArtistSummary) -> Unit,
    onViewAllArtists: () -> Unit,
    onPlaylistClick: (PlaylistSummary) -> Unit,
    onViewAllPlaylists: () -> Unit,
    onRecentlyPlayedTrackClick: (List<TrackEntity>, Int) -> Unit,
    onViewAllRecentlyPlayed: () -> Unit,
    onFocusPalette: (Int, Int) -> Unit,
    onOpenSmbSetup: () -> Unit,
    onSyncNow: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
) {
    if (!isShareConfigured || (featuredAlbums.isEmpty() && featuredArtists.isEmpty() && recentlyPlayedTracks.isEmpty())) {
        EmptyLibraryState(
            isShareConfigured = isShareConfigured,
            syncState = syncState,
            onOpenSmbSetup = onOpenSmbSetup,
            onSyncNow = onSyncNow,
        )
        return
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 36.dp, end = 36.dp, top = 20.dp, bottom = 72.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        if (syncState.isSyncing) {
            item(key = "sync_banner") {
                SyncStatusBanner(syncState = syncState)
            }
        }

        if (featuredAlbums.isNotEmpty()) {
            item(key = "random_albums") {
                SectionHeader(title = "Albums", subtitle = "$totalAlbumCount albums")
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp),
                ) {
                    items(featuredAlbums, key = { it.albumKey }) { album ->
                        ArtworkCard(
                            title = album.album,
                            subtitle = album.albumArtist,
                            artworkPath = album.artworkPath,
                            dominantColor = album.dominantColor,
                            onClick = { onAlbumClick(album) },
                            onFocused = { onFocusPalette(album.dominantColor, album.accentColor) },
                        )
                    }
                    item(key = "view_all_albums") {
                        ViewAllCard(
                            title = "View All Albums",
                            subtitle = "$totalAlbumCount albums",
                            onClick = onViewAllAlbums,
                        )
                    }
                }
            }
        }

        if (featuredArtists.isNotEmpty()) {
            item(key = "artists_row") {
                SectionHeader(title = "Artists", subtitle = "$totalArtistCount artists")
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp),
                ) {
                    items(featuredArtists, key = { it.name }) { artist ->
                        ArtworkCard(
                            title = artist.name,
                            subtitle = "${artist.albumCount} albums • ${artist.trackCount} songs",
                            artworkPath = artist.artworkPath,
                            dominantColor = artist.dominantColor,
                            cardWidth = 176.dp,
                            mosaicArtworkPaths = artist.distinctArtworkPaths,
                            mosaicSeedKey = artist.name.hashCode().toLong(),
                            onClick = { onArtistClick(artist) },
                            onFocused = { onFocusPalette(artist.dominantColor, artist.accentColor) },
                        )
                    }
                    item(key = "view_all_artists") {
                        ViewAllCard(
                            title = "View All Artists",
                            subtitle = "$totalArtistCount artists",
                            cardWidth = 176.dp,
                            onClick = onViewAllArtists,
                        )
                    }
                }
            }
        }

        item(key = "playlists_row") {
            SectionHeader(title = "Playlists", subtitle = "${playlists.size} playlists")
            Spacer(modifier = Modifier.height(6.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp),
            ) {
                items(playlists.take(8), key = { it.id }) { playlist ->
                    ArtworkCard(
                        title = playlist.name,
                        subtitle = "${playlist.trackCount} songs • ${formatDuration(playlist.totalDurationMs)}",
                        artworkPath = playlist.artworkPath,
                        dominantColor = playlist.dominantColor,
                        mosaicArtworkPaths = playlist.distinctArtworkPaths,
                        mosaicSeedKey = playlist.id,
                        onClick = { onPlaylistClick(playlist) },
                        onFocused = { onFocusPalette(playlist.dominantColor, playlist.accentColor) },
                    )
                }
                item(key = "view_all_playlists") {
                    ViewAllCard(
                        title = "View All Playlists",
                        subtitle = if (playlists.isEmpty()) "Create a playlist" else "${playlists.size} playlists",
                        onClick = onViewAllPlaylists,
                    )
                }
            }
        }

        if (recentlyPlayedTracks.isNotEmpty()) {
            item(key = "recently_played_row") {
                SectionHeader(title = "Recently Played", subtitle = "Last ${recentlyPlayedTracks.size} songs played")
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp),
                ) {
                    itemsIndexed(recentlyPlayedTracks.take(8), key = { idx, t -> "rp_${t.id}_$idx" }) { index, track ->
                        ArtworkCard(
                            title = track.title,
                            subtitle = track.artist,
                            artworkPath = track.artworkPath,
                            dominantColor = track.dominantColor,
                            cardWidth = 168.dp,
                            onClick = { onRecentlyPlayedTrackClick(recentlyPlayedTracks, index) },
                            onFocused = { onFocusPalette(track.dominantColor, track.accentColor) },
                        )
                    }
                    item(key = "view_all_recently_played") {
                        ViewAllCard(
                            title = "Recently Played",
                            subtitle = "All ${recentlyPlayedTracks.size} songs",
                            cardWidth = 168.dp,
                            onClick = onViewAllRecentlyPlayed,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FeaturedAlbumHero(
    album: AlbumSummary,
    onOpenAlbum: () -> Unit,
    onFocusPalette: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RectangleShape)
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        Color(album.dominantColor).copy(alpha = 0.72f),
                        AudioTvColors.Surface.copy(alpha = 0.90f),
                    )
                )
            )
            .padding(28.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            AlbumArtworkImage(
                artworkPath = album.artworkPath,
                contentDescription = album.album,
                cornerRadius = 0.dp,
                fallbackColor = Color(album.dominantColor),
                modifier = Modifier.size(190.dp),
            )
            val accent = ensureAccessibleOnDark(album.accentColor)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "FEATURED IN YOUR LIBRARY",
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = album.album,
                    style = MaterialTheme.typography.displaySmall,
                    color = AudioTvColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(6.dp))
                val meta = buildString {
                    append(album.albumArtist)
                    if (album.year > 0) append(" • ${album.year}")
                    append(" • ${album.trackCount} tracks")
                    if (album.totalDurationMs > 0) append(" • ${formatDuration(album.totalDurationMs)}")
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodyLarge,
                    color = AudioTvColors.TextSecondary,
                )
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = onOpenAlbum,
                    modifier = Modifier.onFocusChanged { if (it.isFocused) onFocusPalette() },
                    colors = ButtonDefaults.colors(
                        containerColor = accent,
                        contentColor = contrastingOnColor(accent),
                        focusedContainerColor = AudioTvColors.TextPrimary,
                        focusedContentColor = AudioTvColors.Background,
                    ),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Open Album")
                }
            }
        }
    }
}

@Composable
fun SearchScreen(
    query: String,
    results: GlobalSearchResults,
    currentPlayingTrackId: Long?,
    onQueryChange: (String) -> Unit,
    onArtistClick: (ArtistSummary) -> Unit,
    onAlbumClick: (AlbumSummary) -> Unit,
    onPlaylistClick: (PlaylistSummary) -> Unit,
    onPlayTrack: (List<TrackEntity>, Int) -> Unit,
    onAddTrackToQueue: (TrackEntity) -> Unit,
    onAddTrackToPlaylist: (TrackEntity) -> Unit,
    onFocusPalette: (Int, Int) -> Unit,
    listState: LazyListState = rememberLazyListState(),
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 36.dp, end = 36.dp, top = 24.dp)
    ) {
        SectionHeader(title = "Search", subtitle = "Find artists, albums, songs, and playlists")
        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TvTextField(
                value = query,
                onValueChange = onQueryChange,
                label = "",
                placeholder = "Click to search your music library...",
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = AudioTvColors.TextSecondary) },
                modifier = Modifier.weight(1f),
            )
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    colors = IconButtonDefaults.colors(
                        containerColor = AudioTvColors.SurfaceElevated,
                        contentColor = AudioTvColors.TextPrimary,
                        focusedContainerColor = AudioTvColors.TextPrimary,
                        focusedContentColor = AudioTvColors.Background,
                    ),
                ) {
                    Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        when {
            results.query.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = AudioTvColors.TextMuted,
                            modifier = Modifier.size(56.dp),
                        )
                        Text(
                            text = "Type to search your library",
                            style = MaterialTheme.typography.titleLarge,
                            color = AudioTvColors.TextSecondary,
                        )
                    }
                }
            }

            results.isEmpty -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No results found for \"${results.query}\"",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AudioTvColors.TextSecondary,
                    )
                }
            }

            else -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 56.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    if (results.artists.isNotEmpty()) {
                        item(key = "search_artists") {
                            SectionHeader(title = "Artists", subtitle = "${results.artists.size} matching")
                            Spacer(modifier = Modifier.height(6.dp))
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp),
                            ) {
                                items(results.artists, key = { it.name }) { artist ->
                                    ArtworkCard(
                                        title = artist.name,
                                        subtitle = "${artist.albumCount} albums • ${artist.trackCount} songs",
                                        artworkPath = artist.artworkPath,
                                        dominantColor = artist.dominantColor,
                                        cardWidth = 176.dp,
                                        mosaicArtworkPaths = artist.distinctArtworkPaths,
                                        mosaicSeedKey = artist.name.hashCode().toLong(),
                                        onClick = { onArtistClick(artist) },
                                        onFocused = { onFocusPalette(artist.dominantColor, artist.accentColor) },
                                    )
                                }
                            }
                        }
                    }

                    if (results.albums.isNotEmpty()) {
                        item(key = "search_albums") {
                            SectionHeader(title = "Albums", subtitle = "${results.albums.size} matching")
                            Spacer(modifier = Modifier.height(6.dp))
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp),
                            ) {
                                items(results.albums, key = { it.albumKey }) { album ->
                                    ArtworkCard(
                                        title = album.album,
                                        subtitle = buildString {
                                            append(album.albumArtist)
                                            if (album.year > 0) append(" • ${album.year}")
                                        },
                                        artworkPath = album.artworkPath,
                                        dominantColor = album.dominantColor,
                                        onClick = { onAlbumClick(album) },
                                        onFocused = { onFocusPalette(album.dominantColor, album.accentColor) },
                                    )
                                }
                            }
                        }
                    }

                    if (results.playlists.isNotEmpty()) {
                        item(key = "search_playlists") {
                            SectionHeader(title = "Playlists", subtitle = "${results.playlists.size} matching")
                            Spacer(modifier = Modifier.height(6.dp))
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp),
                            ) {
                                items(results.playlists, key = { it.id }) { playlist ->
                                    ArtworkCard(
                                        title = playlist.name,
                                        subtitle = "${playlist.trackCount} songs • ${formatDuration(playlist.totalDurationMs)}",
                                        artworkPath = playlist.artworkPath,
                                        dominantColor = playlist.dominantColor,
                                        mosaicArtworkPaths = playlist.distinctArtworkPaths,
                                        mosaicSeedKey = playlist.id,
                                        onClick = { onPlaylistClick(playlist) },
                                        onFocused = { onFocusPalette(playlist.dominantColor, playlist.accentColor) },
                                    )
                                }
                            }
                        }
                    }

                    if (results.songs.isNotEmpty()) {
                        item(key = "search_songs_header") {
                            SectionHeader(title = "Songs", subtitle = "${results.songs.size} matching")
                        }
                        itemsIndexed(results.songs, key = { _, t -> "search_song_${t.id}" }) { index, track ->
                            TrackListRow(
                                track = track,
                                indexLabel = null,
                                isCurrentTrack = track.id == currentPlayingTrackId,
                                onClick = { onPlayTrack(results.songs, index) },
                                onAddToQueue = { onAddTrackToQueue(track) },
                                onAddToPlaylist = { onAddTrackToPlaylist(track) },
                                onFocused = { onFocusPalette(track.dominantColor, track.accentColor) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AlbumsScreen(
    albums: List<AlbumSummary>,
    onAlbumClick: (AlbumSummary) -> Unit,
    onFocusPalette: (Int, Int) -> Unit,
    gridState: LazyGridState = rememberLazyGridState(),
    restoreFocusAlbumKey: String? = null,
    onFocusRestored: () -> Unit = {},
) {
    val restoreFocusRequester = remember { FocusRequester() }
    LaunchedEffect(restoreFocusAlbumKey, albums.size) {
        if (restoreFocusAlbumKey != null) {
            val targetIdx = albums.indexOfFirst { it.albumKey == restoreFocusAlbumKey }
            if (targetIdx >= 0) {
                withFrameNanos { }
                val viewportH = gridState.layoutInfo.viewportSize.height
                val centerOffset = if (viewportH > 0) -(viewportH / 4) else 0
                gridState.scrollToItem(index = targetIdx, scrollOffset = centerOffset)
                withFrameNanos { }
                runCatching { restoreFocusRequester.requestFocus() }
                onFocusRestored()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 36.dp, end = 36.dp, top = 24.dp)
    ) {
        SectionHeader(title = "Albums", subtitle = "${albums.size} albums in local library")
        Spacer(modifier = Modifier.height(8.dp))
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(minSize = 168.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            contentPadding = PaddingValues(top = 14.dp, bottom = 80.dp, start = 10.dp, end = 10.dp),
        ) {
            items(albums, key = { it.albumKey }) { album ->
                ArtworkCard(
                    title = album.album,
                    subtitle = buildString {
                        append(album.albumArtist)
                        if (album.year > 0) append(" • ${album.year}")
                    },
                    artworkPath = album.artworkPath,
                    dominantColor = album.dominantColor,
                    onClick = { onAlbumClick(album) },
                    onFocused = { onFocusPalette(album.dominantColor, album.accentColor) },
                    modifier = if (album.albumKey == restoreFocusAlbumKey) {
                        Modifier.focusRequester(restoreFocusRequester)
                    } else {
                        Modifier
                    },
                )
            }
        }
    }
}

@Composable
fun ArtistsScreen(
    artists: List<ArtistSummary>,
    onArtistClick: (ArtistSummary) -> Unit,
    onFocusPalette: (Int, Int) -> Unit,
    gridState: LazyGridState = rememberLazyGridState(),
    restoreFocusArtistName: String? = null,
    onFocusRestored: () -> Unit = {},
) {
    val restoreFocusRequester = remember { FocusRequester() }
    LaunchedEffect(restoreFocusArtistName, artists.size) {
        if (restoreFocusArtistName != null) {
            val targetIdx = artists.indexOfFirst { it.name == restoreFocusArtistName }
            if (targetIdx >= 0) {
                withFrameNanos { }
                val viewportH = gridState.layoutInfo.viewportSize.height
                val centerOffset = if (viewportH > 0) -(viewportH / 4) else 0
                gridState.scrollToItem(index = targetIdx, scrollOffset = centerOffset)
                withFrameNanos { }
                runCatching { restoreFocusRequester.requestFocus() }
                onFocusRestored()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 36.dp, end = 36.dp, top = 24.dp)
    ) {
        SectionHeader(title = "Artists", subtitle = "${artists.size} artists")
        Spacer(modifier = Modifier.height(8.dp))
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(minSize = 168.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            contentPadding = PaddingValues(top = 14.dp, bottom = 80.dp, start = 10.dp, end = 10.dp),
        ) {
            items(artists, key = { it.name }) { artist ->
                ArtworkCard(
                    title = artist.name,
                    subtitle = "${artist.albumCount} albums • ${artist.trackCount} songs",
                    artworkPath = artist.artworkPath,
                    dominantColor = artist.dominantColor,
                    mosaicArtworkPaths = artist.distinctArtworkPaths,
                    mosaicSeedKey = artist.name.hashCode().toLong(),
                    onClick = { onArtistClick(artist) },
                    onFocused = { onFocusPalette(artist.dominantColor, artist.accentColor) },
                    modifier = if (artist.name == restoreFocusArtistName) {
                        Modifier.focusRequester(restoreFocusRequester)
                    } else {
                        Modifier
                    },
                )
            }
        }
    }
}

@Composable
fun SongsScreen(
    tracks: List<TrackEntity>,
    searchQuery: String,
    currentPlayingTrackId: Long?,
    onSearchQueryChange: (String) -> Unit,
    onPlayTrack: (List<TrackEntity>, Int) -> Unit,
    onShuffleAll: (List<TrackEntity>) -> Unit,
    onAddTrackToQueue: (TrackEntity) -> Unit,
    onAddTrackToPlaylist: (TrackEntity) -> Unit,
    onFocusPalette: (Int, Int) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    restoreFocusTrackId: Long? = null,
    onFocusRestored: () -> Unit = {},
) {
    val restoreFocusRequester = remember { FocusRequester() }
    LaunchedEffect(restoreFocusTrackId, tracks.size) {
        if (restoreFocusTrackId != null) {
            val targetIdx = tracks.indexOfFirst { it.id == restoreFocusTrackId }
            if (targetIdx >= 0) {
                withFrameNanos { }
                val viewportH = listState.layoutInfo.viewportSize.height
                val centerOffset = if (viewportH > 0) -(viewportH / 3) else 0
                listState.scrollToItem(index = targetIdx, scrollOffset = centerOffset)
                withFrameNanos { }
                runCatching { restoreFocusRequester.requestFocus() }
                onFocusRestored()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 36.dp, end = 36.dp, top = 24.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SectionHeader(title = "Songs", subtitle = "${tracks.size} tracks")
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TvTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    label = "",
                    placeholder = "Filter songs, artists, albums...",
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = AudioTvColors.TextSecondary) },
                    modifier = Modifier.width(340.dp),
                )
                Button(onClick = { onShuffleAll(tracks) }) {
                    Icon(Icons.Rounded.Shuffle, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Shuffle")
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
                TrackListRow(
                    track = track,
                    indexLabel = null,
                    isCurrentTrack = track.id == currentPlayingTrackId,
                    onClick = { onPlayTrack(tracks, index) },
                    onAddToQueue = { onAddTrackToQueue(track) },
                    onAddToPlaylist = { onAddTrackToPlaylist(track) },
                    onFocused = { onFocusPalette(track.dominantColor, track.accentColor) },
                    focusModifier = if (track.id == restoreFocusTrackId) {
                        Modifier.focusRequester(restoreFocusRequester)
                    } else {
                        Modifier
                    },
                )
            }
        }
    }
}

@Composable
fun PlaylistsScreen(
    playlists: List<PlaylistSummary>,
    onPlaylistClick: (PlaylistSummary) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onFocusPalette: (Int, Int) -> Unit,
    gridState: LazyGridState = rememberLazyGridState(),
    restoreFocusPlaylistId: Long? = null,
    onFocusRestored: () -> Unit = {},
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    val restoreFocusRequester = remember { FocusRequester() }
    LaunchedEffect(restoreFocusPlaylistId, playlists.size) {
        if (restoreFocusPlaylistId != null) {
            val targetIdx = playlists.indexOfFirst { it.id == restoreFocusPlaylistId }
            if (targetIdx >= 0) {
                withFrameNanos { }
                val viewportH = gridState.layoutInfo.viewportSize.height
                val centerOffset = if (viewportH > 0) -(viewportH / 4) else 0
                gridState.scrollToItem(index = targetIdx, scrollOffset = centerOffset)
                withFrameNanos { }
                runCatching { restoreFocusRequester.requestFocus() }
                onFocusRestored()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 36.dp, end = 36.dp, top = 24.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SectionHeader(title = "Playlists", subtitle = "${playlists.size} local playlists")
            Button(onClick = { showCreateDialog = true }) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("New Playlist")
            }
        }
        Spacer(modifier = Modifier.height(20.dp))

        if (playlists.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.LibraryMusic,
                        contentDescription = null,
                        tint = AudioTvColors.TextMuted,
                        modifier = Modifier.size(64.dp),
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text("No playlists yet", style = MaterialTheme.typography.headlineMedium, color = AudioTvColors.TextPrimary)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "Create a local playlist and add any tracks from your SMB library.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = AudioTvColors.TextSecondary,
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = 180.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                contentPadding = PaddingValues(top = 14.dp, bottom = 80.dp, start = 10.dp, end = 10.dp),
            ) {
                items(playlists, key = { it.id }) { playlist ->
                    Column(horizontalAlignment = Alignment.End) {
                        ArtworkCard(
                            title = playlist.name,
                            subtitle = "${playlist.trackCount} songs • ${formatDuration(playlist.totalDurationMs)}",
                            artworkPath = playlist.artworkPath,
                            dominantColor = playlist.dominantColor,
                            mosaicArtworkPaths = playlist.distinctArtworkPaths,
                            mosaicSeedKey = playlist.id,
                            onClick = { onPlaylistClick(playlist) },
                            onFocused = { onFocusPalette(playlist.dominantColor, playlist.accentColor) },
                            modifier = if (playlist.id == restoreFocusPlaylistId) {
                                Modifier.focusRequester(restoreFocusRequester)
                            } else {
                                Modifier
                            },
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        IconButton(onClick = { onDeletePlaylist(playlist.id) }) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = "Delete playlist",
                                tint = AudioTvColors.TextMuted,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreatePlaylistDialog(
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                onCreatePlaylist(name)
                showCreateDialog = false
            }
        )
    }
}

@Composable
fun TrackListRow(
    track: TrackEntity,
    indexLabel: String?,
    isCurrentTrack: Boolean,
    onClick: () -> Unit,
    onAddToQueue: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onRemoveAction: (() -> Unit)? = null,
    onFocused: () -> Unit = {},
    focusModifier: Modifier = Modifier,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            onClick = onClick,
            modifier = focusModifier
                .weight(1f)
                .onFocusChanged { if (it.isFocused) onFocused() },
            shape = ClickableSurfaceDefaults.shape(RectangleShape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = if (isCurrentTrack) {
                    Color(track.accentColor).copy(alpha = 0.22f)
                } else {
                    AudioTvColors.Surface.copy(alpha = 0.65f)
                },
                focusedContainerColor = AudioTvColors.SurfaceElevated,
            ),
            border = ClickableSurfaceDefaults.border(
                focusedBorder = Border(BorderStroke(2.dp, AudioTvColors.FocusBorder), shape = RectangleShape)
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (indexLabel != null) {
                    Text(
                        text = indexLabel,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isCurrentTrack) Color(track.accentColor) else AudioTvColors.TextMuted,
                        modifier = Modifier.width(30.dp),
                    )
                }
                AlbumArtworkImage(
                    artworkPath = track.artworkPath,
                    contentDescription = track.album,
                    cornerRadius = 0.dp,
                    fallbackColor = Color(track.dominantColor),
                    modifier = Modifier.size(46.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isCurrentTrack) Color(track.accentColor) else AudioTvColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${track.artist} • ${track.album}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AudioTvColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (track.lrcSmbPath != null) {
                    Box(
                        modifier = Modifier
                            .clip(RectangleShape)
                            .background(AudioTvColors.SurfaceElevated.copy(alpha = 0.90f))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text("LRC", style = MaterialTheme.typography.labelMedium, color = AudioTvColors.TextSecondary)
                    }
                }
                if (track.format.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RectangleShape)
                            .background(AudioTvColors.SurfaceElevated.copy(alpha = 0.90f))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(track.format, style = MaterialTheme.typography.labelMedium, color = AudioTvColors.TextSecondary)
                    }
                }
                Text(
                    text = formatDuration(track.durationMs),
                    style = MaterialTheme.typography.bodyMedium,
                    color = AudioTvColors.TextSecondary,
                    modifier = Modifier.width(54.dp),
                )
            }
        }

        val rowIconButtonColors = IconButtonDefaults.colors(
            containerColor = AudioTvColors.SurfaceElevated.copy(alpha = 0.85f),
            contentColor = AudioTvColors.TextPrimary,
            focusedContainerColor = AudioTvColors.TextPrimary,
            focusedContentColor = AudioTvColors.Background,
        )
        if (onAddToQueue != null) {
            IconButton(onClick = onAddToQueue, colors = rowIconButtonColors) {
                Icon(
                    imageVector = AddToQueueIcon,
                    contentDescription = "Add to queue",
                )
            }
        }
        if (onAddToPlaylist != null) {
            IconButton(onClick = onAddToPlaylist, colors = rowIconButtonColors) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    contentDescription = "Add to playlist",
                )
            }
        }
        if (onRemoveAction != null) {
            IconButton(onClick = onRemoveAction, colors = rowIconButtonColors) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = "Remove from playlist",
                )
            }
        }
    }
}

@Composable
fun AddToPlaylistDialog(
    track: TrackEntity,
    playlists: List<PlaylistSummary>,
    onDismiss: () -> Unit,
    onSelectPlaylist: (Long) -> Unit,
    onCreateAndAdd: (String) -> Unit,
) {
    var creatingNew by remember { mutableStateOf(playlists.isEmpty()) }
    var newPlaylistName by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(480.dp)
                .clip(RectangleShape)
                .background(AudioTvColors.Surface)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = if (creatingNew) "Create New Playlist" else "Add to Playlist",
                style = MaterialTheme.typography.headlineMedium,
                color = AudioTvColors.TextPrimary,
            )
            Text(
                text = "${track.title} — ${track.artist}",
                style = MaterialTheme.typography.bodyMedium,
                color = AudioTvColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (creatingNew) {
                val nameFieldFocusRequester = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    withFrameNanos { }
                    runCatching { nameFieldFocusRequester.requestFocus() }
                }

                TvTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    label = "Playlist Name",
                    placeholder = "Click to enter playlist name...",
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(nameFieldFocusRequester),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(
                        onClick = {
                            if (playlists.isEmpty()) onDismiss() else creatingNew = false
                        }
                    ) {
                        Text(if (playlists.isEmpty()) "Cancel" else "Back")
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Button(
                        onClick = {
                            val trimmed = newPlaylistName.trim()
                            if (trimmed.isNotEmpty()) {
                                onCreateAndAdd(trimmed)
                            }
                        },
                        enabled = newPlaylistName.isNotBlank(),
                        colors = ButtonDefaults.colors(
                            containerColor = AudioTvColors.Primary,
                            contentColor = AudioTvColors.OnPrimary,
                            focusedContainerColor = AudioTvColors.TextPrimary,
                            focusedContentColor = AudioTvColors.Background,
                            disabledContainerColor = AudioTvColors.DisabledContainer,
                            disabledContentColor = AudioTvColors.DisabledContent,
                        ),
                    ) {
                        Text("Create & Add")
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.height(210.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                ) {
                    items(playlists, key = { it.id }) { pl ->
                        Surface(
                            onClick = { onSelectPlaylist(pl.id) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = ClickableSurfaceDefaults.shape(RectangleShape),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = AudioTvColors.SurfaceElevated.copy(alpha = 0.75f),
                                contentColor = AudioTvColors.TextPrimary,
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
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = pl.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${pl.trackCount} songs",
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = { creatingNew = true },
                        colors = ButtonDefaults.colors(
                            containerColor = AudioTvColors.Primary,
                            contentColor = AudioTvColors.OnPrimary,
                            focusedContainerColor = AudioTvColors.TextPrimary,
                            focusedContentColor = AudioTvColors.Background,
                        ),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("New Playlist")
                    }
                }
            }
        }
    }
}

@Composable
fun CreatePlaylistDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    val nameFieldFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { nameFieldFocusRequester.requestFocus() }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(420.dp)
                .clip(RectangleShape)
                .background(AudioTvColors.Surface)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("New Playlist", style = MaterialTheme.typography.headlineMedium, color = AudioTvColors.TextPrimary)
            TvTextField(
                value = name,
                onValueChange = { name = it },
                label = "Playlist name",
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(nameFieldFocusRequester),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                OutlinedButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(modifier = Modifier.width(12.dp))
                Button(onClick = { if (name.isNotBlank()) onConfirm(name) }) { Text("Create") }
            }
        }
    }
}

@Composable
fun SectionHeader(title: String, subtitle: String? = null) {
    Column {
        Text(text = title, style = MaterialTheme.typography.headlineMedium, color = AudioTvColors.TextPrimary)
        if (!subtitle.isNullOrBlank()) {
            Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = AudioTvColors.TextSecondary)
        }
    }
}

@Composable
fun SyncStatusBanner(syncState: SyncState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RectangleShape)
            .background(AudioTvColors.SurfaceElevated.copy(alpha = 0.90f))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Rounded.CloudSync, contentDescription = null, tint = AudioTvColors.TextSecondary)
        Text(
            text = "Syncing SMB library • ${syncState.scannedFiles} scanned, ${syncState.indexedTracks} indexed (${syncState.currentFolder})",
            style = MaterialTheme.typography.bodyMedium,
            color = AudioTvColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EmptyLibraryState(
    isShareConfigured: Boolean,
    syncState: SyncState,
    onOpenSmbSetup: () -> Unit,
    onSyncNow: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.LibraryMusic,
                contentDescription = null,
                tint = AudioTvColors.Primary,
                modifier = Modifier.size(72.dp),
            )
            Text(
                text = if (isShareConfigured) "Your Library Is Empty" else "Welcome to AudioTV",
                style = MaterialTheme.typography.displaySmall,
                color = AudioTvColors.TextPrimary,
            )
            Text(
                text = if (isShareConfigured) {
                    when {
                        syncState.isSyncing -> "Indexing ${syncState.currentFolder} (${syncState.foldersScanned} folders, ${syncState.scannedFiles} audio files)..."
                        syncState.errorMessage != null -> "Sync error: ${syncState.errorMessage}"
                        else -> "Run a library sync to index your FLAC, MP3, M4A, WAV, and OPUS tracks."
                    }
                } else {
                    "Connect your network SMB share to browse album artwork, stream hi-res audio, and view synced LRC lyrics."
                },
                style = MaterialTheme.typography.bodyLarge,
                color = if (syncState.errorMessage != null && !syncState.isSyncing) AudioTvColors.Error else AudioTvColors.TextSecondary,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (isShareConfigured) {
                    Button(onClick = onSyncNow) {
                        Icon(Icons.Rounded.CloudSync, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Sync SMB Share")
                    }
                }
                OutlinedButton(onClick = onOpenSmbSetup) {
                    Text(if (isShareConfigured) "SMB Settings" else "Connect SMB Share")
                }
            }
        }
    }
}
