package com.audiotv.indexing

import com.audiotv.smb.RandomAccessByteSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class AudioMetadataParserTest {

    private class InMemoryByteSource(private val bytes: ByteArray) : RandomAccessByteSource {
        override val length: Long = bytes.size.toLong()
        override fun read(fileOffset: Long, buffer: ByteArray, bufferOffset: Int, length: Int): Int {
            if (fileOffset >= bytes.size) return -1
            val count = minOf(length, bytes.size - fileOffset.toInt())
            System.arraycopy(bytes, fileOffset.toInt(), buffer, bufferOffset, count)
            return count
        }
        override fun close() = Unit
    }

    @Test
    fun supportsCriticalAudioFormats() {
        assertTrue(AudioMetadataParser.isSupportedAudioFile("song.flac"))
        assertTrue(AudioMetadataParser.isSupportedAudioFile("song.MP3"))
        assertTrue(AudioMetadataParser.isSupportedAudioFile("song.m4a"))
        assertTrue(AudioMetadataParser.isSupportedAudioFile("song.wav"))
        assertTrue(AudioMetadataParser.isSupportedAudioFile("song.opus"))
    }

    @Test
    fun parsesFlacStreamInfoAndVorbisComments() {
        val out = ByteArrayOutputStream()
        out.write("fLaC".toByteArray(StandardCharsets.US_ASCII))

        // STREAMINFO block (type 0, not last, length 34)
        out.write(byteArrayOf(0x00, 0x00, 0x00, 34))
        val streamInfo = ByteArray(34)
        // Sample rate = 96000 (0x17700), channels = 2 (1), bps = 24 (23 = 0x17), totalSamples = 960000 (10 sec)
        val sr = 96000
        val bpsMinus1 = 23
        val totalSamples = 960000L
        streamInfo[10] = ((sr ushr 12) and 0xFF).toByte()
        streamInfo[11] = ((sr ushr 4) and 0xFF).toByte()
        streamInfo[12] = (((sr and 0x0F) shl 4) or (1 shl 1) or ((bpsMinus1 ushr 4) and 0x01)).toByte()
        streamInfo[13] = (((bpsMinus1 and 0x0F) shl 4) or ((totalSamples ushr 32).toInt() and 0x0F)).toByte()
        streamInfo[14] = ((totalSamples ushr 24) and 0xFF).toByte()
        streamInfo[15] = ((totalSamples ushr 16) and 0xFF).toByte()
        streamInfo[16] = ((totalSamples ushr 8) and 0xFF).toByte()
        streamInfo[17] = (totalSamples and 0xFF).toByte()
        out.write(streamInfo)

        // VORBIS_COMMENT block (type 4, last = 0x84)
        val commentsBuf = ByteArrayOutputStream()
        fun writeLeInt(v: Int) {
            commentsBuf.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        }
        fun writeComment(s: String) {
            val b = s.toByteArray(StandardCharsets.UTF_8)
            writeLeInt(b.size)
            commentsBuf.write(b)
        }
        writeComment("AudioTV") // vendor
        val tags = listOf("TITLE=Hi-Res Track", "ARTIST=Test Band", "ALBUM=Master Edition", "TRACKNUMBER=3/12", "DATE=2025")
        writeLeInt(tags.size)
        tags.forEach { writeComment(it) }
        val commentBytes = commentsBuf.toByteArray()

        out.write(
            byteArrayOf(
                0x84.toByte(),
                ((commentBytes.size ushr 16) and 0xFF).toByte(),
                ((commentBytes.size ushr 8) and 0xFF).toByte(),
                (commentBytes.size and 0xFF).toByte(),
            )
        )
        out.write(commentBytes)

        val meta = AudioMetadataParser.parse(
            source = InMemoryByteSource(out.toByteArray()),
            relativePath = "Test Band/Master Edition/03 - Hi-Res Track.flac",
            extractArtwork = false,
        )

        assertEquals("Hi-Res Track", meta.title)
        assertEquals("Test Band", meta.artist)
        assertEquals("Master Edition", meta.album)
        assertEquals(3, meta.trackNumber)
        assertEquals(2025, meta.year)
        assertEquals(96000, meta.sampleRateHz)
        assertEquals(24, meta.bitDepth)
        assertEquals(10_000L, meta.durationMs)
    }

    @Test
    fun parsesMp3XingVbrDurationAndSampleRate() {
        // Minimal valid MPEG1 Layer III stereo 128kbps 44.1kHz frame with Xing header (1000 frames)
        val frame = ByteArray(417)
        // Frame sync + MPEG1 (3) + Layer III (1) + no CRC (1): 0xFF 0xFB
        frame[0] = 0xFF.toByte()
        frame[1] = 0xFB.toByte()
        // Bitrate index 9 (128kbps = 0x90) | sampleRate index 0 (44.1kHz = 0x00)
        frame[2] = 0x90.toByte()
        // Channel mode 0 (Stereo)
        frame[3] = 0x00.toByte()
        // Xing header at offset 4 + 32 = 36
        "Xing".toByteArray(StandardCharsets.US_ASCII).copyInto(frame, 36)
        // Flags = 0x01 (frames present)
        frame[43] = 0x01
        // Total frames = 1000 (0x000003E8)
        frame[46] = 0x03
        frame[47] = 0xE8.toByte()

        val meta = AudioMetadataParser.parse(
            source = InMemoryByteSource(frame),
            relativePath = "Artist/Album/01 - Track.mp3",
            extractArtwork = false,
        )

        assertEquals(44100, meta.sampleRateHz)
        // 1000 * 1152 * 1000 / 44100 = 26122 ms
        assertEquals(26_122L, meta.durationMs)
    }

    @Test
    fun parsesDsfHeaderDurationAndSampleRate() {
        val dsf = ByteArray(92)
        val buf = ByteBuffer.wrap(dsf).order(ByteOrder.LITTLE_ENDIAN)
        "DSD ".toByteArray(StandardCharsets.US_ASCII).copyInto(dsf, 0)
        buf.putLong(4, 28L)
        buf.putLong(12, 92L)
        buf.putLong(20, 0L) // no ID3
        "fmt ".toByteArray(StandardCharsets.US_ASCII).copyInto(dsf, 28)
        buf.putLong(32, 52L)
        buf.putInt(28 + 24, 2) // stereo
        buf.putInt(28 + 28, 2_822_400) // DSD64
        buf.putInt(28 + 32, 1) // LSB-first
        buf.putLong(28 + 36, 28_224_000L) // 10 seconds
        buf.putInt(28 + 44, 4096)
        "data".toByteArray(StandardCharsets.US_ASCII).copyInto(dsf, 80)
        buf.putLong(84, 12L)

        val meta = AudioMetadataParser.parse(
            source = InMemoryByteSource(dsf),
            relativePath = "Miles Davis/Kind of Blue/01 - So What.dsf",
            extractArtwork = false,
        )

        assertTrue(AudioMetadataParser.isSupportedAudioFile("track.dsf"))
        assertTrue(AudioMetadataParser.isSupportedAudioFile("track.dff"))
        assertEquals(2_822_400, meta.sampleRateHz)
        assertEquals(1, meta.bitDepth)
        assertEquals(10_000L, meta.durationMs)
        assertEquals("So What", meta.title)
        assertEquals("Miles Davis", meta.artist)
    }

    @Test
    fun fallsBackToFolderAndFilenameStructure() {
        val meta = AudioMetadataParser.parse(
            source = InMemoryByteSource(ByteArray(0)),
            relativePath = "Daft Punk/Discovery/01 - One More Time.opus",
            extractArtwork = false,
        )
        assertEquals("One More Time", meta.title)
        assertEquals("Daft Punk", meta.artist)
        assertEquals("Discovery", meta.album)
        assertEquals(1, meta.trackNumber)
    }
}
