package com.audiotv.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.audiotv.data.db.AlbumSummary
import com.audiotv.data.db.ArtistSummary
import com.audiotv.data.db.PlaylistSummary
import com.audiotv.data.db.TrackEntity
import com.audiotv.ui.components.AlbumArtworkImage
import com.audiotv.ui.components.ArtworkCard
import com.audiotv.ui.components.AddToQueueIcon
import com.audiotv.ui.components.PlaylistArtworkImage
import com.audiotv.ui.components.formatDuration
import com.audiotv.ui.theme.AudioTvColors
import com.audiotv.ui.theme.contrastingOnColor
import com.audiotv.ui.theme.ensureAccessibleOnDark

@Composable
fun AlbumDetailScreen(
    album: AlbumSummary,
    tracks: List<TrackEntity>,
    currentPlayingTrackId: Long?,
    onBack: () -> Unit,
    onPlayTracks: (List<TrackEntity>, Int) -> Unit,
    onAddAlbumToQueue: (List<TrackEntity>) -> Unit,
    onAddTrackToQueue: (TrackEntity) -> Unit,
    onAddTrackToPlaylist: (TrackEntity) -> Unit,
    onFocusPalette: (Int, Int) -> Unit,
    listState: LazyListState = rememberLazyListState(),
) {
    val playButtonFocusRequester = remember { FocusRequester() }

    LaunchedEffect(album.albumKey) {
        onFocusPalette(album.dominantColor, album.accentColor)
        if (listState.firstVisibleItemIndex == 0) {
            runCatching { playButtonFocusRequester.requestFocus() }
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 36.dp, end = 36.dp, top = 24.dp, bottom = 72.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "album_header") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                modifier = Modifier.padding(bottom = 18.dp),
            ) {
                IconButton(
                    onClick = onBack,
                    colors = IconButtonDefaults.colors(
                        containerColor = AudioTvColors.SurfaceElevated.copy(alpha = 0.90f),
                        contentColor = AudioTvColors.TextPrimary,
                        focusedContainerColor = AudioTvColors.TextPrimary,
                        focusedContentColor = AudioTvColors.Background,
                    ),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                AlbumArtworkImage(
                    artworkPath = album.artworkPath,
                    contentDescription = album.album,
                    cornerRadius = 0.dp,
                    fallbackColor = Color(album.dominantColor),
                    modifier = Modifier.size(220.dp),
                )
                val albumAccent = ensureAccessibleOnDark(album.accentColor)
                Column(modifier = Modifier.weight(1f)) {
                    Text("ALBUM", style = MaterialTheme.typography.labelMedium, color = albumAccent)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = album.album,
                        style = MaterialTheme.typography.displaySmall,
                        color = AudioTvColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    val subtitle = buildString {
                        append(album.albumArtist)
                        if (album.year > 0) append(" • ${album.year}")
                        append(" • ${tracks.size} songs")
                        if (album.totalDurationMs > 0) append(" • ${formatDuration(album.totalDurationMs)}")
                    }
                    Text(subtitle, style = MaterialTheme.typography.titleMedium, color = AudioTvColors.TextSecondary)
                    Spacer(modifier = Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Button(
                            onClick = { onPlayTracks(tracks, 0) },
                            modifier = Modifier.focusRequester(playButtonFocusRequester),
                            colors = ButtonDefaults.colors(
                                containerColor = albumAccent,
                                contentColor = contrastingOnColor(albumAccent),
                                focusedContainerColor = AudioTvColors.TextPrimary,
                                focusedContentColor = AudioTvColors.Background,
                            ),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Play Album")
                        }
                        OutlinedButton(onClick = { onAddAlbumToQueue(tracks) }) {
                            Icon(AddToQueueIcon, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Add To Queue")
                        }
                    }
                }
            }
        }

        itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
            val trackLabel = if (track.trackNumber > 0) track.trackNumber.toString() else "${index + 1}"
            TrackListRow(
                track = track,
                indexLabel = trackLabel,
                isCurrentTrack = track.id == currentPlayingTrackId,
                onClick = { onPlayTracks(tracks, index) },
                onAddToQueue = { onAddTrackToQueue(track) },
                onAddToPlaylist = { onAddTrackToPlaylist(track) },
            )
        }
    }
}

@Composable
fun ArtistDetailScreen(
    artist: ArtistSummary,
    albums: List<AlbumSummary>,
    tracks: List<TrackEntity>,
    currentPlayingTrackId: Long?,
    onBack: () -> Unit,
    onAlbumClick: (AlbumSummary) -> Unit,
    onPlayTracks: (List<TrackEntity>, Int) -> Unit,
    onShuffleTracks: (List<TrackEntity>) -> Unit,
    onAddTrackToQueue: (TrackEntity) -> Unit,
    onAddTrackToPlaylist: (TrackEntity) -> Unit,
    onFocusPalette: (Int, Int) -> Unit,
    listState: LazyListState = rememberLazyListState(),
) {
    val playAllFocusRequester = remember { FocusRequester() }

    LaunchedEffect(artist.name) {
        onFocusPalette(artist.dominantColor, artist.accentColor)
        if (listState.firstVisibleItemIndex == 0) {
            runCatching { playAllFocusRequester.requestFocus() }
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 36.dp, end = 36.dp, top = 24.dp, bottom = 72.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "artist_header") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                modifier = Modifier.padding(bottom = 14.dp),
            ) {
                IconButton(
                    onClick = onBack,
                    colors = IconButtonDefaults.colors(
                        containerColor = AudioTvColors.SurfaceElevated.copy(alpha = 0.90f),
                        contentColor = AudioTvColors.TextPrimary,
                        focusedContainerColor = AudioTvColors.TextPrimary,
                        focusedContentColor = AudioTvColors.Background,
                    ),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                val artistArtPaths = remember(albums, artist.artworkPathsCsv) {
                    val fromAlbums = albums.mapNotNull { it.artworkPath }.distinct()
                    if (fromAlbums.isNotEmpty()) fromAlbums else artist.distinctArtworkPaths
                }
                PlaylistArtworkImage(
                    artworkPaths = artistArtPaths,
                    seedKey = artist.name.hashCode().toLong(),
                    contentDescription = artist.name,
                    fallbackColor = Color(artist.dominantColor),
                    modifier = Modifier.size(168.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("ARTIST", style = MaterialTheme.typography.labelMedium, color = Color(artist.accentColor))
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(artist.name, style = MaterialTheme.typography.displaySmall, color = AudioTvColors.TextPrimary)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "${artist.albumCount} albums • ${artist.trackCount} songs",
                        style = MaterialTheme.typography.titleMedium,
                        color = AudioTvColors.TextSecondary,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Button(
                            onClick = { onPlayTracks(tracks, 0) },
                            modifier = Modifier.focusRequester(playAllFocusRequester),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Play All")
                        }
                        OutlinedButton(onClick = { onShuffleTracks(tracks) }) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Shuffle")
                        }
                    }
                }
            }
        }

        if (albums.isNotEmpty()) {
            item(key = "artist_albums") {
                SectionHeader(title = "Albums")
                Spacer(modifier = Modifier.height(4.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp),
                ) {
                    items(albums, key = { it.albumKey }) { album ->
                        ArtworkCard(
                            title = album.album,
                            subtitle = if (album.year > 0) "${album.year} • ${album.trackCount} songs" else "${album.trackCount} songs",
                            artworkPath = album.artworkPath,
                            dominantColor = album.dominantColor,
                            cardWidth = 180.dp,
                            onClick = { onAlbumClick(album) },
                            onFocused = { onFocusPalette(album.dominantColor, album.accentColor) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }

        item(key = "artist_tracks_header") {
            SectionHeader(title = "All Songs")
        }

        itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
            TrackListRow(
                track = track,
                indexLabel = "${index + 1}",
                isCurrentTrack = track.id == currentPlayingTrackId,
                onClick = { onPlayTracks(tracks, index) },
                onAddToQueue = { onAddTrackToQueue(track) },
                onAddToPlaylist = { onAddTrackToPlaylist(track) },
            )
        }
    }
}

@Composable
fun PlaylistDetailScreen(
    playlist: PlaylistSummary,
    tracks: List<TrackEntity>,
    currentPlayingTrackId: Long?,
    onBack: () -> Unit,
    onPlayTracks: (List<TrackEntity>, Int) -> Unit,
    onShuffleTracks: (List<TrackEntity>) -> Unit,
    onRemoveTrack: ((Long) -> Unit)? = null,
    onAddTrackToQueue: ((TrackEntity) -> Unit)? = null,
    onAddTrackToPlaylist: ((TrackEntity) -> Unit)? = null,
    onFocusPalette: (Int, Int) -> Unit,
    listState: LazyListState = rememberLazyListState(),
) {
    val playPlaylistFocusRequester = remember { FocusRequester() }

    LaunchedEffect(playlist.id) {
        onFocusPalette(playlist.dominantColor, playlist.accentColor)
        if (listState.firstVisibleItemIndex == 0) {
            runCatching { playPlaylistFocusRequester.requestFocus() }
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 36.dp, end = 36.dp, top = 24.dp, bottom = 72.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "playlist_header") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                modifier = Modifier.padding(bottom = 16.dp),
            ) {
                IconButton(
                    onClick = onBack,
                    colors = IconButtonDefaults.colors(
                        containerColor = AudioTvColors.SurfaceElevated.copy(alpha = 0.90f),
                        contentColor = AudioTvColors.TextPrimary,
                        focusedContainerColor = AudioTvColors.TextPrimary,
                        focusedContentColor = AudioTvColors.Background,
                    ),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                val playlistArtPaths = remember(tracks, playlist.artworkPathsCsv) {
                    val fromTracks = tracks.mapNotNull { it.artworkPath }.distinct()
                    if (fromTracks.isNotEmpty()) fromTracks else playlist.distinctArtworkPaths
                }
                PlaylistArtworkImage(
                    artworkPaths = playlistArtPaths,
                    seedKey = playlist.id,
                    contentDescription = playlist.name,
                    fallbackColor = Color(playlist.dominantColor),
                    modifier = Modifier.size(188.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("PLAYLIST", style = MaterialTheme.typography.labelMedium, color = Color(playlist.accentColor))
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(playlist.name, style = MaterialTheme.typography.displaySmall, color = AudioTvColors.TextPrimary)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "${tracks.size} songs • ${formatDuration(playlist.totalDurationMs)}",
                        style = MaterialTheme.typography.titleMedium,
                        color = AudioTvColors.TextSecondary,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Button(
                            onClick = { onPlayTracks(tracks, 0) },
                            modifier = Modifier.focusRequester(playPlaylistFocusRequester),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Play Playlist")
                        }
                        OutlinedButton(onClick = { onShuffleTracks(tracks) }) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Shuffle")
                        }
                    }
                }
            }
        }

        itemsIndexed(tracks, key = { idx, t -> "${t.id}_$idx" }) { index, track ->
            TrackListRow(
                track = track,
                indexLabel = "${index + 1}",
                isCurrentTrack = track.id == currentPlayingTrackId,
                onClick = { onPlayTracks(tracks, index) },
                onAddToQueue = onAddTrackToQueue?.let { callback -> { callback(track) } },
                onAddToPlaylist = onAddTrackToPlaylist?.let { callback -> { callback(track) } },
                onRemoveAction = onRemoveTrack?.let { callback -> { callback(track.id) } },
            )
        }
    }
}
