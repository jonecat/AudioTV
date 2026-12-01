package com.audiotv.lyrics

import android.util.LruCache
import com.audiotv.smb.SmbSessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Loads and parses .lrc files from the SMB share with an in-memory LRU cache.
 */
class LyricsRepository(
    private val smbSessionManager: SmbSessionManager,
) {
    private val cache = LruCache<String, ParsedLyrics>(64)

    suspend fun loadLyrics(lrcSmbPath: String?): ParsedLyrics? {
        if (lrcSmbPath.isNullOrBlank()) return null
        cache.get(lrcSmbPath)?.let { return it }

        return withContext(Dispatchers.IO) {
            val bytes = smbSessionManager.readSmallFile(lrcSmbPath, maxBytes = 512 * 1024)
                ?: return@withContext null
            val parsed = LrcParser.parseBytes(bytes)
            if (parsed.lines.isNotEmpty()) {
                cache.put(lrcSmbPath, parsed)
                parsed
            } else {
                null
            }
        }
    }

    fun clearCache() {
        cache.evictAll()
    }
}
