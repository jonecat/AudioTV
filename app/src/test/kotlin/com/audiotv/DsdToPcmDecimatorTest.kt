package com.audiotv.playback

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class DsdToPcmDecimatorTest {

    /**
     * Synthesizes a 2nd-order Delta-Sigma modulated 1-bit DSD64 stream from a sine wave
     * (amplitude 0.0 for silence, or e.g. 0.4 for -2 dB SACD).
     */
    private fun encodeDsd64(
        numOutputSamples44k: Int,
        freqHz: Double,
        amplitude: Double,
        lsbFirst: Boolean,
    ): ByteArray {
        val dsdRate = 2_822_400.0
        val totalBytes = numOutputSamples44k * 8 // 64 DSD bits per 44.1 kHz sample
        val out = ByteArray(totalBytes)
        var int1 = 0.0
        var int2 = 0.0
        var bitIdx = 0

        for (b in 0 until totalBytes) {
            var byteVal = 0
            for (bit in 0 until 8) {
                val x = amplitude * sin(2.0 * PI * freqHz * bitIdx / dsdRate)
                val q = if (int2 >= 0.0) 1.0 else -1.0
                int1 += x - q
                int2 += int1 - q
                if (q > 0.0) {
                    byteVal = if (lsbFirst) {
                        byteVal or (1 shl bit)
                    } else {
                        byteVal or (1 shl (7 - bit))
                    }
                }
                bitIdx++
            }
            out[b] = byteVal.toByte()
        }
        return out
    }

    @Test
    fun `decimator suppresses delta-sigma silence noise below minus 75 dB`() {
        val numSamples = 2048
        val dsdBytes = encodeDsd64(numSamples, freqHz = 1000.0, amplitude = 0.0, lsbFirst = true)
        val decimator = DsdToPcmDecimator(channelCount = 1, lsbFirst = true, bytesPerOutputSample = 8)
        val pcm = FloatArray(numSamples)

        // Process in 512-frame blocks (same size as DSF 4096-byte blocks)
        val blockFrames = 512
        for (b in 0 until numSamples step blockFrames) {
            decimator.processChannelBlock(
                channel = 0,
                src = dsdBytes,
                srcOffset = b * 8,
                numOutputFrames = blockFrames,
                dstInterleaved = pcm,
                dstOffset = b,
                dstStride = 1,
            )
        }

        var sumSq = 0.0
        val skip = 256
        for (i in skip until numSamples) {
            val s = pcm[i].toDouble()
            sumSq += s * s
        }
        val rms = sqrt(sumSq / (numSamples - skip))
        val noiseDb = 20.0 * log10(rms.coerceAtLeast(1e-12))
        assertTrue("Expected silence noise < -75 dB, got $noiseDb dB", noiseDb < -75.0)
    }

    @Test
    fun `decimator recovers 1 kHz sine with high SNR for both LSB-first and MSB-first`() {
        for (lsbFirst in listOf(true, false)) {
            val numSamples = 4096
            val dsdBytes = encodeDsd64(numSamples, freqHz = 1000.0, amplitude = 0.4, lsbFirst = lsbFirst)
            val decimator = DsdToPcmDecimator(channelCount = 1, lsbFirst = lsbFirst, bytesPerOutputSample = 8)
            val pcm = FloatArray(numSamples)

            val blockFrames = 512
            for (b in 0 until numSamples step blockFrames) {
                decimator.processChannelBlock(
                    channel = 0,
                    src = dsdBytes,
                    srcOffset = b * 8,
                    numOutputFrames = blockFrames,
                    dstInterleaved = pcm,
                    dstOffset = b,
                    dstStride = 1,
                )
            }

            // 80 exact cycles of 1 kHz at 44.1 kHz = 3528 samples
            val start = 512
            val count = 3528
            val omega = 2.0 * PI * 1000.0 / 44_100.0
            var cosAcc = 0.0
            var sinAcc = 0.0
            for (i in 0 until count) {
                val v = pcm[start + i].toDouble()
                cosAcc += v * cos(omega * i)
                sinAcc += v * sin(omega * i)
            }
            val a = 2.0 * cosAcc / count
            val b = 2.0 * sinAcc / count
            var sigSq = 0.0
            var errSq = 0.0
            for (i in 0 until count) {
                val fit = a * cos(omega * i) + b * sin(omega * i)
                val diff = pcm[start + i].toDouble() - fit
                sigSq += fit * fit
                errSq += diff * diff
            }
            val snrDb = 10.0 * log10(sigSq / errSq.coerceAtLeast(1e-18))
            assertTrue("Expected SNR > 65 dB (lsbFirst=$lsbFirst), got $snrDb dB", snrDb > 65.0)
        }
    }
}
