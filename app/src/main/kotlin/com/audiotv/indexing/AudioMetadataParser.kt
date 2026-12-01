package com.audiotv.indexing

import com.audiotv.smb.RandomAccessByteSource
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlin.math.min

data class ParsedAudioMetadata(
    val title: String? = null,
    val artist: String? = null,
    val albumArtist: String? = null,
    val album: String? = null,
    val trackNumber: Int = 0,
    val discNumber: Int = 1,
    val year: Int = 0,
    val genre: String = "",
    val durationMs: Long = 0L,
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 0,
    val embeddedArtwork: ByteArray? = null,
)

/**
 * Header-only audio metadata & embedded artwork reader designed for SMB shares.
 * Reads only the tag/header bytes over [RandomAccessByteSource] instead of downloading
 * entire FLAC/WAV/M4A/MP3/OPUS files, keeping network scanning fast and memory-light.
 */
object AudioMetadataParser {

    val SUPPORTED_EXTENSIONS: Set<String> = setOf(
        "flac", "mp3", "m4a", "mp4", "aac", "alac", "wav", "opus", "ogg", "oga", "wv", "aiff", "aif", "dsf", "dff"
    )

    fun isSupportedAudioFile(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in SUPPORTED_EXTENSIONS
    }

    fun parse(
        source: RandomAccessByteSource,
        relativePath: String,
        extractArtwork: Boolean = true,
    ): ParsedAudioMetadata {
        val ext = relativePath.substringAfterLast('.', "").lowercase()
        val parsed = runCatching {
            when (ext) {
                "flac" -> parseFlac(source, extractArtwork)
                "mp3" -> parseMp3(source, extractArtwork)
                "m4a", "mp4", "alac", "aac" -> parseM4a(source, extractArtwork)
                "wav" -> parseWav(source)
                "opus", "ogg", "oga" -> parseOggOpus(source, extractArtwork)
                "dsf" -> parseDsf(source, extractArtwork)
                "dff" -> parseDff(source, extractArtwork)
                else -> ParsedAudioMetadata()
            }
        }.getOrDefault(ParsedAudioMetadata())

        return applyPathFallback(parsed, relativePath)
    }

    private fun readRange(source: RandomAccessByteSource, offset: Long, maxLength: Int): ByteArray {
        val available = (source.length - offset).coerceAtLeast(0L)
        val toRead = min(available, maxLength.toLong()).toInt()
        if (toRead <= 0) return ByteArray(0)
        val buffer = ByteArray(toRead)
        var filled = 0
        while (filled < toRead) {
            val read = source.read(offset + filled, buffer, filled, toRead - filled)
            if (read <= 0) break
            filled += read
        }
        return if (filled == toRead) buffer else buffer.copyOf(filled)
    }

    // -------------------------------------------------------------------------
    // FLAC: fLaC + STREAMINFO (0) + VORBIS_COMMENT (4) + PICTURE (6)
    // -------------------------------------------------------------------------
    private fun parseFlac(source: RandomAccessByteSource, extractArtwork: Boolean): ParsedAudioMetadata {
        val header = readRange(source, 0L, 4)
        if (header.size < 4 || String(header, StandardCharsets.US_ASCII) != "fLaC") {
            return ParsedAudioMetadata()
        }

        var pos = 4L
        var title: String? = null
        var artist: String? = null
        var albumArtist: String? = null
        var album: String? = null
        var trackNumber = 0
        var discNumber = 1
        var year = 0
        var genre = ""
        var durationMs = 0L
        var sampleRate = 0
        var bitDepth = 0
        var artwork: ByteArray? = null

        var isLast = false
        var blockCount = 0
        while (!isLast && pos < source.length && blockCount < 64) {
            blockCount++
            val blockHeader = readRange(source, pos, 4)
            if (blockHeader.size < 4) break
            val b0 = blockHeader[0].toInt() and 0xFF
            isLast = (b0 and 0x80) != 0
            val blockType = b0 and 0x7F
            val blockLength = ((blockHeader[1].toInt() and 0xFF) shl 16) or
                ((blockHeader[2].toInt() and 0xFF) shl 8) or
                (blockHeader[3].toInt() and 0xFF)
            pos += 4

            when (blockType) {
                0 -> { // STREAMINFO (34 bytes)
                    if (blockLength >= 34) {
                        val data = readRange(source, pos, 34)
                        if (data.size >= 18) {
                            val srHigh = (data[10].toInt() and 0xFF) shl 12
                            val srMid = (data[11].toInt() and 0xFF) shl 4
                            val srLow = (data[12].toInt() and 0xF0) ushr 4
                            sampleRate = srHigh or srMid or srLow

                            val bpsHigh = (data[12].toInt() and 0x01) shl 4
                            val bpsLow = (data[13].toInt() and 0xF0) ushr 4
                            bitDepth = (bpsHigh or bpsLow) + 1

                            val totalSamples = ((data[13].toLong() and 0x0F) shl 32) or
                                ((data[14].toLong() and 0xFF) shl 24) or
                                ((data[15].toLong() and 0xFF) shl 16) or
                                ((data[16].toLong() and 0xFF) shl 8) or
                                (data[17].toLong() and 0xFF)

                            if (sampleRate > 0 && totalSamples > 0) {
                                durationMs = (totalSamples * 1000L) / sampleRate
                            }
                        }
                    }
                }
                4 -> { // VORBIS_COMMENT
                    if (blockLength in 8..(512 * 1024)) {
                        val data = readRange(source, pos, blockLength)
                        val comments = parseVorbisComments(data)
                        title = comments["TITLE"] ?: title
                        artist = comments["ARTIST"] ?: artist
                        albumArtist = comments["ALBUMARTIST"] ?: comments["ALBUM_ARTIST"] ?: albumArtist
                        album = comments["ALBUM"] ?: album
                        trackNumber = parseNumberPrefix(comments["TRACKNUMBER"]) ?: trackNumber
                        discNumber = parseNumberPrefix(comments["DISCNUMBER"]) ?: discNumber
                        year = parseYear(comments["DATE"] ?: comments["YEAR"]) ?: year
                        genre = comments["GENRE"] ?: genre
                    }
                }
                6 -> { // PICTURE
                    if (extractArtwork && artwork == null && blockLength in 32..(4 * 1024 * 1024)) {
                        val data = readRange(source, pos, blockLength)
                        artwork = parseFlacPictureBlock(data)
                    }
                }
            }
            pos += blockLength
        }

        return ParsedAudioMetadata(
            title = title,
            artist = artist,
            albumArtist = albumArtist,
            album = album,
            trackNumber = trackNumber,
            discNumber = discNumber,
            year = year,
            genre = genre,
            durationMs = durationMs,
            sampleRateHz = sampleRate,
            bitDepth = bitDepth,
            embeddedArtwork = artwork,
        )
    }

    private fun parseFlacPictureBlock(data: ByteArray): ByteArray? {
        if (data.size < 32) return null
        val buf = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
        buf.int // picture type
        val mimeLen = buf.int
        if (mimeLen < 0 || buf.remaining() < mimeLen + 4) return null
        buf.position(buf.position() + mimeLen)
        val descLen = buf.int
        if (descLen < 0 || buf.remaining() < descLen + 20) return null
        buf.position(buf.position() + descLen + 16) // skip desc + w/h/depth/colors
        val picLen = buf.int
        if (picLen <= 0 || buf.remaining() < picLen) return null
        val out = ByteArray(picLen)
        buf.get(out)
        return out
    }

    private fun parseVorbisComments(data: ByteArray): Map<String, String> {
        val result = HashMap<String, String>()
        if (data.size < 8) return result
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val vendorLen = buf.int
        if (vendorLen < 0 || buf.remaining() < vendorLen + 4) return result
        buf.position(buf.position() + vendorLen)
        val count = buf.int.coerceAtMost(256)
        for (i in 0 until count) {
            if (buf.remaining() < 4) break
            val len = buf.int
            if (len <= 0 || buf.remaining() < len) break
            val bytes = ByteArray(len)
            buf.get(bytes)
            val entry = String(bytes, StandardCharsets.UTF_8)
            val eq = entry.indexOf('=')
            if (eq > 0) {
                val key = entry.substring(0, eq).uppercase()
                val value = entry.substring(eq + 1).trim()
                if (value.isNotEmpty() && !result.containsKey(key)) {
                    result[key] = value
                }
            }
        }
        return result
    }

    // -------------------------------------------------------------------------
    // MP3: ID3v2.3 / ID3v2.4 header + MPEG frame / Xing / VBRI duration + ID3v1 fallback
    // -------------------------------------------------------------------------
    private fun parseMp3(source: RandomAccessByteSource, extractArtwork: Boolean): ParsedAudioMetadata {
        var title: String? = null
        var artist: String? = null
        var albumArtist: String? = null
        var album: String? = null
        var trackNumber = 0
        var discNumber = 1
        var year = 0
        var genre = ""
        var durationMs = 0L
        var sampleRateHz = 0
        var artwork: ByteArray? = null
        var audioStartOffset = 0L

        val header = readRange(source, 0L, 10)
        if (header.size == 10 && header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()) {
            val majorVersion = header[3].toInt() and 0xFF
            val flags = header[5].toInt() and 0xFF
            val hasFooter = (flags and 0x10) != 0
            val tagSize = syncSafeInt(header, 6)
            audioStartOffset = 10L + tagSize + if (hasFooter) 10L else 0L
            val maxRead = min(tagSize, if (extractArtwork) 3 * 1024 * 1024 else 128 * 1024)
            val tagData = readRange(source, 10L, maxRead)

            if (majorVersion == 3 || majorVersion == 4) {
                var idx = 0
                while (idx + 10 <= tagData.size) {
                    val frameId = String(tagData, idx, 4, StandardCharsets.US_ASCII)
                    if (frameId.all { it == '\u0000' }) break
                    val frameSize = if (majorVersion == 4) {
                        syncSafeInt(tagData, idx + 4)
                    } else {
                        bigEndianInt(tagData, idx + 4)
                    }
                    idx += 10
                    if (frameSize <= 0 || idx + frameSize > tagData.size) break

                    when (frameId) {
                        "TIT2" -> title = decodeId3Text(tagData, idx, frameSize)
                        "TPE1" -> artist = decodeId3Text(tagData, idx, frameSize)
                        "TPE2" -> albumArtist = decodeId3Text(tagData, idx, frameSize)
                        "TALB" -> album = decodeId3Text(tagData, idx, frameSize)
                        "TRCK" -> trackNumber = parseNumberPrefix(decodeId3Text(tagData, idx, frameSize)) ?: trackNumber
                        "TPOS" -> discNumber = parseNumberPrefix(decodeId3Text(tagData, idx, frameSize)) ?: discNumber
                        "TDRC", "TYER" -> year = parseYear(decodeId3Text(tagData, idx, frameSize)) ?: year
                        "TCON" -> genre = decodeId3Text(tagData, idx, frameSize) ?: genre
                        "TLEN" -> durationMs = decodeId3Text(tagData, idx, frameSize)?.toLongOrNull() ?: durationMs
                        "APIC" -> if (extractArtwork && artwork == null) {
                            artwork = extractId3Apic(tagData, idx, frameSize)
                        }
                    }
                    idx += frameSize
                }
            }
        }

        // Parse first MPEG audio frame for exact sample rate and Xing/VBRI/CBR duration
        val mp3AudioInfo = parseMp3AudioFrameInfo(source, audioStartOffset)
        if (mp3AudioInfo.sampleRateHz > 0) sampleRateHz = mp3AudioInfo.sampleRateHz
        if (mp3AudioInfo.durationMs > 0L) durationMs = mp3AudioInfo.durationMs

        // ID3v1 fallback (last 128 bytes)
        if (title == null && source.length >= 128) {
            val tail = readRange(source, source.length - 128L, 128)
            if (tail.size == 128 && String(tail, 0, 3, StandardCharsets.US_ASCII) == "TAG") {
                title = String(tail, 3, 30, StandardCharsets.ISO_8859_1).trim('\u0000', ' ').ifEmpty { null }
                artist = artist ?: String(tail, 33, 30, StandardCharsets.ISO_8859_1).trim('\u0000', ' ').ifEmpty { null }
                album = album ?: String(tail, 63, 30, StandardCharsets.ISO_8859_1).trim('\u0000', ' ').ifEmpty { null }
                if (year == 0) {
                    year = parseYear(String(tail, 93, 4, StandardCharsets.US_ASCII)) ?: 0
                }
            }
        }

        return ParsedAudioMetadata(
            title = title,
            artist = artist,
            albumArtist = albumArtist,
            album = album,
            trackNumber = trackNumber,
            discNumber = discNumber,
            year = year,
            genre = genre,
            durationMs = durationMs,
            sampleRateHz = sampleRateHz,
            embeddedArtwork = artwork,
        )
    }

    private data class Mp3FrameInfo(val durationMs: Long = 0L, val sampleRateHz: Int = 0)

    private fun parseMp3AudioFrameInfo(source: RandomAccessByteSource, startOffset: Long): Mp3FrameInfo {
        if (startOffset >= source.length) return Mp3FrameInfo()
        val probe = readRange(source, startOffset, 8192)
        if (probe.size < 4) return Mp3FrameInfo()

        val srMpeg1 = intArrayOf(44100, 48000, 32000)
        val srMpeg2 = intArrayOf(22050, 24000, 16000)
        val srMpeg25 = intArrayOf(11025, 12000, 8000)
        val brMpeg1L3 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
        val brMpeg2L3 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0)

        for (i in 0 until probe.size - 4) {
            val b0 = probe[i].toInt() and 0xFF
            val b1 = probe[i + 1].toInt() and 0xFF
            if (b0 != 0xFF || (b1 and 0xE0) != 0xE0) continue

            val versionBits = (b1 ushr 3) and 0x03
            val layerBits = (b1 ushr 1) and 0x03
            if (versionBits == 1 || layerBits == 0) continue // reserved

            val b2 = probe[i + 2].toInt() and 0xFF
            val bitrateIdx = (b2 ushr 4) and 0x0F
            val srIdx = (b2 ushr 2) and 0x03
            if (bitrateIdx == 0 || bitrateIdx == 15 || srIdx == 3) continue

            val b3 = probe[i + 3].toInt() and 0xFF
            val channelMode = (b3 ushr 6) and 0x03
            val isMono = channelMode == 3

            val sampleRate = when (versionBits) {
                3 -> srMpeg1[srIdx]
                2 -> srMpeg2[srIdx]
                0 -> srMpeg25[srIdx]
                else -> 0
            }
            val bitrateKbps = if (versionBits == 3) brMpeg1L3[bitrateIdx] else brMpeg2L3[bitrateIdx]
            if (sampleRate <= 0 || bitrateKbps <= 0) continue

            val samplesPerFrame = if (versionBits == 3) 1152L else 576L

            // Check for Xing / Info VBR header inside this first frame
            val sideInfoSize = if (versionBits == 3) {
                if (isMono) 17 else 32
            } else {
                if (isMono) 9 else 17
            }
            val xingOffset = i + 4 + sideInfoSize
            if (xingOffset + 12 <= probe.size) {
                val tag = String(probe, xingOffset, 4, StandardCharsets.US_ASCII)
                if (tag == "Xing" || tag == "Info") {
                    val flags = bigEndianInt(probe, xingOffset + 4)
                    if ((flags and 0x01) != 0) {
                        val totalFrames = bigEndianInt(probe, xingOffset + 8).toLong() and 0xFFFFFFFFL
                        if (totalFrames > 0L) {
                            val durMs = (totalFrames * samplesPerFrame * 1000L) / sampleRate
                            return Mp3FrameInfo(durationMs = durMs, sampleRateHz = sampleRate)
                        }
                    }
                }
            }

            // Check for Fraunhofer VBRI header (always at frame offset + 36)
            val vbriOffset = i + 36
            if (vbriOffset + 18 <= probe.size && String(probe, vbriOffset, 4, StandardCharsets.US_ASCII) == "VBRI") {
                val totalFrames = bigEndianInt(probe, vbriOffset + 14).toLong() and 0xFFFFFFFFL
                if (totalFrames > 0L) {
                    val durMs = (totalFrames * samplesPerFrame * 1000L) / sampleRate
                    return Mp3FrameInfo(durationMs = durMs, sampleRateHz = sampleRate)
                }
            }

            // CBR fallback using remaining audio payload bytes and frame bitrate
            val audioBytes = (source.length - (startOffset + i)).coerceAtLeast(0L)
            val durMs = if (audioBytes > 0L) (audioBytes * 8L) / bitrateKbps else 0L
            return Mp3FrameInfo(durationMs = durMs, sampleRateHz = sampleRate)
        }

        return Mp3FrameInfo()
    }

    private fun decodeId3Text(data: ByteArray, offset: Int, length: Int): String? {
        if (length <= 1) return null
        val encoding = data[offset].toInt() and 0xFF
        val start = offset + 1
        val len = length - 1
        val raw = when (encoding) {
            0 -> String(data, start, len, StandardCharsets.ISO_8859_1)
            1 -> String(data, start, len, StandardCharsets.UTF_16)
            2 -> String(data, start, len, StandardCharsets.UTF_16BE)
            else -> String(data, start, len, StandardCharsets.UTF_8)
        }
        return raw.trim('\u0000', ' ').ifEmpty { null }
    }

    private fun extractId3Apic(data: ByteArray, offset: Int, length: Int): ByteArray? {
        if (length < 8) return null
        val encoding = data[offset].toInt() and 0xFF
        var pos = offset + 1
        val end = offset + length
        // Skip MIME type (null-terminated)
        while (pos < end && data[pos] != 0.toByte()) pos++
        pos++ // null
        if (pos >= end) return null
        pos++ // picture type byte
        // Skip description (null-terminated, 2 bytes for UTF-16)
        if (encoding == 1 || encoding == 2) {
            while (pos + 1 < end && !(data[pos] == 0.toByte() && data[pos + 1] == 0.toByte())) pos += 2
            pos += 2
        } else {
            while (pos < end && data[pos] != 0.toByte()) pos++
            pos++
        }
        if (pos >= end) return null
        return data.copyOfRange(pos, end)
    }

    // -------------------------------------------------------------------------
    // M4A / MP4 / ALAC: ISO BMFF atoms (moov -> mvhd / udta -> meta -> ilst)
    // -------------------------------------------------------------------------
    private fun parseM4a(source: RandomAccessByteSource, extractArtwork: Boolean): ParsedAudioMetadata {
        var pos = 0L
        var moovOffset = -1L
        var moovSize = 0L
        var boxGuard = 0
        while (pos + 8 <= source.length && boxGuard < 64) {
            boxGuard++
            val hdr = readRange(source, pos, 16)
            if (hdr.size < 8) break
            var size = bigEndianInt(hdr, 0).toLong() and 0xFFFFFFFFL
            val type = String(hdr, 4, 4, StandardCharsets.ISO_8859_1)
            if (size == 1L && hdr.size >= 16) {
                size = ByteBuffer.wrap(hdr, 8, 8).order(ByteOrder.BIG_ENDIAN).long
            } else if (size == 0L) {
                size = source.length - pos
            }
            if (size < 8) break
            if (type == "moov") {
                moovOffset = pos + 8
                moovSize = size - 8
                break
            }
            pos += size
        }

        if (moovOffset < 0 || moovSize <= 0) return ParsedAudioMetadata()
        val moovBytes = readRange(source, moovOffset, min(moovSize, 3L * 1024 * 1024).toInt())

        var title: String? = null
        var artist: String? = null
        var albumArtist: String? = null
        var album: String? = null
        var trackNumber = 0
        var discNumber = 1
        var year = 0
        var genre = ""
        var durationMs = 0L
        var artwork: ByteArray? = null

        fun scanAtoms(start: Int, end: Int, insideMeta: Boolean = false) {
            var cursor = if (insideMeta) start + 4 else start // meta box has 4-byte version/flags
            while (cursor + 8 <= end) {
                val size = bigEndianInt(moovBytes, cursor)
                if (size < 8 || cursor + size > end) break
                val type = String(moovBytes, cursor + 4, 4, StandardCharsets.ISO_8859_1)
                val bodyStart = cursor + 8
                val bodyEnd = cursor + size

                when (type) {
                    "mvhd" -> {
                        if (bodyStart + 20 <= bodyEnd) {
                            val version = moovBytes[bodyStart].toInt() and 0xFF
                            if (version == 0 && bodyStart + 20 <= bodyEnd) {
                                val timescale = bigEndianInt(moovBytes, bodyStart + 12).toLong() and 0xFFFFFFFFL
                                val dur = bigEndianInt(moovBytes, bodyStart + 16).toLong() and 0xFFFFFFFFL
                                if (timescale > 0) durationMs = (dur * 1000L) / timescale
                            } else if (version == 1 && bodyStart + 32 <= bodyEnd) {
                                val timescale = bigEndianInt(moovBytes, bodyStart + 20).toLong() and 0xFFFFFFFFL
                                val dur = ByteBuffer.wrap(moovBytes, bodyStart + 24, 8).order(ByteOrder.BIG_ENDIAN).long
                                if (timescale > 0) durationMs = (dur * 1000L) / timescale
                            }
                        }
                    }
                    "udta", "ilst" -> scanAtoms(bodyStart, bodyEnd, insideMeta = false)
                    "meta" -> scanAtoms(bodyStart, bodyEnd, insideMeta = true)
                    "\u00A9nam" -> title = readMp4DataText(moovBytes, bodyStart, bodyEnd) ?: title
                    "\u00A9ART" -> artist = readMp4DataText(moovBytes, bodyStart, bodyEnd) ?: artist
                    "aART" -> albumArtist = readMp4DataText(moovBytes, bodyStart, bodyEnd) ?: albumArtist
                    "\u00A9alb" -> album = readMp4DataText(moovBytes, bodyStart, bodyEnd) ?: album
                    "\u00A9day" -> year = parseYear(readMp4DataText(moovBytes, bodyStart, bodyEnd)) ?: year
                    "\u00A9gen" -> genre = readMp4DataText(moovBytes, bodyStart, bodyEnd) ?: genre
                    "trkn" -> trackNumber = readMp4PairFirst(moovBytes, bodyStart, bodyEnd) ?: trackNumber
                    "disk" -> discNumber = readMp4PairFirst(moovBytes, bodyStart, bodyEnd) ?: discNumber
                    "covr" -> if (extractArtwork && artwork == null) {
                        artwork = readMp4DataBytes(moovBytes, bodyStart, bodyEnd)
                    }
                }
                cursor += size
            }
        }

        scanAtoms(0, moovBytes.size)
        return ParsedAudioMetadata(
            title = title,
            artist = artist,
            albumArtist = albumArtist,
            album = album,
            trackNumber = trackNumber,
            discNumber = discNumber,
            year = year,
            genre = genre,
            durationMs = durationMs,
            embeddedArtwork = artwork,
        )
    }

    private fun readMp4DataBytes(buf: ByteArray, start: Int, end: Int): ByteArray? {
        var cursor = start
        while (cursor + 16 <= end) {
            val size = bigEndianInt(buf, cursor)
            if (size < 16 || cursor + size > end) break
            val type = String(buf, cursor + 4, 4, StandardCharsets.ISO_8859_1)
            if (type == "data") {
                return buf.copyOfRange(cursor + 16, cursor + size)
            }
            cursor += size
        }
        return null
    }

    private fun readMp4DataText(buf: ByteArray, start: Int, end: Int): String? {
        val bytes = readMp4DataBytes(buf, start, end) ?: return null
        return String(bytes, StandardCharsets.UTF_8).trim('\u0000', ' ').ifEmpty { null }
    }

    private fun readMp4PairFirst(buf: ByteArray, start: Int, end: Int): Int? {
        val bytes = readMp4DataBytes(buf, start, end) ?: return null
        if (bytes.size < 4) return null
        return ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
    }

    // -------------------------------------------------------------------------
    // WAV: RIFF/WAVE fmt + data duration + LIST/INFO metadata
    // -------------------------------------------------------------------------
    private fun parseWav(source: RandomAccessByteSource): ParsedAudioMetadata {
        val riff = readRange(source, 0L, 12)
        if (riff.size < 12 ||
            String(riff, 0, 4, StandardCharsets.US_ASCII) != "RIFF" ||
            String(riff, 8, 4, StandardCharsets.US_ASCII) != "WAVE"
        ) {
            return ParsedAudioMetadata()
        }

        var pos = 12L
        var sampleRate = 0
        var bitDepth = 0
        var byteRate = 0
        var dataSize = 0L
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var year = 0
        var genre = ""
        var trackNumber = 0

        var chunkGuard = 0
        while (pos + 8 <= source.length && chunkGuard < 64) {
            chunkGuard++
            val hdr = readRange(source, pos, 8)
            if (hdr.size < 8) break
            val chunkId = String(hdr, 0, 4, StandardCharsets.US_ASCII)
            val chunkSize = littleEndianInt(hdr, 4).toLong() and 0xFFFFFFFFL
            pos += 8

            when (chunkId) {
                "fmt " -> {
                    val fmt = readRange(source, pos, min(chunkSize, 40L).toInt())
                    if (fmt.size >= 16) {
                        sampleRate = littleEndianInt(fmt, 4)
                        byteRate = littleEndianInt(fmt, 8)
                        bitDepth = (fmt[14].toInt() and 0xFF) or ((fmt[15].toInt() and 0xFF) shl 8)
                    }
                }
                "data" -> {
                    dataSize = chunkSize
                }
                "LIST" -> {
                    if (chunkSize in 8..(256 * 1024)) {
                        val listData = readRange(source, pos, chunkSize.toInt())
                        if (listData.size >= 4 && String(listData, 0, 4, StandardCharsets.US_ASCII) == "INFO") {
                            var sub = 4
                            while (sub + 8 <= listData.size) {
                                val id = String(listData, sub, 4, StandardCharsets.US_ASCII)
                                val sz = littleEndianInt(listData, sub + 4)
                                sub += 8
                                if (sz <= 0 || sub + sz > listData.size) break
                                val text = String(listData, sub, sz, StandardCharsets.UTF_8).trim('\u0000', ' ')
                                when (id) {
                                    "INAM" -> title = text.ifEmpty { title }
                                    "IART" -> artist = text.ifEmpty { artist }
                                    "IPRD" -> album = text.ifEmpty { album }
                                    "ICRD" -> year = parseYear(text) ?: year
                                    "IGNR" -> genre = text.ifEmpty { genre }
                                    "ITRK" -> trackNumber = parseNumberPrefix(text) ?: trackNumber
                                }
                                sub += sz + (sz and 1)
                            }
                        }
                    }
                }
            }
            pos += chunkSize + (chunkSize and 1L)
        }

        val durationMs = if (byteRate > 0 && dataSize > 0) (dataSize * 1000L) / byteRate else 0L
        return ParsedAudioMetadata(
            title = title,
            artist = artist,
            album = album,
            trackNumber = trackNumber,
            year = year,
            genre = genre,
            durationMs = durationMs,
            sampleRateHz = sampleRate,
            bitDepth = bitDepth,
        )
    }

    // -------------------------------------------------------------------------
    // OGG / OPUS: OggS pages with OpusHead / OpusTags / Vorbis comments
    // -------------------------------------------------------------------------
    private fun parseOggOpus(source: RandomAccessByteSource, extractArtwork: Boolean): ParsedAudioMetadata {
        val headBytes = readRange(source, 0L, if (extractArtwork) 512 * 1024 else 64 * 1024)
        if (headBytes.size < 32 || String(headBytes, 0, 4, StandardCharsets.US_ASCII) != "OggS") {
            return ParsedAudioMetadata()
        }

        val payloads = extractOggPagePayloads(headBytes, maxPages = 6)
        var sampleRate = 48000
        var comments: Map<String, String> = emptyMap()

        for (payload in payloads) {
            if (payload.size >= 19 && String(payload, 0, 8, StandardCharsets.US_ASCII) == "OpusHead") {
                sampleRate = 48000
            } else if (payload.size >= 16 && String(payload, 0, 8, StandardCharsets.US_ASCII) == "OpusTags") {
                comments = parseVorbisComments(payload.copyOfRange(8, payload.size))
                break
            } else if (payload.size >= 30 && payload[0] == 1.toByte() && String(payload, 1, 6, StandardCharsets.US_ASCII) == "vorbis") {
                sampleRate = littleEndianInt(payload, 12)
            } else if (payload.size >= 16 && payload[0] == 3.toByte() && String(payload, 1, 6, StandardCharsets.US_ASCII) == "vorbis") {
                comments = parseVorbisComments(payload.copyOfRange(7, payload.size))
                break
            }
        }

        // Estimate duration from last OggS granule position near EOF
        var durationMs = 0L
        if (sampleRate > 0 && source.length > 64) {
            val tailSize = min(source.length, 65536L).toInt()
            val tail = readRange(source, source.length - tailSize, tailSize)
            val granule = findLastOggGranulePosition(tail)
            if (granule > 0) {
                durationMs = (granule * 1000L) / sampleRate
            }
        }

        var artwork: ByteArray? = null
        if (extractArtwork) {
            val b64Pic = comments["METADATA_BLOCK_PICTURE"]
            if (!b64Pic.isNullOrBlank()) {
                artwork = runCatching {
                    val decoded = Base64.getDecoder().decode(b64Pic)
                    parseFlacPictureBlock(decoded)
                }.getOrNull()
            }
        }

        return ParsedAudioMetadata(
            title = comments["TITLE"],
            artist = comments["ARTIST"],
            albumArtist = comments["ALBUMARTIST"] ?: comments["ALBUM_ARTIST"],
            album = comments["ALBUM"],
            trackNumber = parseNumberPrefix(comments["TRACKNUMBER"]) ?: 0,
            discNumber = parseNumberPrefix(comments["DISCNUMBER"]) ?: 1,
            year = parseYear(comments["DATE"] ?: comments["YEAR"]) ?: 0,
            genre = comments["GENRE"].orEmpty(),
            durationMs = durationMs,
            sampleRateHz = sampleRate,
            embeddedArtwork = artwork,
        )
    }

    private fun extractOggPagePayloads(data: ByteArray, maxPages: Int): List<ByteArray> {
        val result = mutableListOf<ByteArray>()
        var pos = 0
        while (pos + 27 <= data.size && result.size < maxPages) {
            if (data[pos] != 'O'.code.toByte() || data[pos + 1] != 'g'.code.toByte() ||
                data[pos + 2] != 'g'.code.toByte() || data[pos + 3] != 'S'.code.toByte()
            ) break
            val pageSegments = data[pos + 26].toInt() and 0xFF
            if (pos + 27 + pageSegments > data.size) break
            var bodySize = 0
            for (i in 0 until pageSegments) {
                bodySize += data[pos + 27 + i].toInt() and 0xFF
            }
            val bodyStart = pos + 27 + pageSegments
            if (bodyStart + bodySize > data.size) break
            result.add(data.copyOfRange(bodyStart, bodyStart + bodySize))
            pos = bodyStart + bodySize
        }
        return result
    }

    private fun findLastOggGranulePosition(tail: ByteArray): Long {
        for (i in tail.size - 14 downTo 0) {
            if (tail[i] == 'O'.code.toByte() && tail[i + 1] == 'g'.code.toByte() &&
                tail[i + 2] == 'g'.code.toByte() && tail[i + 3] == 'S'.code.toByte()
            ) {
                val granule = ByteBuffer.wrap(tail, i + 6, 8).order(ByteOrder.LITTLE_ENDIAN).long
                if (granule > 0) return granule
            }
        }
        return -1L
    }

    // -------------------------------------------------------------------------
    // DSF (Sony DSD Stream File): DSD + fmt + trailing ID3v2 tag
    // -------------------------------------------------------------------------
    private fun parseDsf(source: RandomAccessByteSource, extractArtwork: Boolean): ParsedAudioMetadata {
        val hdr = readRange(source, 0L, 92)
        if (hdr.size < 80 ||
            String(hdr, 0, 4, StandardCharsets.US_ASCII) != "DSD " ||
            String(hdr, 28, 4, StandardCharsets.US_ASCII) != "fmt "
        ) {
            return ParsedAudioMetadata()
        }

        val buf = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
        val id3Offset = buf.getLong(20)
        val sampleRate = buf.getInt(28 + 28)
        val sampleCount = buf.getLong(28 + 36)
        val durationMs = if (sampleRate > 0 && sampleCount > 0) (sampleCount * 1000L) / sampleRate else 0L

        val id3Meta = if (id3Offset in 92L until source.length) {
            parseId3v2AtOffset(source, id3Offset, extractArtwork)
        } else {
            ParsedAudioMetadata()
        }

        return id3Meta.copy(
            durationMs = if (durationMs > 0L) durationMs else id3Meta.durationMs,
            sampleRateHz = sampleRate,
            bitDepth = 1,
        )
    }

    // -------------------------------------------------------------------------
    // DFF (Philips DSDIFF): FRM8 -> PROP (FS/CHNL) + DSD + optional DIIN / ID3
    // -------------------------------------------------------------------------
    private fun parseDff(source: RandomAccessByteSource, extractArtwork: Boolean): ParsedAudioMetadata {
        val frm8 = readRange(source, 0L, 16)
        if (frm8.size < 16 ||
            String(frm8, 0, 4, StandardCharsets.US_ASCII) != "FRM8" ||
            String(frm8, 12, 4, StandardCharsets.US_ASCII) != "DSD "
        ) {
            return ParsedAudioMetadata()
        }

        var pos = 16L
        var sampleRate = 2_822_400
        var channels = 2
        var durationMs = 0L
        var title: String? = null
        var artist: String? = null
        var id3Meta = ParsedAudioMetadata()

        var guard = 0
        while (pos + 12 <= source.length && guard < 48) {
            guard++
            val hdr = readRange(source, pos, 12)
            if (hdr.size < 12) break
            val id = String(hdr, 0, 4, StandardCharsets.US_ASCII)
            val size = ByteBuffer.wrap(hdr, 4, 8).order(ByteOrder.BIG_ENDIAN).long
            pos += 12
            if (size < 0) break

            when (id) {
                "PROP" -> {
                    val prop = readRange(source, pos, min(size, 65536L).toInt())
                    if (prop.size >= 4 && String(prop, 0, 4, StandardCharsets.US_ASCII) == "SND ") {
                        var c = 4
                        while (c + 12 <= prop.size) {
                            val subId = String(prop, c, 4, StandardCharsets.US_ASCII)
                            val subSize = ByteBuffer.wrap(prop, c + 4, 8).order(ByteOrder.BIG_ENDIAN).long.toInt()
                            c += 12
                            if (subSize < 0 || c + subSize > prop.size) break
                            when (subId) {
                                "FS  " -> if (subSize >= 4) sampleRate = bigEndianInt(prop, c)
                                "CHNL" -> if (subSize >= 2) {
                                    channels = (((prop[c].toInt() and 0xFF) shl 8) or (prop[c + 1].toInt() and 0xFF)).coerceAtLeast(1)
                                }
                            }
                            c += subSize + (subSize and 1)
                        }
                    }
                }
                "DSD " -> {
                    val totalBitsPerCh = (size / channels.coerceAtLeast(1)) * 8L
                    if (sampleRate > 0 && totalBitsPerCh > 0L) {
                        durationMs = (totalBitsPerCh * 1000L) / sampleRate
                    }
                }
                "DIIN" -> {
                    val diin = readRange(source, pos, min(size, 65536L).toInt())
                    var c = 0
                    while (c + 12 <= diin.size) {
                        val subId = String(diin, c, 4, StandardCharsets.US_ASCII)
                        val subSize = ByteBuffer.wrap(diin, c + 4, 8).order(ByteOrder.BIG_ENDIAN).long.toInt()
                        c += 12
                        if (subSize < 4 || c + subSize > diin.size) break
                        val textLen = bigEndianInt(diin, c).coerceIn(0, subSize - 4)
                        val text = String(diin, c + 4, textLen, StandardCharsets.UTF_8).trim('\u0000', ' ')
                        when (subId) {
                            "DITI" -> if (text.isNotEmpty()) title = text
                            "DIAR" -> if (text.isNotEmpty()) artist = text
                        }
                        c += subSize + (subSize and 1)
                    }
                }
                "ID3 " -> {
                    id3Meta = parseId3v2AtOffset(source, pos, extractArtwork)
                }
            }
            pos += size + (size and 1L)
        }

        return id3Meta.copy(
            title = id3Meta.title ?: title,
            artist = id3Meta.artist ?: artist,
            durationMs = if (durationMs > 0L) durationMs else id3Meta.durationMs,
            sampleRateHz = sampleRate,
            bitDepth = 1,
        )
    }

    private fun parseId3v2AtOffset(
        source: RandomAccessByteSource,
        offset: Long,
        extractArtwork: Boolean,
    ): ParsedAudioMetadata {
        val header = readRange(source, offset, 10)
        if (header.size < 10 || String(header, 0, 3, StandardCharsets.US_ASCII) != "ID3") {
            return ParsedAudioMetadata()
        }
        val majorVersion = header[3].toInt() and 0xFF
        if (majorVersion != 3 && majorVersion != 4) return ParsedAudioMetadata()
        val tagSize = syncSafeInt(header, 6)
        val maxRead = min(tagSize, if (extractArtwork) 3 * 1024 * 1024 else 128 * 1024)
        val tagData = readRange(source, offset + 10L, maxRead)

        var title: String? = null
        var artist: String? = null
        var albumArtist: String? = null
        var album: String? = null
        var trackNumber = 0
        var discNumber = 1
        var year = 0
        var genre = ""
        var artwork: ByteArray? = null

        var idx = 0
        while (idx + 10 <= tagData.size) {
            val frameId = String(tagData, idx, 4, StandardCharsets.US_ASCII)
            if (frameId.all { it == '\u0000' }) break
            val frameSize = if (majorVersion == 4) syncSafeInt(tagData, idx + 4) else bigEndianInt(tagData, idx + 4)
            idx += 10
            if (frameSize <= 0 || idx + frameSize > tagData.size) break
            when (frameId) {
                "TIT2" -> title = decodeId3Text(tagData, idx, frameSize)
                "TPE1" -> artist = decodeId3Text(tagData, idx, frameSize)
                "TPE2" -> albumArtist = decodeId3Text(tagData, idx, frameSize)
                "TALB" -> album = decodeId3Text(tagData, idx, frameSize)
                "TRCK" -> trackNumber = parseNumberPrefix(decodeId3Text(tagData, idx, frameSize)) ?: trackNumber
                "TPOS" -> discNumber = parseNumberPrefix(decodeId3Text(tagData, idx, frameSize)) ?: discNumber
                "TDRC", "TYER" -> year = parseYear(decodeId3Text(tagData, idx, frameSize)) ?: year
                "TCON" -> genre = decodeId3Text(tagData, idx, frameSize) ?: genre
                "APIC" -> if (extractArtwork && artwork == null) artwork = extractId3Apic(tagData, idx, frameSize)
            }
            idx += frameSize
        }

        return ParsedAudioMetadata(
            title = title,
            artist = artist,
            albumArtist = albumArtist,
            album = album,
            trackNumber = trackNumber,
            discNumber = discNumber,
            year = year,
            genre = genre,
            embeddedArtwork = artwork,
        )
    }

    // -------------------------------------------------------------------------
    // Fallback & Helpers
    // -------------------------------------------------------------------------
    private fun applyPathFallback(meta: ParsedAudioMetadata, relativePath: String): ParsedAudioMetadata {
        val segments = relativePath.replace('\\', '/').split('/').filter { it.isNotBlank() }
        val fileName = segments.lastOrNull().orEmpty().substringBeforeLast('.')

        val cleanedTrackMatch = Regex("""^(\d{1,3})\s*[-._\s]+\s*(.+)$""").find(fileName)
        val fallbackTrackNo = cleanedTrackMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val fallbackTitle = cleanedTrackMatch?.groupValues?.get(2)?.trim()?.ifEmpty { fileName } ?: fileName

        val fallbackAlbum = if (segments.size >= 2) segments[segments.size - 2] else "Unknown Album"
        val fallbackArtist = if (segments.size >= 3) segments[segments.size - 3] else "Unknown Artist"

        val finalArtist = meta.artist?.takeIf { it.isNotBlank() } ?: fallbackArtist
        val finalAlbumArtist = meta.albumArtist?.takeIf { it.isNotBlank() } ?: finalArtist

        return meta.copy(
            title = meta.title?.takeIf { it.isNotBlank() } ?: fallbackTitle.ifBlank { "Untitled Track" },
            artist = finalArtist,
            albumArtist = finalAlbumArtist,
            album = meta.album?.takeIf { it.isNotBlank() } ?: fallbackAlbum,
            trackNumber = if (meta.trackNumber > 0) meta.trackNumber else fallbackTrackNo,
        )
    }

    private fun syncSafeInt(b: ByteArray, offset: Int): Int =
        ((b[offset].toInt() and 0x7F) shl 21) or
            ((b[offset + 1].toInt() and 0x7F) shl 14) or
            ((b[offset + 2].toInt() and 0x7F) shl 7) or
            (b[offset + 3].toInt() and 0x7F)

    private fun bigEndianInt(b: ByteArray, offset: Int): Int =
        ((b[offset].toInt() and 0xFF) shl 24) or
            ((b[offset + 1].toInt() and 0xFF) shl 16) or
            ((b[offset + 2].toInt() and 0xFF) shl 8) or
            (b[offset + 3].toInt() and 0xFF)

    private fun littleEndianInt(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or
            ((b[offset + 1].toInt() and 0xFF) shl 8) or
            ((b[offset + 2].toInt() and 0xFF) shl 16) or
            ((b[offset + 3].toInt() and 0xFF) shl 24)

    private fun parseNumberPrefix(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        return raw.substringBefore('/').trim().toIntOrNull()
    }

    private fun parseYear(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        return Regex("""\b(19\d{2}|20\d{2})\b""").find(raw)?.groupValues?.get(1)?.toIntOrNull()
    }
}
