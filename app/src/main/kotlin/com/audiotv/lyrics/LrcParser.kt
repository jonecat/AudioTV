package com.audiotv.lyrics

import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

data class LyricLine(
    val timestampMs: Long,
    val text: String,
)

data class ParsedLyrics(
    val lines: List<LyricLine>,
    val isSynced: Boolean,
) {
    /**
     * Binary search for the active lyric line index at [positionMs].
     * Returns -1 if playback is before the first timestamped line or lyrics are empty.
     */
    fun findActiveLineIndex(positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        if (!isSynced) return 0
        if (positionMs < lines.first().timestampMs) return -1

        var low = 0
        var high = lines.lastIndex
        var result = 0
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timestampMs <= positionMs) {
                result = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return result
    }
}

/**
 * Parses standard synced LRC, multi-timestamp LRC, enhanced word-timed LRC,
 * [offset:ms] tags, and plain unsynced lyrics with automatic BOM/charset detection.
 */
object LrcParser {

    private val TIMESTAMP_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val OFFSET_REGEX = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
    private val ENHANCED_WORD_TAG_REGEX = Regex("""<\d{1,3}:\d{2}(?:[.:]\d{1,3})?>""")
    private val METADATA_TAG_REGEX = Regex("""^\[(ar|ti|al|au|by|re|ve|length|offset):.*]$""", RegexOption.IGNORE_CASE)

    fun parseBytes(bytes: ByteArray): ParsedLyrics {
        if (bytes.isEmpty()) return ParsedLyrics(emptyList(), isSynced = false)
        val text = decodeText(bytes)
        return parse(text)
    }

    fun parse(rawText: String): ParsedLyrics {
        if (rawText.isBlank()) return ParsedLyrics(emptyList(), isSynced = false)

        var offsetMs = 0L
        val syncedLines = mutableListOf<LyricLine>()
        val plainLines = mutableListOf<String>()

        rawText.lineSequence().forEach { rawLine ->
            val line = rawLine.trim().removePrefix("\uFEFF")
            if (line.isEmpty()) return@forEach

            OFFSET_REGEX.find(line)?.let { match ->
                offsetMs = match.groupValues[1].toLongOrNull() ?: 0L
                return@forEach
            }

            val timestamps = TIMESTAMP_REGEX.findAll(line).toList()
            if (timestamps.isNotEmpty()) {
                val cleanedText = line
                    .replace(TIMESTAMP_REGEX, "")
                    .replace(ENHANCED_WORD_TAG_REGEX, "")
                    .trim()

                timestamps.forEach { match ->
                    val minutes = match.groupValues[1].toLongOrNull() ?: 0L
                    val seconds = match.groupValues[2].toLongOrNull() ?: 0L
                    val fracStr = match.groupValues[3]
                    val millis = when (fracStr.length) {
                        0 -> 0L
                        1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                        2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                        else -> fracStr.take(3).toLongOrNull() ?: 0L
                    }
                    val totalMs = (minutes * 60_000L + seconds * 1_000L + millis - offsetMs).coerceAtLeast(0L)
                    syncedLines.add(LyricLine(timestampMs = totalMs, text = cleanedText))
                }
            } else if (!METADATA_TAG_REGEX.matches(line)) {
                plainLines.add(line)
            }
        }

        if (syncedLines.isNotEmpty()) {
            val sorted = syncedLines.sortedBy { it.timestampMs }
            return ParsedLyrics(lines = sorted, isSynced = true)
        }

        return ParsedLyrics(
            lines = plainLines.mapIndexed { idx, text -> LyricLine(idx.toLong(), text) },
            isSynced = false
        )
    }

    private fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
        }
        if (bytes.size >= 2) {
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
            }
            if (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
            }
        }
        val utf8 = String(bytes, StandardCharsets.UTF_8)
        return if (utf8.contains('\uFFFD')) {
            String(bytes, Charset.forName("ISO-8859-1"))
        } else {
            utf8
        }
    }
}
