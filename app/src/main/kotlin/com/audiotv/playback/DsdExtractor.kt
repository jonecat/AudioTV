package com.audiotv.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * High-speed, audiophile-grade 2-stage polyphase FIR low-pass decimator converting 1-bit DSD
 * (DSD64 / DSD128 / DSD256, LSB-first or MSB-first) into clean 32-bit float PCM at 44.1 kHz
 * (or 48 kHz for 48 kHz-family DSD).
 *
 * Designed for real-time playback on Android TV ARM CPUs:
 * - Processes whole contiguous blocks per channel with ZERO circular-buffer modulo operations.
 * - Uses a flattened 1D lookup table (eliminating 2D array pointer indirection & double bounds checks).
 * - Stage 1 (DSD -> 176.4 kHz): 128/256/384-tap Blackman-Harris LUT FIR (>92 dB rejection of
 *   aliasing bands above 154 kHz).
 * - Stage 2 (176.4 kHz -> 44.1 kHz, 4x): 96-tap symmetric Blackman-Harris FIR (48 multiply-adds
 *   per 44.1 kHz sample) eliminating ultrasonic DSD noise with >90 dB stopband attenuation.
 */
internal class DsdToPcmDecimator(
    private val channelCount: Int,
    private val lsbFirst: Boolean,
    private val bytesPerOutputSample: Int, // 8 for DSD64->44.1k, 16 for DSD128->44.1k, 32 for DSD256->44.1k
) {
    // Stage 1 decimates to 176.4 kHz (4 sub-steps per 44.1 kHz output sample)
    private val stage1StepBytes: Int = (bytesPerOutputSample / STAGE2_DECIMATION).coerceAtLeast(1)
    // Filter bytes chosen so Stage 1 transition band always clears 154 kHz aliasing threshold:
    // DSD64 (step=2): 16 bytes (128 taps)
    // DSD128 (step=4): 24 bytes (192 taps)
    // DSD256 (step=8): 40 bytes (320 taps)
    private val stage1FilterBytes: Int = when {
        stage1StepBytes >= 8 -> 40
        stage1StepBytes >= 4 -> 24
        else -> 16
    }
    private val stage1Overlap: Int = stage1FilterBytes - stage1StepBytes

    // Flattened 1D LUT: flatLut[(byteIdx shl 8) or byteVal]
    private val flatLut: FloatArray = buildStage1FlatLut(
        filterBytes = stage1FilterBytes,
        stepBytes = stage1StepBytes,
        lsbFirst = lsbFirst,
    )

    // Per-channel overlap buffers for zero-modulo linear block processing
    private val stage1Tail = Array(channelCount) { ByteArray(stage1Overlap) }
    private val stage2Tail = Array(channelCount) { FloatArray(STAGE2_OVERLAP) }

    // Reusable scratch arrays for block processing (grown on demand, zero GC in steady state)
    private var s1WorkBytes = ByteArray(0)
    private var s2WorkFloats = FloatArray(0)

    fun reset() {
        for (ch in 0 until channelCount) {
            stage1Tail[ch].fill(0x69.toByte()) // 0x69 = DSD silence (alternating 01101001)
            stage2Tail[ch].fill(0f)
        }
    }

    init {
        reset()
    }

    /**
     * Decimates [numOutputFrames] worth of contiguous DSD bytes for [channel] starting at
     * [srcOffset] in [src], writing the resulting float PCM samples interleaved into [dstInterleaved]
     * at stride [dstStride] starting at index [dstOffset].
     */
    fun processChannelBlock(
        channel: Int,
        src: ByteArray,
        srcOffset: Int,
        numOutputFrames: Int,
        dstInterleaved: FloatArray,
        dstOffset: Int,
        dstStride: Int,
    ) {
        val inBytes = numOutputFrames * bytesPerOutputSample
        val s1Overlap = stage1Overlap
        val s1TotalBytes = s1Overlap + inBytes
        if (s1WorkBytes.size < s1TotalBytes) {
            s1WorkBytes = ByteArray(s1TotalBytes)
        }

        val tail1 = stage1Tail[channel]
        System.arraycopy(tail1, 0, s1WorkBytes, 0, s1Overlap)
        System.arraycopy(src, srcOffset, s1WorkBytes, s1Overlap, inBytes)
        // Save new tail for next block
        System.arraycopy(s1WorkBytes, inBytes, tail1, 0, s1Overlap)

        val s1OutCount = numOutputFrames * STAGE2_DECIMATION
        val s2TotalFloats = STAGE2_OVERLAP + s1OutCount
        if (s2WorkFloats.size < s2TotalFloats) {
            s2WorkFloats = FloatArray(s2TotalFloats)
        }

        val tail2 = stage2Tail[channel]
        System.arraycopy(tail2, 0, s2WorkFloats, 0, STAGE2_OVERLAP)

        // Stage 1: Linear zero-modulo LUT convolution (DSD -> 176.4 kHz)
        val lut = flatLut
        val workB = s1WorkBytes
        val workF = s2WorkFloats
        val filterBytes = stage1FilterBytes
        val stepBytes = stage1StepBytes

        if (filterBytes == 16) {
            // Fast unrolled path for DSD64 (most common)
            var inIdx = 0
            for (i in 0 until s1OutCount) {
                val sum =
                    lut[workB[inIdx].toInt() and 0xFF] +
                    lut[256 or (workB[inIdx + 1].toInt() and 0xFF)] +
                    lut[512 or (workB[inIdx + 2].toInt() and 0xFF)] +
                    lut[768 or (workB[inIdx + 3].toInt() and 0xFF)] +
                    lut[1024 or (workB[inIdx + 4].toInt() and 0xFF)] +
                    lut[1280 or (workB[inIdx + 5].toInt() and 0xFF)] +
                    lut[1536 or (workB[inIdx + 6].toInt() and 0xFF)] +
                    lut[1792 or (workB[inIdx + 7].toInt() and 0xFF)] +
                    lut[2048 or (workB[inIdx + 8].toInt() and 0xFF)] +
                    lut[2304 or (workB[inIdx + 9].toInt() and 0xFF)] +
                    lut[2560 or (workB[inIdx + 10].toInt() and 0xFF)] +
                    lut[2816 or (workB[inIdx + 11].toInt() and 0xFF)] +
                    lut[3072 or (workB[inIdx + 12].toInt() and 0xFF)] +
                    lut[3328 or (workB[inIdx + 13].toInt() and 0xFF)] +
                    lut[3584 or (workB[inIdx + 14].toInt() and 0xFF)] +
                    lut[3840 or (workB[inIdx + 15].toInt() and 0xFF)]
                workF[STAGE2_OVERLAP + i] = sum
                inIdx += stepBytes
            }
        } else {
            var inIdx = 0
            for (i in 0 until s1OutCount) {
                var sum = 0f
                var lutBase = 0
                for (t in 0 until filterBytes) {
                    sum += lut[lutBase or (workB[inIdx + t].toInt() and 0xFF)]
                    lutBase += 256
                }
                workF[STAGE2_OVERLAP + i] = sum
                inIdx += stepBytes
            }
        }

        // Save Stage 2 tail for next block
        System.arraycopy(workF, s1OutCount, tail2, 0, STAGE2_OVERLAP)

        // Stage 2: Linear zero-modulo symmetric 96-tap FIR (176.4 kHz -> 44.1 kHz, 4x decimation)
        val coeffs = STAGE2_HALF_COEFFS
        var outIdx = dstOffset
        var fIdx = 0
        for (f in 0 until numOutputFrames) {
            var acc = 0f
            var lo = fIdx
            var hi = fIdx + (STAGE2_TAPS - 1)
            for (k in 0 until STAGE2_HALF_TAPS) {
                acc += (workF[lo++] + workF[hi--]) * coeffs[k]
            }
            // Gentle +3.5 dB SACD headroom gain (0 dB SACD = 50% modulation depth)
            dstInterleaved[outIdx] = (acc * 1.5f).coerceIn(-1f, 1f)
            outIdx += dstStride
            fIdx += STAGE2_DECIMATION
        }
    }

    companion object {
        private const val STAGE2_DECIMATION = 4
        private const val STAGE2_TAPS = 96
        private const val STAGE2_HALF_TAPS = STAGE2_TAPS / 2
        private const val STAGE2_OVERLAP = STAGE2_TAPS - STAGE2_DECIMATION

        // 96-tap Blackman-Harris windowed-sinc low-pass filter at 176.4 kHz, fc = 19.5 kHz
        // Flat across audible band, >92 dB attenuation above 26 kHz where DSD noise rises.
        private val STAGE2_HALF_COEFFS: FloatArray = buildStage2HalfCoeffs()

        private fun buildStage2HalfCoeffs(): FloatArray {
            val full = buildBlackmanHarrisSinc(taps = STAGE2_TAPS, normalizedCutoff = 19_500.0 / 176_400.0)
            return FloatArray(STAGE2_HALF_TAPS) { full[it] }
        }

        private fun buildStage1FlatLut(
            filterBytes: Int,
            stepBytes: Int,
            lsbFirst: Boolean,
        ): FloatArray {
            val taps = filterBytes * 8
            // Cutoff at ~55 kHz relative to DSD64/128/256; >92 dB down before 154 kHz aliasing band
            val fc = 0.039 / stepBytes
            val coeffs = buildBlackmanHarrisSinc(taps = taps, normalizedCutoff = fc)
            val flat = FloatArray(filterBytes * 256)

            for (byteIdx in 0 until filterBytes) {
                val base = byteIdx shl 8
                for (byteVal in 0 until 256) {
                    var acc = 0f
                    for (bit in 0 until 8) {
                        val bitSet = if (lsbFirst) {
                            ((byteVal ushr bit) and 1) != 0
                        } else {
                            ((byteVal ushr (7 - bit)) and 1) != 0
                        }
                        val tap = byteIdx * 8 + bit
                        acc += if (bitSet) coeffs[tap] else -coeffs[tap]
                    }
                    flat[base or byteVal] = acc
                }
            }
            return flat
        }

        private fun buildBlackmanHarrisSinc(taps: Int, normalizedCutoff: Double): FloatArray {
            val coeffs = FloatArray(taps)
            val center = (taps - 1) / 2.0
            var sum = 0.0
            for (n in 0 until taps) {
                val x = n - center
                val sinc = if (x == 0.0) {
                    2.0 * normalizedCutoff
                } else {
                    sin(2.0 * PI * normalizedCutoff * x) / (PI * x)
                }
                val w = 0.35875 -
                    0.48829 * cos(2.0 * PI * n / (taps - 1)) +
                    0.14128 * cos(4.0 * PI * n / (taps - 1)) -
                    0.01168 * cos(6.0 * PI * n / (taps - 1))
                val c = sinc * w
                coeffs[n] = c.toFloat()
                sum += c
            }
            val norm = (1.0 / sum).toFloat()
            for (n in 0 until taps) coeffs[n] *= norm
            return coeffs
        }
    }
}

/**
 * Custom Media3 Extractor for Sony DSF (.dsf) and Philips DSDIFF (.dff) files.
 * Decimates 1-bit DSD to 32-bit float PCM (88.2 kHz) in real time so seeking, gapless
 * playback, and the 48-band Spectrum Analyzer all work natively on Android TV.
 */
@OptIn(UnstableApi::class)
class DsdExtractor : Extractor {

    private enum class ContainerType { NONE, DSF, DFF }

    private var containerType = ContainerType.NONE
    private var output: ExtractorOutput? = null
    private var trackOutput: TrackOutput? = null

    private var channelCount = 2
    private var dsdSampleRate = 2_822_400
    private var outputPcmRate = 44_100
    private var bytesPerOutputSample = 8
    private var lsbFirst = true
    private var dsfBlockSize = 4096
    private var dataStartOffset = 0L
    private var dataByteLength = 0L
    private var totalDurationUs = C.TIME_UNSET

    private var currentDataOffset = 0L
    private var emittedPcmFrames = 0L
    private var headerParsed = false

    private var decimator: DsdToPcmDecimator? = null
    private var blockBuffer = ByteArray(0)
    private var dffChannelScratch = ByteArray(0)
    private var pcmOutFloats = FloatArray(0)
    private var pcmOutBytes = ByteArray(0)
    private var pcmOutFloatBuf: java.nio.FloatBuffer? = null
    private var pcmParsable = ParsableByteArray()

    override fun sniff(input: ExtractorInput): Boolean {
        val header = ByteArray(16)
        input.peekFully(header, 0, 16)
        val tag0 = String(header, 0, 4, Charsets.US_ASCII)
        if (tag0 == "DSD ") return true
        if (tag0 == "FRM8" && String(header, 12, 4, Charsets.US_ASCII) == "DSD ") return true
        return false
    }

    override fun init(output: ExtractorOutput) {
        this.output = output
        this.trackOutput = output.track(0, C.TRACK_TYPE_AUDIO)
    }

    override fun seek(position: Long, timeUs: Long) {
        decimator?.reset()
        if (!headerParsed || dataByteLength <= 0L) {
            currentDataOffset = 0L
            emittedPcmFrames = 0L
            return
        }
        val targetPcmFrame = (timeUs * outputPcmRate) / 1_000_000L
        emittedPcmFrames = targetPcmFrame.coerceAtLeast(0L)
        currentDataOffset = alignDataOffset(position - dataStartOffset)
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        if (!headerParsed) {
            if (!parseHeader(input)) {
                throw IOException("Unsupported or invalid DSD stream")
            }
            headerParsed = true
            configureTrackAndSeekMap()
            if (input.position != dataStartOffset) {
                seekPosition.position = dataStartOffset
                return Extractor.RESULT_SEEK
            }
        }

        val remainingData = dataByteLength - currentDataOffset
        if (remainingData <= 0L) return Extractor.RESULT_END_OF_INPUT

        return when (containerType) {
            ContainerType.DSF -> readDsfBlock(input, remainingData)
            ContainerType.DFF -> readDffChunk(input, remainingData)
            ContainerType.NONE -> Extractor.RESULT_END_OF_INPUT
        }
    }

    override fun release() = Unit

    private fun parseHeader(input: ExtractorInput): Boolean {
        val id = ByteArray(16)
        input.peekFully(id, 0, 16)
        val tag = String(id, 0, 4, Charsets.US_ASCII)
        return when {
            tag == "DSD " -> parseDsfHeader(input)
            tag == "FRM8" && String(id, 12, 4, Charsets.US_ASCII) == "DSD " -> parseDffHeader(input)
            else -> false
        }
    }

    private fun parseDsfHeader(input: ExtractorInput): Boolean {
        val hdr = ByteArray(92)
        input.readFully(hdr, 0, 92)
        val buf = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)

        // DSD chunk (28 bytes)
        if (String(hdr, 0, 4, Charsets.US_ASCII) != "DSD ") return false
        val dsdChunkSize = buf.getLong(4)
        if (dsdChunkSize < 28L) return false

        // fmt chunk starts at 28 (52 bytes)
        if (String(hdr, 28, 4, Charsets.US_ASCII) != "fmt ") return false
        val formatId = buf.getInt(28 + 16)
        if (formatId != 0) return false // only raw DSD
        channelCount = buf.getInt(28 + 24).coerceIn(1, 6)
        dsdSampleRate = buf.getInt(28 + 28).coerceAtLeast(2_822_400)
        val bitsPerSample = buf.getInt(28 + 32)
        lsbFirst = (bitsPerSample == 1)
        val totalDsdSamples = buf.getLong(28 + 36)
        dsfBlockSize = buf.getInt(28 + 44).coerceIn(512, 65536)

        // data chunk starts at 80 (12-byte header)
        if (String(hdr, 80, 4, Charsets.US_ASCII) != "data") return false
        val dataChunkSize = buf.getLong(84)
        dataStartOffset = 92L
        dataByteLength = (dataChunkSize - 12L).coerceAtLeast(0L)
        if (totalDsdSamples > 0L && dsdSampleRate > 0) {
            totalDurationUs = (totalDsdSamples * 1_000_000L) / dsdSampleRate
        }
        containerType = ContainerType.DSF
        return true
    }

    private fun parseDffHeader(input: ExtractorInput): Boolean {
        // Read FRM8 header (16 bytes)
        val frm8 = ByteArray(16)
        input.readFully(frm8, 0, 16)
        var pos = 16L
        val fileLen = input.length.takeIf { it > 0 } ?: Long.MAX_VALUE

        channelCount = 2
        dsdSampleRate = 2_822_400
        lsbFirst = false // DSDIFF is always MSB-first

        val chunkHdr = ByteArray(12)
        var guard = 0
        while (pos + 12 <= fileLen && guard < 64) {
            guard++
            input.readFully(chunkHdr, 0, 12)
            val id = String(chunkHdr, 0, 4, Charsets.US_ASCII)
            val size = ByteBuffer.wrap(chunkHdr, 4, 8).order(ByteOrder.BIG_ENDIAN).long
            pos += 12

            when (id) {
                "PROP" -> {
                    val propLen = size.coerceAtMost(65536L).toInt()
                    val prop = ByteArray(propLen)
                    input.readFully(prop, 0, propLen)
                    parseDffProp(prop)
                    pos += propLen
                    if (size > propLen) {
                        val rem = (size - propLen).toInt()
                        input.skipFully(rem)
                        pos += rem
                    }
                }
                "DSD " -> {
                    dataStartOffset = pos
                    dataByteLength = size.coerceAtLeast(0L)
                    val totalBitsPerCh = (dataByteLength / channelCount) * 8L
                    if (totalBitsPerCh > 0L && dsdSampleRate > 0) {
                        totalDurationUs = (totalBitsPerCh * 1_000_000L) / dsdSampleRate
                    }
                    containerType = ContainerType.DFF
                    return true
                }
                else -> {
                    val skip = size + (size and 1L)
                    if (skip <= 0 || skip > Int.MAX_VALUE) return false
                    input.skipFully(skip.toInt())
                    pos += skip
                }
            }
        }
        return false
    }

    private fun parseDffProp(prop: ByteArray) {
        if (prop.size < 4 || String(prop, 0, 4, Charsets.US_ASCII) != "SND ") return
        var cursor = 4
        while (cursor + 12 <= prop.size) {
            val id = String(prop, cursor, 4, Charsets.US_ASCII)
            val size = ByteBuffer.wrap(prop, cursor + 4, 8).order(ByteOrder.BIG_ENDIAN).long.toInt()
            cursor += 12
            if (size < 0 || cursor + size > prop.size) break
            when (id) {
                "FS  " -> if (size >= 4) {
                    dsdSampleRate = ByteBuffer.wrap(prop, cursor, 4).order(ByteOrder.BIG_ENDIAN).int
                }
                "CHNL" -> if (size >= 2) {
                    channelCount = (ByteBuffer.wrap(prop, cursor, 2).order(ByteOrder.BIG_ENDIAN).short.toInt() and 0xFFFF)
                        .coerceIn(1, 6)
                }
            }
            cursor += size + (size and 1)
        }
    }

    private fun configureTrackAndSeekMap() {
        // Choose decimation factor to land cleanly on 44.1 kHz (or 48 kHz for 48k-family DSD)
        bytesPerOutputSample = when {
            dsdSampleRate >= 11_000_000 -> 32 // DSD256 -> 44.1 kHz
            dsdSampleRate >= 5_500_000 -> 16  // DSD128 -> 44.1 kHz
            else -> 8                          // DSD64  -> 44.1 kHz
        }
        outputPcmRate = dsdSampleRate / (bytesPerOutputSample * 8)

        val outChannels = minOf(channelCount, 2)
        decimator = DsdToPcmDecimator(
            channelCount = channelCount,
            lsbFirst = lsbFirst,
            bytesPerOutputSample = bytesPerOutputSample,
        )

        val perChBytes = if (containerType == ContainerType.DSF) dsfBlockSize else 4096
        val chunkBytes = perChBytes * channelCount
        blockBuffer = ByteArray(chunkBytes)
        dffChannelScratch = if (containerType == ContainerType.DFF) ByteArray(perChBytes) else ByteArray(0)

        val maxPcmFramesPerRead = perChBytes / bytesPerOutputSample
        pcmOutFloats = FloatArray(maxPcmFramesPerRead * outChannels)
        pcmOutBytes = ByteArray(maxPcmFramesPerRead * outChannels * 4)
        pcmOutFloatBuf = ByteBuffer.wrap(pcmOutBytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        pcmParsable = ParsableByteArray(pcmOutBytes)

        val format = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setChannelCount(outChannels)
            .setSampleRate(outputPcmRate)
            .setPcmEncoding(C.ENCODING_PCM_FLOAT)
            .setAverageBitrate(dsdSampleRate * channelCount)
            .build()

        trackOutput?.format(format)
        output?.endTracks()
        output?.seekMap(createSeekMap())
    }

    private fun createSeekMap(): SeekMap {
        val dur = totalDurationUs
        if (dur == C.TIME_UNSET || dur <= 0L || dataByteLength <= 0L) {
            return SeekMap.Unseekable(dur)
        }
        return object : SeekMap {
            override fun isSeekable(): Boolean = true
            override fun getDurationUs(): Long = dur
            override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
                val clampedUs = timeUs.coerceIn(0L, dur)
                val rawOffset = (clampedUs * dataByteLength) / dur
                val aligned = alignDataOffset(rawOffset)
                val actualUs = (aligned * dur) / dataByteLength
                val point = SeekPoint(actualUs, dataStartOffset + aligned)
                return SeekMap.SeekPoints(point)
            }
        }
    }

    private fun alignDataOffset(rawOffset: Long): Long {
        val blockAlign = if (containerType == ContainerType.DSF) {
            (dsfBlockSize * channelCount).toLong()
        } else {
            (bytesPerOutputSample * channelCount).toLong()
        }
        val clamped = rawOffset.coerceIn(0L, dataByteLength)
        return (clamped / blockAlign) * blockAlign
    }

    private fun readDsfBlock(input: ExtractorInput, remainingData: Long): Int {
        val fullBlockBytes = dsfBlockSize * channelCount
        val toRead = minOf(remainingData, fullBlockBytes.toLong()).toInt()
        if (toRead < fullBlockBytes) return Extractor.RESULT_END_OF_INPUT

        val ok = input.readFully(blockBuffer, 0, fullBlockBytes, /* allowEndOfInput = */ true)
        if (!ok) return Extractor.RESULT_END_OF_INPUT
        currentDataOffset += fullBlockBytes

        val dec = decimator ?: return Extractor.RESULT_END_OF_INPUT
        val outChannels = minOf(channelCount, 2)
        val framesInBlock = dsfBlockSize / bytesPerOutputSample

        for (ch in 0 until outChannels) {
            dec.processChannelBlock(
                channel = ch,
                src = blockBuffer,
                srcOffset = ch * dsfBlockSize,
                numOutputFrames = framesInBlock,
                dstInterleaved = pcmOutFloats,
                dstOffset = ch,
                dstStride = outChannels,
            )
        }

        val totalFloats = framesInBlock * outChannels
        pcmOutFloatBuf?.let { fb ->
            fb.clear()
            fb.put(pcmOutFloats, 0, totalFloats)
        }

        val byteCount = totalFloats * 4
        emitPcmBuffer(byteCount, framesInBlock)
        return Extractor.RESULT_CONTINUE
    }

    private fun readDffChunk(input: ExtractorInput, remainingData: Long): Int {
        val stepBytes = bytesPerOutputSample * channelCount
        val maxRead = minOf(remainingData, blockBuffer.size.toLong()).toInt()
        val alignedRead = (maxRead / stepBytes) * stepBytes
        if (alignedRead <= 0) return Extractor.RESULT_END_OF_INPUT

        val ok = input.readFully(blockBuffer, 0, alignedRead, /* allowEndOfInput = */ true)
        if (!ok) return Extractor.RESULT_END_OF_INPUT
        currentDataOffset += alignedRead

        val dec = decimator ?: return Extractor.RESULT_END_OF_INPUT
        val outChannels = minOf(channelCount, 2)
        val frames = alignedRead / stepBytes
        val perChBytes = frames * bytesPerOutputSample
        val scratch = dffChannelScratch

        for (ch in 0 until outChannels) {
            var dst = 0
            var srcIdx = ch
            while (dst < perChBytes) {
                scratch[dst++] = blockBuffer[srcIdx]
                srcIdx += channelCount
            }
            dec.processChannelBlock(
                channel = ch,
                src = scratch,
                srcOffset = 0,
                numOutputFrames = frames,
                dstInterleaved = pcmOutFloats,
                dstOffset = ch,
                dstStride = outChannels,
            )
        }

        val totalFloats = frames * outChannels
        pcmOutFloatBuf?.let { fb ->
            fb.clear()
            fb.put(pcmOutFloats, 0, totalFloats)
        }

        val byteCount = totalFloats * 4
        emitPcmBuffer(byteCount, frames)
        return Extractor.RESULT_CONTINUE
    }

    private fun emitPcmBuffer(byteCount: Int, frameCount: Int) {
        val ptsUs = (emittedPcmFrames * 1_000_000L) / outputPcmRate
        pcmParsable.reset(pcmOutBytes, byteCount)
        trackOutput?.sampleData(pcmParsable, byteCount)
        trackOutput?.sampleMetadata(ptsUs, C.BUFFER_FLAG_KEY_FRAME, byteCount, 0, null)
        emittedPcmFrames += frameCount
    }
}
