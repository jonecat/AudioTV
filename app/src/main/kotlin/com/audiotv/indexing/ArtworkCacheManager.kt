package com.audiotv.indexing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.palette.graphics.Palette
import com.audiotv.data.db.TrackEntity
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.math.max

data class CachedArtworkResult(
    val filePath: String,
    val dominantColor: Int,
    val accentColor: Int,
)

/**
 * Stores downscaled album artwork on local disk (deduplicated per album) with a strict
 * storage budget for Android TV devices, and pre-computes Palette ambient colors once
 * during indexing so the UI renders rich backdrops with zero frame drops.
 */
class ArtworkCacheManager(context: Context) {

    private val artworkDir = File(context.filesDir, "artwork_cache").apply { mkdirs() }

    fun getOrStoreArtwork(albumKey: String, rawImageBytes: ByteArray): CachedArtworkResult? {
        if (rawImageBytes.isEmpty()) return null
        val targetFile = File(artworkDir, "${sha1(albumKey)}.jpg")

        val bitmap = decodeDownscaledBitmap(rawImageBytes, MAX_ARTWORK_PX) ?: return null
        return try {
            if (!targetFile.exists()) {
                FileOutputStream(targetFile).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
                }
            }
            val palette = Palette.from(bitmap).maximumColorCount(16).generate()
            val dominant = palette.getDarkMutedColor(
                palette.getDarkVibrantColor(
                    palette.getDominantColor(TrackEntity.DEFAULT_DOMINANT_COLOR)
                )
            )
            val accent = palette.getVibrantColor(
                palette.getLightVibrantColor(
                    palette.getMutedColor(TrackEntity.DEFAULT_ACCENT_COLOR)
                )
            )
            CachedArtworkResult(
                filePath = targetFile.absolutePath,
                dominantColor = dominant,
                accentColor = accent,
            )
        } catch (_: Throwable) {
            null
        } finally {
            bitmap.recycle()
        }
    }

    fun getExistingArtwork(albumKey: String): File? {
        val file = File(artworkDir, "${sha1(albumKey)}.jpg")
        return file.takeIf { it.exists() && it.length() > 0 }
    }

    fun enforceDiskBudget(maxBytes: Long = MAX_CACHE_BYTES) {
        val files = artworkDir.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        files.sortedBy { it.lastModified() }.forEach { file ->
            if (total <= maxBytes) return@forEach
            val len = file.length()
            if (file.delete()) total -= len
        }
    }

    fun clearAll() {
        artworkDir.listFiles()?.forEach { it.delete() }
    }

    private fun decodeDownscaledBitmap(bytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) return null

        var sampleSize = 1
        while (max(width / sampleSize, height / sampleSize) > maxDim * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
        val largest = max(decoded.width, decoded.height)
        if (largest <= maxDim) return decoded

        val scale = maxDim.toFloat() / largest.toFloat()
        val scaledW = (decoded.width * scale).toInt().coerceAtLeast(1)
        val scaledH = (decoded.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(decoded, scaledW, scaledH, true)
        if (scaled != decoded) decoded.recycle()
        return scaled
    }

    private fun sha1(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MAX_ARTWORK_PX = 800
        private const val MAX_CACHE_BYTES = 250L * 1024 * 1024 // 250 MB cap for TV storage safety
    }
}
