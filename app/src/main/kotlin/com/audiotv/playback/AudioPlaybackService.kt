package com.audiotv.playback

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.audiotv.AudioTvApplication
import com.audiotv.smb.SmbDataSourceFactory
import com.audiotv.smb.SmbShareConfig

/**
 * Foreground Media3 MediaSessionService for gapless SMB audio streaming
 * (FLAC, MP3, M4A, WAV, OPUS, OGG) with native Google TV remote media key support.
 *
 * Gapless playback is achieved by:
 * - Submitting full album/playlist queues directly to ExoPlayer so it pre-opens the next
 *   SmbDataSource concurrently while the current track plays
 * - Using DefaultExtractorsFactory with MP3 CBR/Xing gapless metadata support
 * - Generous pre-buffering (20s–60s) and WAKE_MODE_NETWORK so LAN Wi-Fi never stalls
 *   between tracks
 */
@OptIn(UnstableApi::class)
class AudioPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val app = application as AudioTvApplication
        val smbDataSourceFactory = SmbDataSourceFactory(app.container.smbSessionManager)

        val defaultExtractors = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setConstantBitrateSeekingAlwaysEnabled(true)
            .setMp3ExtractorFlags(Mp3Extractor.FLAG_DISABLE_ID3_METADATA)

        val extractorsFactory = object : ExtractorsFactory {
            override fun createExtractors(): Array<Extractor> {
                return arrayOf(*defaultExtractors.createExtractors(), DsdExtractor())
            }

            override fun createExtractors(
                uri: Uri,
                responseHeaders: MutableMap<String, MutableList<String>>,
            ): Array<Extractor> {
                val relPath = SmbShareConfig.relativePathFromUri(uri)
                val ext = relPath.substringAfterLast('.', "").lowercase()
                if (ext == "dsf" || ext == "dff") {
                    return arrayOf(DsdExtractor())
                }
                // Pass a file-style URI with the real filename extension so DefaultExtractorsFactory
                // puts the exact matching extractor (FLAC/MP3/MP4/WAV/OGG) at index 0 with zero extra sniffs.
                val hintedUri = if (relPath.isNotBlank()) {
                    Uri.Builder().scheme("file").path("/$relPath").build()
                } else {
                    uri
                }
                return defaultExtractors.createExtractors(hintedUri, responseHeaders)
            }
        }

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 30_000,
                /* maxBufferMs = */ 120_000,
                /* bufferForPlaybackMs = */ 200,
                /* bufferForPlaybackAfterRebufferMs = */ 500
            )
            .setTargetBufferBytes(32 * 1024 * 1024) // 32 MB RAM buffer for hi-res FLAC & DSD
            .setPrioritizeTimeOverSizeThresholds(true)
            .setBackBuffer(
                /* backBufferDurationMs = */ 10_000,
                /* retainBackBufferFromKeyframe = */ false
            )
            .build()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val spectrumAudioProcessor = SpectrumAudioProcessor()
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(spectrumAudioProcessor))
                    // Keep Media3's custom AudioProcessor chain active for all PCM bit depths
                    // (Media3's built-in float output path bypasses custom AudioProcessors).
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }
        }

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(smbDataSourceFactory, extractorsFactory))
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setPauseAtEndOfMediaItems(false)
            .build()

        // Keep SpectrumAnalyzerStore anchored directly to ExoPlayer's hardware-latency-compensated clock
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                SpectrumAnalyzerStore.updatePlaybackClock(player.currentPosition, isPlaying)
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                SpectrumAnalyzerStore.resetStreamAnchor(newPosition.positionMs)
                SpectrumAnalyzerStore.updatePlaybackClock(newPosition.positionMs, player.isPlaying)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                SpectrumAnalyzerStore.resetStreamAnchor(player.currentPosition)
                SpectrumAnalyzerStore.updatePlaybackClock(player.currentPosition, player.isPlaying)
            }
        })

        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
