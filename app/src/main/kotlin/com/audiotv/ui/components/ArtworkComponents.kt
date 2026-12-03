package com.audiotv.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.audiotv.playback.PlaybackUiState
import com.audiotv.ui.theme.AudioTvColors
import java.io.File
import kotlin.random.Random

/**
 * Hardware-accelerated dynamic ambient radial gradient driven by album artwork Palette colors.
 * Much lighter and smoother on Android TV GPUs than real-time full-screen blur.
 */
@Composable
fun AmbientBackdrop(
    dominantColor: Int,
    accentColor: Int,
    modifier: Modifier = Modifier,
) {
    val animatedDominant by animateColorAsState(
        targetValue = Color(dominantColor),
        animationSpec = tween(durationMillis = 650),
        label = "ambientDominant"
    )
    val animatedAccent by animateColorAsState(
        targetValue = Color(accentColor),
        animationSpec = tween(durationMillis = 650),
        label = "ambientAccent"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AudioTvColors.Background)
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        animatedDominant.copy(alpha = 0.58f),
                        animatedDominant.copy(alpha = 0.22f),
                        Color.Transparent,
                    ),
                    center = Offset(320f, 180f),
                    radius = 1150f
                )
            )
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        animatedAccent.copy(alpha = 0.28f),
                        Color.Transparent,
                    ),
                    center = Offset(1520f, 760f),
                    radius = 950f
                )
            )
    )
}

@Composable
fun AlbumArtworkImage(
    artworkPath: String?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 0.dp,
    isCircular: Boolean = false,
    fallbackColor: Color = AudioTvColors.SurfaceElevated,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val shape = when {
        isCircular -> CircleShape
        cornerRadius <= 0.dp -> RectangleShape
        else -> RoundedCornerShape(cornerRadius)
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(fallbackColor),
        contentAlignment = Alignment.Center,
    ) {
        if (!artworkPath.isNullOrBlank()) {
            AsyncImage(
                model = File(artworkPath),
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                fallbackColor,
                                AudioTvColors.Surface,
                            )
                        )
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Album,
                    contentDescription = null,
                    tint = AudioTvColors.TextMuted.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxSize(0.42f),
                )
            }
        }
    }
}

/**
 * Renders a 2x2 mosaic of random artwork from the playlist when it contains 2 or more distinct
 * album covers, falling back to a single AlbumArtworkImage when 0 or 1 cover is present.
 */
@Composable
fun PlaylistArtworkImage(
    artworkPaths: List<String>,
    seedKey: Long,
    contentDescription: String,
    modifier: Modifier = Modifier,
    fallbackColor: Color = AudioTvColors.SurfaceElevated,
) {
    val distinct = remember(artworkPaths, seedKey) {
        artworkPaths.filter { it.isNotBlank() }.distinct().shuffled(Random(seedKey))
    }

    if (distinct.size < 2) {
        AlbumArtworkImage(
            artworkPath = distinct.firstOrNull(),
            contentDescription = contentDescription,
            cornerRadius = 0.dp,
            fallbackColor = fallbackColor,
            modifier = modifier,
        )
        return
    }

    val tiles = when (distinct.size) {
        2 -> listOf(distinct[0], distinct[1], distinct[1], distinct[0])
        3 -> listOf(distinct[0], distinct[1], distinct[2], distinct[0])
        else -> distinct.take(4)
    }

    Column(modifier = modifier.background(fallbackColor)) {
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AlbumArtworkImage(
                artworkPath = tiles[0],
                contentDescription = contentDescription,
                cornerRadius = 0.dp,
                fallbackColor = fallbackColor,
                modifier = Modifier.weight(1f).fillMaxSize(),
            )
            AlbumArtworkImage(
                artworkPath = tiles[1],
                contentDescription = contentDescription,
                cornerRadius = 0.dp,
                fallbackColor = fallbackColor,
                modifier = Modifier.weight(1f).fillMaxSize(),
            )
        }
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AlbumArtworkImage(
                artworkPath = tiles[2],
                contentDescription = contentDescription,
                cornerRadius = 0.dp,
                fallbackColor = fallbackColor,
                modifier = Modifier.weight(1f).fillMaxSize(),
            )
            AlbumArtworkImage(
                artworkPath = tiles[3],
                contentDescription = contentDescription,
                cornerRadius = 0.dp,
                fallbackColor = fallbackColor,
                modifier = Modifier.weight(1f).fillMaxSize(),
            )
        }
    }
}

@Composable
fun ArtworkCard(
    title: String,
    subtitle: String,
    artworkPath: String?,
    dominantColor: Int,
    onClick: () -> Unit,
    onFocused: () -> Unit = {},
    modifier: Modifier = Modifier,
    cardWidth: Dp = 172.dp,
    isCircularArtwork: Boolean = false,
    mosaicArtworkPaths: List<String> = emptyList(),
    mosaicSeedKey: Long = 0L,
) {
    Card(
        onClick = onClick,
        modifier = modifier
            .width(cardWidth)
            .onFocusChanged { if (it.isFocused) onFocused() },
        shape = CardDefaults.shape(shape = RectangleShape),
        colors = CardDefaults.colors(
            containerColor = AudioTvColors.Surface.copy(alpha = 0.78f),
            focusedContainerColor = AudioTvColors.SurfaceElevated,
        ),
        scale = CardDefaults.scale(focusedScale = 1.03f),
        border = CardDefaults.border(
            focusedBorder = Border(
                border = BorderStroke(2.dp, AudioTvColors.FocusBorder),
                shape = RectangleShape,
            )
        ),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            if (mosaicArtworkPaths.size >= 2) {
                PlaylistArtworkImage(
                    artworkPaths = mosaicArtworkPaths,
                    seedKey = mosaicSeedKey,
                    contentDescription = title,
                    fallbackColor = Color(dominantColor).copy(alpha = 0.45f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f),
                )
            } else {
                AlbumArtworkImage(
                    artworkPath = artworkPath,
                    contentDescription = title,
                    isCircular = isCircularArtwork,
                    cornerRadius = 0.dp,
                    fallbackColor = Color(dominantColor).copy(alpha = 0.45f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f),
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = AudioTvColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = AudioTvColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun ViewAllCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp = 172.dp,
) {
    Card(
        onClick = onClick,
        modifier = modifier.width(cardWidth),
        shape = CardDefaults.shape(shape = RectangleShape),
        colors = CardDefaults.colors(
            containerColor = AudioTvColors.Surface.copy(alpha = 0.82f),
            focusedContainerColor = AudioTvColors.SurfaceElevated,
        ),
        scale = CardDefaults.scale(focusedScale = 1.03f),
        border = CardDefaults.border(
            border = Border(
                border = BorderStroke(1.dp, AudioTvColors.GlassBorder.copy(alpha = 0.55f)),
                shape = RectangleShape,
            ),
            focusedBorder = Border(
                border = BorderStroke(2.dp, AudioTvColors.FocusBorder),
                shape = RectangleShape,
            ),
        ),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(AudioTvColors.SurfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = title,
                    tint = AudioTvColors.Primary,
                    modifier = Modifier.size(44.dp),
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = AudioTvColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = AudioTvColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun MiniPlayerBar(
    playbackState: PlaybackUiState,
    onOpenNowPlaying: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = playbackState.currentTrack ?: return
    val rawProgress = if (playbackState.durationMs > 0) {
        (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val smoothProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = tween(
            durationMillis = if (playbackState.isPlaying) 120 else 60,
            easing = LinearEasing,
        ),
        label = "miniPlayerProgress"
    )

    Surface(
        onClick = onOpenNowPlaying,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(RectangleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AudioTvColors.Surface.copy(alpha = 0.92f),
            focusedContainerColor = AudioTvColors.SurfaceElevated,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, AudioTvColors.GlassBorder), shape = RectangleShape),
            focusedBorder = Border(BorderStroke(2.dp, AudioTvColors.FocusBorder), shape = RectangleShape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AlbumArtworkImage(
                    artworkPath = track.artworkPath,
                    contentDescription = track.album,
                    cornerRadius = 0.dp,
                    fallbackColor = Color(track.dominantColor),
                    modifier = Modifier.size(40.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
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
                if (track.qualityBadge.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(track.accentColor).copy(alpha = 0.22f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = track.qualityBadge,
                            style = MaterialTheme.typography.labelMedium,
                            color = AudioTvColors.TextPrimary,
                        )
                    }
                }
                if (track.lrcSmbPath != null) {
                    Box(
                        modifier = Modifier
                            .clip(RectangleShape)
                            .background(AudioTvColors.SurfaceElevated.copy(alpha = 0.90f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "LRC",
                            style = MaterialTheme.typography.labelMedium,
                            color = AudioTvColors.TextSecondary,
                        )
                    }
                }
                Text(
                    text = "${formatDuration(playbackState.positionMs)} / ${formatDuration(playbackState.durationMs)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = AudioTvColors.TextSecondary,
                )
                Icon(
                    imageVector = if (playbackState.isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                    contentDescription = if (playbackState.isPlaying) "Playing" else "Paused",
                    tint = Color(track.accentColor),
                    modifier = Modifier.size(24.dp),
                )
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
            ) {
                drawRect(color = AudioTvColors.DisabledContainer, size = size)
                val filledWidth = (size.width * smoothProgress).coerceIn(0f, size.width)
                if (filledWidth > 0f) {
                    drawRect(color = AudioTvColors.TextPrimary, size = Size(filledWidth, size.height))
                }
            }
        }
    }
}

/**
 * TV-friendly click-to-edit text field.
 * Navigating over the field with the D-pad highlights it WITHOUT opening the soft keyboard.
 * Clicking (D-pad Center / Enter) activates editing and opens the keyboard; pressing Done
 * or Back dismisses the keyboard and returns focus cleanly to the field.
 */
@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    isPassword: Boolean = false,
    leadingIcon: (@Composable () -> Unit)? = null,
    onDone: (() -> Unit)? = null,
) {
    var isEditing by remember { mutableStateOf(false) }
    var restoreDisplayFocus by remember { mutableStateOf(false) }
    val editFocusRequester = remember { FocusRequester() }
    val displayFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    if (isEditing) {
        var hasGainedEditFocus by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { editFocusRequester.requestFocus() }
            keyboardController?.show()
        }

        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = if (label.isNotBlank()) ({ M3Text(label, maxLines = 1) }) else null,
            placeholder = if (placeholder.isNotBlank()) ({ M3Text(placeholder, color = AudioTvColors.TextMuted, maxLines = 1) }) else null,
            leadingIcon = leadingIcon,
            singleLine = true,
            visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    keyboardController?.hide()
                    restoreDisplayFocus = true
                    isEditing = false
                    onDone?.invoke()
                }
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = AudioTvColors.TextPrimary,
                unfocusedTextColor = AudioTvColors.TextPrimary,
                cursorColor = AudioTvColors.Primary,
                focusedBorderColor = AudioTvColors.FocusBorder,
                unfocusedBorderColor = AudioTvColors.GlassBorder,
                focusedContainerColor = AudioTvColors.SurfaceElevated,
                unfocusedContainerColor = AudioTvColors.InputContainer,
                focusedLabelColor = AudioTvColors.Primary,
                unfocusedLabelColor = AudioTvColors.TextSecondary,
                focusedPlaceholderColor = AudioTvColors.TextMuted,
                unfocusedPlaceholderColor = AudioTvColors.TextMuted,
            ),
            modifier = modifier
                .focusRequester(editFocusRequester)
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.type == KeyEventType.KeyDown &&
                        (keyEvent.key == Key.Back || keyEvent.key == Key.Escape)
                    ) {
                        keyboardController?.hide()
                        restoreDisplayFocus = true
                        isEditing = false
                        true
                    } else false
                }
                .onFocusChanged { state ->
                    if (state.isFocused) {
                        hasGainedEditFocus = true
                    } else if (hasGainedEditFocus && isEditing) {
                        keyboardController?.hide()
                        isEditing = false
                    }
                },
        )
    } else {
        LaunchedEffect(restoreDisplayFocus) {
            if (restoreDisplayFocus) {
                restoreDisplayFocus = false
                runCatching { displayFocusRequester.requestFocus() }
            }
        }
        val displayValue = when {
            value.isEmpty() -> placeholder.ifBlank { label }
            isPassword -> "•".repeat(value.length.coerceAtMost(24))
            else -> value
        }
        val showFloatingLabel = label.isNotBlank() && (value.isNotEmpty() || placeholder.isNotBlank())

        Surface(
            onClick = { isEditing = true },
            modifier = modifier
                .height(58.dp)
                .focusRequester(displayFocusRequester),
            shape = ClickableSurfaceDefaults.shape(RectangleShape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = AudioTvColors.InputContainer,
                contentColor = AudioTvColors.TextPrimary,
                focusedContainerColor = AudioTvColors.SurfaceElevated,
                focusedContentColor = AudioTvColors.TextPrimary,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, AudioTvColors.GlassBorder), shape = RectangleShape),
                focusedBorder = Border(BorderStroke(2.dp, AudioTvColors.FocusBorder), shape = RectangleShape),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (leadingIcon != null) {
                    leadingIcon()
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (showFloatingLabel) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = AudioTvColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = displayValue,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (value.isEmpty()) AudioTvColors.TextMuted else AudioTvColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSeconds = ms / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

/**
 * Custom 24x24 vector icon for "Add to Queue" styled to match Material Rounded `PlaylistAdd`:
 * identical 3-bar spacing (y = 7, 11, 15) and 2.0 stroke weight on the left, with a
 * drop-into-queue arrow on the right mirroring PlaylistAdd's right-aligned plus glyph.
 */
val AddToQueueIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "AddToQueue",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        // Three rounded queue bars on the left — exact Material PlaylistAdd y-positions & thickness
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2.0f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(3.5f, 7.0f)
            lineTo(14.0f, 7.0f)
            moveTo(3.5f, 11.0f)
            lineTo(14.0f, 11.0f)
            moveTo(3.5f, 15.0f)
            lineTo(9.5f, 15.0f)
        }
        // Right-side drop shaft turning left into the bottom queue slot
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2.0f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(18.5f, 7.0f)
            lineTo(18.5f, 15.0f)
            lineTo(14.0f, 15.0f)
        }
        // Crisp left-pointing arrowhead aligned on y = 15
        path(
            fill = SolidColor(Color.White),
        ) {
            moveTo(15.2f, 12.0f)
            lineTo(11.4f, 15.0f)
            lineTo(15.2f, 18.0f)
            close()
        }
    }.build()
}
