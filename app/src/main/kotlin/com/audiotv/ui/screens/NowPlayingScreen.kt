package com.audiotv.ui.screens

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.audiotv.data.db.TrackEntity
import com.audiotv.lyrics.ParsedLyrics
import com.audiotv.playback.PlaybackUiState
import com.audiotv.playback.SpectrumAnalyzerStore
import com.audiotv.ui.components.AlbumArtworkImage
import com.audiotv.ui.components.AmbientBackdrop
import com.audiotv.ui.components.formatDuration
import com.audiotv.ui.theme.AudioTvColors
import com.audiotv.ui.theme.ensureAccessibleOnDark

private enum class NowPlayingMode {
    STANDARD,
    LYRICS,
    SPECTRUM,
}

@Composable
fun NowPlayingScreen(
    playbackState: PlaybackUiState,
    lyrics: ParsedLyrics?,
    lyricsLoading: Boolean,
    keepScreenOn: Boolean,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onAddCurrentToPlaylist: (TrackEntity) -> Unit,
) {
    val context = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    val track = playbackState.currentTrack
    var mode by remember { mutableStateOf(NowPlayingMode.STANDARD) }
    var isSleepMode by remember { mutableStateOf(false) }
    val playPauseFocusRequester = remember { FocusRequester() }
    val sleepFocusRequester = remember { FocusRequester() }

    // Keep screen on when:
    // - Sleep Mode blackout is active (stays pure #000000 black even after music finishes so
    //   Google TV's bright Ambient Mode screensaver never turns on in a dark room), OR
    // - Audio is actively playing and keepScreenOn is enabled.
    // Outside Sleep Mode, pausing/stopping clears keepScreenOn so the TV sleeps normally.
    DisposableEffect(playbackState.isPlaying, keepScreenOn, isSleepMode) {
        val window = (context as? Activity)?.window
        val shouldStayAwake = isSleepMode || (playbackState.isPlaying && keepScreenOn)
        view.keepScreenOn = shouldStayAwake
        if (shouldStayAwake) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            view.keepScreenOn = false
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Pressing Back exits Sleep Mode first, then full-screen Lyrics/Spectrum -> Standard Now Playing
    BackHandler(enabled = isSleepMode || mode != NowPlayingMode.STANDARD) {
        if (isSleepMode) {
            isSleepMode = false
        } else {
            mode = NowPlayingMode.STANDARD
        }
    }

    // Focus Play/Pause only once when entering Now Playing so clicking Next/Prev keeps focus on that button
    LaunchedEffect(track != null) {
        if (track != null) {
            runCatching { playPauseFocusRequester.requestFocus() }
        }
    }

    // Move focus to the blackout overlay when Sleep Mode activates, and back to Play/Pause on wake
    LaunchedEffect(isSleepMode) {
        withFrameNanos { }
        if (isSleepMode) {
            runCatching { sleepFocusRequester.requestFocus() }
        } else if (track != null) {
            runCatching { playPauseFocusRequester.requestFocus() }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AmbientBackdrop(
            dominantColor = track?.dominantColor ?: TrackEntity.DEFAULT_DOMINANT_COLOR,
            accentColor = track?.accentColor ?: TrackEntity.DEFAULT_ACCENT_COLOR,
        )

        if (track == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Nothing Playing", style = MaterialTheme.typography.displaySmall, color = AudioTvColors.TextPrimary)
                    Text("Choose an album, artist, song, or playlist to begin.", style = MaterialTheme.typography.bodyLarge, color = AudioTvColors.TextSecondary)
                    Button(onClick = onBack) { Text("Back to Library") }
                }
            }
            return@Box
        }

        val accentColor = ensureAccessibleOnDark(track.accentColor)
        val transportButtonColors = IconButtonDefaults.colors(
            containerColor = AudioTvColors.SurfaceElevated.copy(alpha = 0.90f),
            contentColor = AudioTvColors.TextPrimary,
            focusedContainerColor = AudioTvColors.TextPrimary,
            focusedContentColor = AudioTvColors.Background,
        )
        val activeToggleButtonColors = IconButtonDefaults.colors(
            containerColor = AudioTvColors.GlassBorder,
            contentColor = AudioTvColors.TextPrimary,
            focusedContainerColor = AudioTvColors.TextPrimary,
            focusedContentColor = AudioTvColors.Background,
        )

        val isFullScreenMode = mode != NowPlayingMode.STANDARD

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 44.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top Bar: Standard shows "NOW PLAYING", Full-Screen Lyrics/Spectrum shows minimal art + song/artist/album
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    IconButton(
                        onClick = {
                            if (isFullScreenMode) mode = NowPlayingMode.STANDARD else onBack()
                        },
                        colors = transportButtonColors,
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }

                    if (isFullScreenMode) {
                        AlbumArtworkImage(
                            artworkPath = track.artworkPath,
                            contentDescription = track.album,
                            cornerRadius = 0.dp,
                            fallbackColor = Color(track.dominantColor),
                            modifier = Modifier.size(44.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.titleLarge,
                                color = AudioTvColors.TextPrimary,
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
                    } else {
                        Text(
                            text = "NOW PLAYING",
                            style = MaterialTheme.typography.labelLarge,
                            color = AudioTvColors.TextSecondary,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(16.dp))

                val qualityText = TrackEntity.formatAudioQualityBadge(
                    format = track.format,
                    bitDepth = track.bitDepth,
                    sampleRateHz = playbackState.activeSampleRateHz.takeIf { it > 0 } ?: track.sampleRateHz,
                    bitrateKbps = playbackState.activeBitrateKbps.takeIf { it > 0 } ?: track.estimatedBitrateKbps,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (track.lrcSmbPath != null) {
                        Box(
                            modifier = Modifier
                                .clip(RectangleShape)
                                .background(AudioTvColors.SurfaceElevated.copy(alpha = 0.90f))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("LRC", style = MaterialTheme.typography.labelLarge, color = AudioTvColors.TextSecondary)
                        }
                    }
                    if (qualityText.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RectangleShape)
                                .background(AudioTvColors.SurfaceElevated.copy(alpha = 0.90f))
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(qualityText, style = MaterialTheme.typography.labelLarge, color = AudioTvColors.TextPrimary)
                        }
                    }
                }
            }

            // Main Content Area
            when (mode) {
                NowPlayingMode.STANDARD -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(36.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(0.42f)
                                .fillMaxHeight(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            AlbumArtworkImage(
                                artworkPath = track.artworkPath,
                                contentDescription = track.album,
                                cornerRadius = 0.dp,
                                fallbackColor = Color(track.dominantColor),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .aspectRatio(1f, matchHeightConstraintsFirst = true)
                                    .shadow(24.dp, RectangleShape, ambientColor = accentColor, spotColor = accentColor),
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.headlineMedium,
                                color = AudioTvColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = track.artist,
                                style = MaterialTheme.typography.titleMedium,
                                color = accentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = track.album,
                                style = MaterialTheme.typography.bodyMedium,
                                color = AudioTvColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            playbackState.errorMessage?.let { err ->
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(err, style = MaterialTheme.typography.bodyMedium, color = AudioTvColors.Error)
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(0.58f)
                                .fillMaxHeight()
                                .clip(RectangleShape)
                                .background(AudioTvColors.Background.copy(alpha = 0.42f))
                                .padding(horizontal = 28.dp, vertical = 20.dp)
                        ) {
                            UpNextQueuePane(
                                queue = playbackState.queue,
                                currentIndex = playbackState.currentIndex,
                                isPlaying = playbackState.isPlaying,
                                accentColor = accentColor,
                                onSelectQueueIndex = onPlayQueueIndex,
                            )
                        }
                    }
                }

                NowPlayingMode.LYRICS -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(vertical = 12.dp)
                            .clip(RectangleShape)
                            .background(AudioTvColors.Background.copy(alpha = 0.36f))
                            .padding(horizontal = 48.dp, vertical = 16.dp)
                    ) {
                        SyncedLyricsPane(
                            lyrics = lyrics,
                            isLoading = lyricsLoading,
                            positionMs = playbackState.positionMs,
                            accentColor = accentColor,
                            onSeekToLine = onSeekTo,
                        )
                    }
                }

                NowPlayingMode.SPECTRUM -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(vertical = 12.dp)
                            .clip(RectangleShape)
                            .background(AudioTvColors.Background.copy(alpha = 0.36f))
                            .padding(horizontal = 28.dp, vertical = 20.dp)
                    ) {
                        SpectrumAnalyzerPane(
                            isPlaying = playbackState.isPlaying,
                            accentColor = accentColor,
                        )
                    }
                }
            }

            // Bottom Transport Controls & Seek Bar
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val rawProgress = if (playbackState.durationMs > 0) {
                    (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f
                val smoothProgress by animateFloatAsState(
                    targetValue = rawProgress,
                    animationSpec = tween(
                        durationMillis = if (playbackState.isPlaying) 120 else 60,
                        easing = LinearEasing,
                    ),
                    label = "nowPlayingProgress"
                )

                Surface(
                    onClick = onTogglePlayPause,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onKeyEvent { keyEvent ->
                            if (keyEvent.type == KeyEventType.KeyDown) {
                                when (keyEvent.key) {
                                    Key.DirectionLeft -> {
                                        onSeekBy(-10_000L)
                                        true
                                    }
                                    Key.DirectionRight -> {
                                        onSeekBy(10_000L)
                                        true
                                    }
                                    else -> false
                                }
                            } else false
                        },
                    shape = ClickableSurfaceDefaults.shape(RectangleShape),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = Color.Transparent,
                        focusedContainerColor = AudioTvColors.SurfaceElevated.copy(alpha = 0.72f),
                    ),
                    border = ClickableSurfaceDefaults.border(
                        focusedBorder = Border(BorderStroke(2.dp, AudioTvColors.FocusBorder), shape = RectangleShape)
                    ),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(16.dp)
                        ) {
                            val barHeight = 8.dp.toPx()
                            val topY = (size.height - barHeight) / 2f
                            val corner = CornerRadius(barHeight / 2f, barHeight / 2f)

                            drawRoundRect(
                                color = AudioTvColors.DisabledContainer,
                                topLeft = Offset(0f, topY),
                                size = Size(size.width, barHeight),
                                cornerRadius = corner,
                            )
                            val filledWidth = (size.width * smoothProgress).coerceIn(0f, size.width)
                            if (filledWidth > 0f) {
                                drawRoundRect(
                                    color = AudioTvColors.TextPrimary,
                                    topLeft = Offset(0f, topY),
                                    size = Size(filledWidth, barHeight),
                                    cornerRadius = corner,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(formatDuration(playbackState.positionMs), style = MaterialTheme.typography.labelLarge, color = AudioTvColors.TextPrimary)
                            Text(formatDuration(playbackState.durationMs), style = MaterialTheme.typography.labelLarge, color = AudioTvColors.TextPrimary)
                        }
                    }
                }

                // Sleep Mode (left) + Transport buttons (centered) + Lyrics & Spectrum toggles (right)
                Box(modifier = Modifier.fillMaxWidth()) {
                    IconButton(
                        onClick = { isSleepMode = true },
                        colors = transportButtonColors,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .size(46.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bedtime,
                            contentDescription = "Sleep mode (black out screen)",
                            modifier = Modifier.size(24.dp),
                        )
                    }

                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = onToggleShuffle,
                            colors = if (playbackState.shuffleEnabled) activeToggleButtonColors else transportButtonColors,
                            modifier = Modifier.size(46.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = "Shuffle",
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(18.dp))
                        IconButton(
                            onClick = onSkipPrevious,
                            colors = transportButtonColors,
                            modifier = Modifier.size(50.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipPrevious,
                                contentDescription = "Previous",
                                modifier = Modifier.size(30.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(20.dp))
                        IconButton(
                            onClick = onTogglePlayPause,
                            colors = transportButtonColors,
                            modifier = Modifier
                                .size(58.dp)
                                .focusRequester(playPauseFocusRequester),
                        ) {
                            Icon(
                                imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                                modifier = Modifier.size(34.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(20.dp))
                        IconButton(
                            onClick = onSkipNext,
                            colors = transportButtonColors,
                            modifier = Modifier.size(50.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = "Next",
                                modifier = Modifier.size(30.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(18.dp))
                        IconButton(
                            onClick = onCycleRepeat,
                            colors = if (playbackState.repeatMode != Player.REPEAT_MODE_OFF) activeToggleButtonColors else transportButtonColors,
                            modifier = Modifier.size(46.dp),
                        ) {
                            val icon = if (playbackState.repeatMode == Player.REPEAT_MODE_ONE) {
                                Icons.Rounded.RepeatOne
                            } else {
                                Icons.Rounded.Repeat
                            }
                            Icon(
                                imageVector = icon,
                                contentDescription = "Repeat",
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(18.dp))
                        IconButton(
                            onClick = { onAddCurrentToPlaylist(track) },
                            colors = transportButtonColors,
                            modifier = Modifier.size(46.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                contentDescription = "Add to playlist",
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.align(Alignment.CenterEnd),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = {
                                mode = if (mode == NowPlayingMode.LYRICS) NowPlayingMode.STANDARD else NowPlayingMode.LYRICS
                            },
                            colors = if (mode == NowPlayingMode.LYRICS) activeToggleButtonColors else transportButtonColors,
                            modifier = Modifier.size(46.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lyrics,
                                contentDescription = "Toggle full-screen lyrics",
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                mode = if (mode == NowPlayingMode.SPECTRUM) NowPlayingMode.STANDARD else NowPlayingMode.SPECTRUM
                            },
                            colors = if (mode == NowPlayingMode.SPECTRUM) activeToggleButtonColors else transportButtonColors,
                            modifier = Modifier.size(46.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Equalizer,
                                contentDescription = "Toggle full-screen spectrum analyzer",
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }
            }
        }

        // Pure #000000 blackout overlay for Sleep Mode — keeps music playing with zero screen light.
        // Volume keys pass through silently; any other remote button wakes the UI cleanly.
        if (isSleepMode) {
            val sleepInteractionSource = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .focusRequester(sleepFocusRequester)
                    .focusable()
                    .clickable(
                        interactionSource = sleepInteractionSource,
                        indication = null,
                        onClick = { isSleepMode = false },
                    )
                    .onKeyEvent { keyEvent ->
                        when (keyEvent.key) {
                            Key.VolumeUp, Key.VolumeDown, Key.VolumeMute -> false
                            else -> {
                                if (keyEvent.type == KeyEventType.KeyDown) {
                                    isSleepMode = false
                                }
                                true
                            }
                        }
                    }
            )
        }
    }
}

@Composable
private fun SpectrumAnalyzerPane(
    isPlaying: Boolean,
    accentColor: Color,
) {
    val bandCount = SpectrumAnalyzerStore.BAND_COUNT
    val smoothed = remember { FloatArray(bandCount) }
    val peaks = remember { FloatArray(bandCount) }
    val peakHoldSec = remember { FloatArray(bandCount) }
    var frameTick by remember { mutableLongStateOf(0L) }

    // 60fps timestamp-synchronized loop with smooth analog attack/decay and responsive peak-hold
    LaunchedEffect(isPlaying) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                val dtSec = if (lastNanos == 0L) 1f / 60f else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0.004f, 0.05f)
                lastNanos = nanos
                val raw = if (isPlaying) {
                    val livePosMs = SpectrumAnalyzerStore.interpolatedPlaybackPositionMs()
                    SpectrumAnalyzerStore.getFrameForPlaybackPosition(livePosMs)
                } else null

                val attackAlpha = (1f - Math.exp((-9.0 * dtSec)).toFloat()).coerceIn(0.04f, 0.5f)
                val decayFactor = Math.exp((-2.8 * dtSec)).toFloat().coerceIn(0.5f, 0.995f)
                val peakDrop = 0.30f * dtSec

                for (i in 0 until bandCount) {
                    val target = raw?.getOrNull(i) ?: 0f
                    val current = smoothed[i]
                    smoothed[i] = if (target > current) {
                        current + (target - current) * attackAlpha
                    } else {
                        (current * decayFactor).coerceAtLeast(target)
                    }

                    // Brief 120ms peak hold followed by smooth drop
                    if (smoothed[i] >= peaks[i]) {
                        peaks[i] = smoothed[i]
                        peakHoldSec[i] = 0.12f
                    } else if (peakHoldSec[i] > 0f) {
                        peakHoldSec[i] = (peakHoldSec[i] - dtSec).coerceAtLeast(0f)
                    } else {
                        peaks[i] = (peaks[i] - peakDrop).coerceAtLeast(smoothed[i])
                    }
                }
                frameTick = nanos
            }
        }
    }

    val freqLabels = remember {
        listOf("20Hz", "45Hz", "100Hz", "200Hz", "450Hz", "1kHz", "2kHz", "4.5kHz", "10kHz", "20kHz")
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            // Read frameTick so Canvas redraws cleanly at 60fps without recomposing the tree
            @Suppress("UNUSED_VARIABLE")
            val tick = frameTick

            val width = size.width
            val height = size.height

            val gapPx = 4.dp.toPx()
            val barWidth = ((width - gapPx * (bandCount - 1)) / bandCount).coerceAtLeast(2f)
            val barColor = accentColor.copy(alpha = 0.88f)
            val peakHeightPx = 3.dp.toPx()

            for (i in 0 until bandCount) {
                val x = i * (barWidth + gapPx)
                val level = smoothed[i].coerceIn(0f, 1f)
                val barHeight = (level * height).coerceAtLeast(2.dp.toPx())
                val topY = height - barHeight

                // Clean single-color square spectrum bar
                drawRect(
                    color = barColor,
                    topLeft = Offset(x, topY),
                    size = Size(barWidth, barHeight),
                )

                // Floating peak-hold cap
                val peak = peaks[i].coerceIn(0f, 1f)
                if (peak > 0.03f && (peak - level) > 0.015f) {
                    val peakY = (height - peak * height - peakHeightPx).coerceAtLeast(0f)
                    drawRect(
                        color = AudioTvColors.TextPrimary,
                        topLeft = Offset(x, peakY),
                        size = Size(barWidth, peakHeightPx),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            freqLabels.forEach { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = AudioTvColors.TextMuted,
                )
            }
        }
    }
}

@Composable
private fun SyncedLyricsPane(
    lyrics: ParsedLyrics?,
    isLoading: Boolean,
    positionMs: Long,
    accentColor: Color,
    onSeekToLine: (Long) -> Unit,
) {
    if (isLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Loading LRC lyrics...", style = MaterialTheme.typography.titleLarge, color = AudioTvColors.TextSecondary)
        }
        return
    }

    if (lyrics == null || lyrics.lines.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Lyrics, contentDescription = null, tint = AudioTvColors.TextMuted, modifier = Modifier.size(48.dp))
                Text("No LRC lyrics found for this track", style = MaterialTheme.typography.titleLarge, color = AudioTvColors.TextSecondary)
                Text(
                    "Place a matching .lrc file alongside the audio file on your SMB share.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AudioTvColors.TextMuted,
                )
            }
        }
        return
    }

    val activeIndex = remember(lyrics, positionMs) {
        lyrics.findActiveLineIndex(positionMs)
    }
    val listState = rememberLazyListState()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val halfHeight = maxHeight / 2
        val viewportHeightPx = constraints.maxHeight

        LaunchedEffect(activeIndex, viewportHeightPx) {
            if (lyrics.isSynced && activeIndex >= 0 && viewportHeightPx > 0) {
                val visibleItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeIndex }
                val estimatedItemPx = visibleItem?.size ?: (viewportHeightPx / 6)
                // With contentPadding(vertical = halfHeight), scrollOffset = itemHeight / 2 centers the line vertically
                listState.animateScrollToItem(
                    index = activeIndex,
                    scrollOffset = estimatedItemPx / 2,
                )
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = halfHeight),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            itemsIndexed(lyrics.lines, key = { idx, line -> "${idx}_${line.timestampMs}" }) { index, line ->
                val isActive = lyrics.isSynced && index == activeIndex
                val textColor by animateColorAsState(
                    targetValue = when {
                        !lyrics.isSynced -> AudioTvColors.TextPrimary
                        isActive -> AudioTvColors.TextPrimary
                        index < activeIndex -> AudioTvColors.TextMuted
                        else -> AudioTvColors.TextSecondary
                    },
                    animationSpec = tween(260),
                    label = "lyricColor"
                )
                val scale by animateFloatAsState(
                    targetValue = if (isActive) 1.03f else 1f,
                    animationSpec = tween(260),
                    label = "lyricScale"
                )

                Surface(
                    onClick = {
                        if (lyrics.isSynced) onSeekToLine(line.timestampMs)
                    },
                    shape = ClickableSurfaceDefaults.shape(RectangleShape),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (isActive) accentColor.copy(alpha = 0.16f) else Color.Transparent,
                        focusedContainerColor = AudioTvColors.SurfaceElevated.copy(alpha = 0.75f),
                    ),
                    border = ClickableSurfaceDefaults.border(
                        focusedBorder = Border(BorderStroke(1.5.dp, AudioTvColors.FocusBorder), shape = RectangleShape)
                    ),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        },
                ) {
                    Text(
                        text = line.text.ifBlank { "♪  ♪  ♪" },
                        fontSize = if (isActive) 32.sp else 25.sp,
                        lineHeight = if (isActive) 40.sp else 32.sp,
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        color = textColor,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun UpNextQueuePane(
    queue: List<TrackEntity>,
    currentIndex: Int,
    isPlaying: Boolean,
    accentColor: Color,
    onSelectQueueIndex: (Int) -> Unit,
) {
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = currentIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
    )

    LaunchedEffect(currentIndex, queue.size) {
        if (currentIndex in queue.indices) {
            listState.animateScrollToItem(index = currentIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = "UP NEXT (${queue.size} tracks)",
            style = MaterialTheme.typography.labelLarge,
            color = AudioTvColors.TextSecondary,
        )
        Spacer(modifier = Modifier.height(12.dp))
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(queue, key = { idx, t -> "${t.id}_$idx" }) { index, item ->
                val isCurrent = index == currentIndex
                Surface(
                    onClick = { onSelectQueueIndex(index) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = ClickableSurfaceDefaults.shape(RectangleShape),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = AudioTvColors.Surface.copy(alpha = 0.55f),
                        focusedContainerColor = AudioTvColors.SurfaceElevated,
                    ),
                    border = ClickableSurfaceDefaults.border(
                        focusedBorder = Border(BorderStroke(2.dp, AudioTvColors.FocusBorder), shape = RectangleShape),
                    ),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AlbumArtworkImage(
                            artworkPath = item.artworkPath,
                            contentDescription = item.album,
                            cornerRadius = 0.dp,
                            fallbackColor = Color(item.dominantColor),
                            modifier = Modifier.size(42.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = AudioTvColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = item.artist,
                                style = MaterialTheme.typography.bodyMedium,
                                color = AudioTvColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (isCurrent) {
                            if (isPlaying) {
                                AnimatedPlayingBars(
                                    color = accentColor,
                                    modifier = Modifier.size(width = 20.dp, height = 18.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Pause,
                                    contentDescription = "Paused",
                                    tint = accentColor,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        Text(
                            text = formatDuration(item.durationMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = AudioTvColors.TextSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimatedPlayingBars(
    color: Color,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "upNextPlayingBars")
    val bar1 = transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 460, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "bar1",
    )
    val bar2 = transition.animateFloat(
        initialValue = 0.90f,
        targetValue = 0.20f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "bar2",
    )
    val bar3 = transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 520, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "bar3",
    )

    Canvas(modifier = modifier) {
        val barCount = 3
        val gap = size.width * 0.16f
        val barWidth = (size.width - gap * (barCount - 1)) / barCount
        val fractions = floatArrayOf(bar1.value, bar2.value, bar3.value)
        for (i in 0 until barCount) {
            val h = size.height * fractions[i]
            val x = i * (barWidth + gap)
            drawRect(
                color = color,
                topLeft = Offset(x, size.height - h),
                size = Size(barWidth, h),
            )
        }
    }
}
