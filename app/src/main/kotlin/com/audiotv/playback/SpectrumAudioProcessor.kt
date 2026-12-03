package com.audiotv.playback

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.util.ArrayDeque
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class TimestampedSpectrumFrame(
    val playbackMs: Long,
    val bands: FloatArray,
)

/**
 * Playback-clock-synchronized spectrum frame store.
 *
 * ExoPlayer decodes PCM frames into AudioTrack ~200-500ms ahead of speaker output, whereas
 * ExoPlayer.currentPosition accounts for AudioTrack hardware latency. By tagging every FFT
 * frame with its exact audio-stream timestamp and matching against an interpolated 60fps
 * playback clock, the spectrum bars stay locked in sync with the audio you hear.
 */
object SpectrumAnalyzerStore {
    const val BAND_COUNT = 48
    private const val MAX_BUFFER_FRAMES = 400 // ~4.6s of lookahead at ~86 Hz FFT rate

    private val lock = Any()
    private val frames = ArrayDeque<TimestampedSpectrumFrame>(MAX_BUFFER_FRAMES)
    private var lastMatchedBands = FloatArray(BAND_COUNT)

    // Playback clock anchor (updated from ExoPlayer on transitions/seeks and periodic sync)
    @Volatile private var clockAnchorPositionMs: Long = 0L
    @Volatile private var clockAnchorRealtimeMs: Long = 0L
    @Volatile private var isClockRunning: Boolean = false

    // AudioProcessor stream base timestamp (matches ExoPlayer position at last flush/start)
    @Volatile private var streamAnchorPositionMs: Long = 0L

    fun updatePlaybackClock(positionMs: Long, isPlaying: Boolean) {
        clockAnchorPositionMs = positionMs.coerceAtLeast(0L)
        clockAnchorRealtimeMs = SystemClock.elapsedRealtime()
        isClockRunning = isPlaying
    }

    fun resetStreamAnchor(positionMs: Long) {
        val pos = positionMs.coerceAtLeast(0L)
        streamAnchorPositionMs = pos
        clockAnchorPositionMs = pos
        clockAnchorRealtimeMs = SystemClock.elapsedRealtime()
        synchronized(lock) {
            frames.clear()
        }
    }

    fun getStreamAnchorMs(): Long = streamAnchorPositionMs

    fun interpolatedPlaybackPositionMs(): Long {
        val base = clockAnchorPositionMs
        return if (isClockRunning) {
            val elapsed = (SystemClock.elapsedRealtime() - clockAnchorRealtimeMs).coerceIn(0L, 1_500L)
            base + elapsed
        } else {
            base
        }
    }

    fun publish(playbackMs: Long, bands: FloatArray) {
        synchronized(lock) {
            // If playback jumped backward (e.g. seek/new track), discard stale future frames
            val last = frames.peekLast()
            if (last != null && playbackMs + 500L < last.playbackMs) {
                frames.clear()
            }
            frames.addLast(TimestampedSpectrumFrame(playbackMs, bands.copyOf()))
            while (frames.size > MAX_BUFFER_FRAMES) {
                frames.removeFirst()
            }
        }
    }

    /**
     * Returns the FFT frame whose playback timestamp best matches [targetPlaybackMs].
     */
    fun getFrameForPlaybackPosition(targetPlaybackMs: Long): FloatArray {
        synchronized(lock) {
            if (frames.isEmpty()) return lastMatchedBands

            // If target is far behind our earliest buffered frame (e.g. after a seek), don't stall
            val first = frames.peekFirst()!!
            if (first.playbackMs > targetPlaybackMs + 800L) {
                return lastMatchedBands
            }

            // Advance through frames up to targetPlaybackMs
            var matched: TimestampedSpectrumFrame? = null
            while (true) {
                val head = frames.peekFirst() ?: break
                if (head.playbackMs <= targetPlaybackMs) {
                    matched = frames.removeFirst()
                } else {
                    break
                }
            }

            if (matched != null) {
                lastMatchedBands = matched.bands
            }
            return lastMatchedBands
        }
    }

    fun clear() {
        synchronized(lock) {
            frames.clear()
            lastMatchedBands = FloatArray(BAND_COUNT)
        }
    }
}

/**
 * Pass-through Media3 AudioProcessor that taps decoded PCM audio frames, runs a fast
 * 1024-point Radix-2 FFT into 48 logarithmic frequency bands, and tags each frame with
 * its exact audio-stream timestamp for dead-on visual/audio sync.
 */
@OptIn(UnstableApi::class)
class SpectrumAudioProcessor : BaseAudioProcessor() {

    private var sampleRateHz = 44100
    private var channelCount = 2
    private var pcmEncoding = C.ENCODING_PCM_16BIT
    private var hopSamples = 512

    private val ringBuffer = FloatArray(FFT_SIZE)
    private var ringWritePos = 0
    private var samplesSinceLastFft = 0
    private var processedSamplesSinceFlush = 0L

    // Pre-allocated FFT working buffers (zero GC churn on audio thread)
    private val real = FloatArray(FFT_SIZE)
    private val imag = FloatArray(FFT_SIZE)
    private val magnitudes = FloatArray(FFT_SIZE / 2)
    private val bandOutput = FloatArray(SpectrumAnalyzerStore.BAND_COUNT)
    private val hannWindow = FloatArray(FFT_SIZE) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))).toFloat()
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        sampleRateHz = inputAudioFormat.sampleRate.takeIf { it > 0 } ?: 44100
        channelCount = inputAudioFormat.channelCount.takeIf { it > 0 } ?: 2
        pcmEncoding = inputAudioFormat.encoding
        // Keep FFT frame rate steady at ~86 Hz across 44.1 / 48 / 88.2 / 96 / 192 kHz hi-res audio
        hopSamples = (sampleRateHz / 86).coerceAtLeast(512)
        android.util.Log.i("AudioTV-Spectrum", "Configured: rate=$sampleRateHz ch=$channelCount enc=$pcmEncoding hop=$hopSamples")
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val startPos = inputBuffer.position()
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        when (pcmEncoding) {
            C.ENCODING_PCM_16BIT -> extractPcm16(inputBuffer, startPos, remaining)
            C.ENCODING_PCM_FLOAT -> extractPcmFloat(inputBuffer, startPos, remaining)
            C.ENCODING_PCM_24BIT -> extractPcm24(inputBuffer, startPos, remaining)
            C.ENCODING_PCM_32BIT -> extractPcm32(inputBuffer, startPos, remaining)
        }

        val out = replaceOutputBuffer(remaining)
        inputBuffer.position(startPos)
        out.put(inputBuffer)
        out.flip()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onFlush() {
        ringWritePos = 0
        samplesSinceLastFft = 0
        processedSamplesSinceFlush = 0L
        ringBuffer.fill(0f)
    }

    override fun onReset() {
        ringWritePos = 0
        samplesSinceLastFft = 0
        processedSamplesSinceFlush = 0L
        ringBuffer.fill(0f)
        SpectrumAnalyzerStore.clear()
    }

    private fun extractPcm16(buf: ByteBuffer, startPos: Int, remaining: Int) {
        val frameBytes = channelCount * 2
        val frameCount = remaining / frameBytes
        var offset = startPos
        for (i in 0 until frameCount) {
            var sum = 0f
            for (ch in 0 until channelCount) {
                val lo = buf.get(offset).toInt() and 0xFF
                val hi = buf.get(offset + 1).toInt()
                val sample = ((hi shl 8) or lo).toShort().toFloat() / 32768f
                sum += sample
                offset += 2
            }
            pushSample(sum / channelCount)
        }
    }

    private fun extractPcmFloat(buf: ByteBuffer, startPos: Int, remaining: Int) {
        val frameBytes = channelCount * 4
        val frameCount = remaining / frameBytes
        var offset = startPos
        for (i in 0 until frameCount) {
            var sum = 0f
            for (ch in 0 until channelCount) {
                sum += buf.getFloat(offset)
                offset += 4
            }
            pushSample(sum / channelCount)
        }
    }

    private fun extractPcm24(buf: ByteBuffer, startPos: Int, remaining: Int) {
        val frameBytes = channelCount * 3
        val frameCount = remaining / frameBytes
        var offset = startPos
        for (i in 0 until frameCount) {
            var sum = 0f
            for (ch in 0 until channelCount) {
                val b0 = buf.get(offset).toInt() and 0xFF
                val b1 = buf.get(offset + 1).toInt() and 0xFF
                val b2 = buf.get(offset + 2).toInt()
                val sample = ((b2 shl 16) or (b1 shl 8) or b0).toFloat() / 8388608f
                sum += sample
                offset += 3
            }
            pushSample(sum / channelCount)
        }
    }

    private fun extractPcm32(buf: ByteBuffer, startPos: Int, remaining: Int) {
        val frameBytes = channelCount * 4
        val frameCount = remaining / frameBytes
        var offset = startPos
        for (i in 0 until frameCount) {
            var sum = 0f
            for (ch in 0 until channelCount) {
                sum += buf.getInt(offset).toFloat() / 2147483648f
                offset += 4
            }
            pushSample(sum / channelCount)
        }
    }

    private fun pushSample(monoSample: Float) {
        ringBuffer[ringWritePos] = monoSample
        ringWritePos = (ringWritePos + 1) and (FFT_SIZE - 1)
        processedSamplesSinceFlush++
        samplesSinceLastFft++

        if (samplesSinceLastFft >= hopSamples) {
            samplesSinceLastFft = 0
            // Center of the Hann window is FFT_SIZE / 2 samples behind the newest sample
            val centerSample = (processedSamplesSinceFlush - FFT_SIZE / 2).coerceAtLeast(0L)
            val streamPosMs = SpectrumAnalyzerStore.getStreamAnchorMs() + (centerSample * 1000L) / sampleRateHz
            computeSpectrum(streamPosMs)
        }
    }

    private var runningPeakDb = -16f

    private fun computeSpectrum(playbackMs: Long) {
        for (i in 0 until FFT_SIZE) {
            val idx = (ringWritePos + i) and (FFT_SIZE - 1)
            real[i] = ringBuffer[idx] * hannWindow[i]
            imag[i] = 0f
        }

        fftInPlace(real, imag)

        val halfSize = FFT_SIZE / 2
        // 4/N compensates for both single-sided FFT (2/N) and Hann window coherent gain (0.5)
        val invN = 4f / FFT_SIZE
        for (i in 0 until halfSize) {
            val re = real[i]
            val im = imag[i]
            magnitudes[i] = sqrt(re * re + im * im) * invN
        }

        val minFreq = 20.0
        val maxFreq = minOf(20000.0, sampleRateHz * 0.49)
        val logRatio = ln(maxFreq / minFreq)
        val binHz = sampleRateHz.toDouble() / FFT_SIZE.toDouble()
        val bands = SpectrumAnalyzerStore.BAND_COUNT

        var frameMaxDb = -60f
        val bandDb = FloatArray(bands)

        for (b in 0 until bands) {
            val fLow = minFreq * Math.exp(logRatio * b / bands)
            val fHigh = minFreq * Math.exp(logRatio * (b + 1) / bands)
            val startBin = (fLow / binHz).toInt().coerceIn(1, halfSize - 1)
            val endBin = (fHigh / binHz).toInt().coerceIn(startBin, halfSize - 1)

            // Use RMS band energy (much steadier than single-bin max, eliminating phase jitter)
            var sumSq = 0.0
            val binCount = (endBin - startBin + 1).coerceAtLeast(1)
            for (bin in startBin..endBin) {
                val m = magnitudes[bin].toDouble()
                sumSq += m * m
            }
            val rms = sqrt(sumSq / binCount).toFloat()

            // Slight pink-noise tilt (+8 dB across treble) so highs balance nicely against bass
            val tiltBoost = (b.toFloat() / bands) * 8f
            val db = 20f * log10(rms.coerceAtLeast(1e-6f)) + tiltBoost
            bandDb[b] = db
            if (db > frameMaxDb) frameMaxDb = db
        }

        // Gentle adaptive ceiling so both quiet acoustic and loud mastered tracks use 85-95% height
        val targetCeiling = frameMaxDb.coerceIn(-28f, -4f)
        runningPeakDb = if (targetCeiling > runningPeakDb) {
            runningPeakDb + (targetCeiling - runningPeakDb) * 0.18f
        } else {
            runningPeakDb + (targetCeiling - runningPeakDb) * 0.008f
        }

        val ceilingDb = runningPeakDb + 2f
        val dynamicRangeDb = 48f
        val floorDb = ceilingDb - dynamicRangeDb

        for (b in 0 until bands) {
            val normalized = ((bandDb[b] - floorDb) / dynamicRangeDb).coerceIn(0f, 1f)
            bandOutput[b] = normalized
        }

        SpectrumAnalyzerStore.publish(playbackMs, bandOutput)
    }

    private fun fftInPlace(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }

        var len = 2
        while (len <= n) {
            val halfLen = len shr 1
            val angle = -2.0 * PI / len
            val wLenRe = cos(angle).toFloat()
            val wLenIm = sin(angle).toFloat()

            var i = 0
            while (i < n) {
                var wRe = 1f
                var wIm = 0f
                for (k in 0 until halfLen) {
                    val uRe = re[i + k]
                    val uIm = im[i + k]
                    val vRe = re[i + k + halfLen] * wRe - im[i + k + halfLen] * wIm
                    val vIm = re[i + k + halfLen] * wIm + im[i + k + halfLen] * wRe

                    re[i + k] = uRe + vRe
                    im[i + k] = uIm + vIm
                    re[i + k + halfLen] = uRe - vRe
                    im[i + k + halfLen] = uIm - vIm

                    val nextWRe = wRe * wLenRe - wIm * wLenIm
                    wIm = wRe * wLenIm + wIm * wLenRe
                    wRe = nextWRe
                }
                i += len
            }
            len = len shl 1
        }
    }

    companion object {
        private const val FFT_SIZE = 2048
    }
}
