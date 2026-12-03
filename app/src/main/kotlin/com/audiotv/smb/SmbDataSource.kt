package com.audiotv.smb

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException
import kotlin.math.min

/**
 * High-performance Media3 DataSource for streaming audio directly over SMBv2/v3
 * with byte-range seeking and a 256 KB read-ahead buffer.
 */
@OptIn(UnstableApi::class)
class SmbDataSource(
    private val sessionManager: SmbSessionManager,
) : BaseDataSource(/* isNetwork = */ true) {

    private var currentUri: Uri? = null
    private var currentRelativePath: String = ""
    private var openFile: SmbOpenFile? = null
    private var filePosition: Long = 0L
    private var bytesRemaining: Long = 0L
    private var opened: Boolean = false

    // Adaptive read-ahead buffer: starts small (32 KB) for fast header probing & seeks,
    // then ramps up to 256 KB during sequential audio streaming to minimize SMB round-trips.
    private val readBuffer = ByteArray(BUFFER_SIZE)
    private var bufferStartOffset: Long = -1L
    private var bufferValidLength: Int = 0
    private var sequentialRefills: Int = 0

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        currentUri = dataSpec.uri
        val relativePath = SmbShareConfig.relativePathFromUri(dataSpec.uri)
        if (relativePath.isBlank()) {
            throw IOException("Empty SMB path in URI: ${dataSpec.uri}")
        }
        currentRelativePath = relativePath

        val file = sessionManager.openReadOnlyFile(relativePath)
        openFile = file

        if (dataSpec.position > file.length) {
            file.close()
            openFile = null
            throw IOException("Requested position ${dataSpec.position} beyond EOF ${file.length}")
        }

        filePosition = dataSpec.position
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            min(dataSpec.length, file.length - dataSpec.position)
        } else {
            file.length - dataSpec.position
        }

        bufferStartOffset = -1L
        bufferValidLength = 0
        sequentialRefills = 0
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        val file = openFile ?: throw IOException("SMB file not open")
        val maxToRead = min(length.toLong(), bytesRemaining).toInt()

        // Serve from read-ahead buffer if current position is inside buffered window
        if (bufferStartOffset >= 0 &&
            filePosition >= bufferStartOffset &&
            filePosition < bufferStartOffset + bufferValidLength
        ) {
            val offsetInBuf = (filePosition - bufferStartOffset).toInt()
            val available = bufferValidLength - offsetInBuf
            val toCopy = min(maxToRead, available)
            System.arraycopy(readBuffer, offsetInBuf, buffer, offset, toCopy)
            filePosition += toCopy
            bytesRemaining -= toCopy
            bytesTransferred(toCopy)
            return toCopy
        }

        // Adaptive read-ahead size: keep initial probes/seeks lightweight (32 KB) and ramp
        // up to 256 KB once sequential playback streaming is underway.
        val isSequential = bufferStartOffset >= 0 && filePosition == bufferStartOffset + bufferValidLength
        if (isSequential) {
            sequentialRefills = (sequentialRefills + 1).coerceAtMost(4)
        } else {
            sequentialRefills = 0
        }
        val targetChunk = when (sequentialRefills) {
            0 -> INITIAL_READ_SIZE
            1 -> MEDIUM_READ_SIZE
            else -> BUFFER_SIZE
        }
        val desiredSize = maxOf(maxToRead, targetChunk).coerceAtMost(BUFFER_SIZE)

        // Refill read-ahead buffer from SMB share with transparent reopen if share/socket dropped
        val refillSize = min(desiredSize.toLong(), bytesRemaining).toInt()
        val readFromSmb = try {
            file.read(filePosition, readBuffer, 0, refillSize)
        } catch (firstErr: Throwable) {
            // Reopen file transparently on a fresh SMB share handle and retry once
            runCatching { openFile?.close() }
            openFile = null
            try {
                val reopened = sessionManager.openReadOnlyFile(currentRelativePath)
                openFile = reopened
                reopened.read(filePosition, readBuffer, 0, refillSize)
            } catch (retryErr: Throwable) {
                throw IOException("SMB stream read failed: ${retryErr.message ?: firstErr.message}", retryErr)
            }
        }
        if (readFromSmb <= 0) {
            return C.RESULT_END_OF_INPUT
        }

        bufferStartOffset = filePosition
        bufferValidLength = readFromSmb

        val toCopy = min(maxToRead, readFromSmb)
        System.arraycopy(readBuffer, 0, buffer, offset, toCopy)
        filePosition += toCopy
        bytesRemaining -= toCopy
        bytesTransferred(toCopy)
        return toCopy
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        currentUri = null
        bufferStartOffset = -1L
        bufferValidLength = 0
        runCatching { openFile?.close() }
        openFile = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    companion object {
        private const val INITIAL_READ_SIZE = 32 * 1024  // 32 KB for fast header probes & seeks
        private const val MEDIUM_READ_SIZE = 128 * 1024  // 128 KB ramp-up
        private const val BUFFER_SIZE = 512 * 1024       // 512 KB steady-state streaming read-ahead
    }
}

@OptIn(UnstableApi::class)
class SmbDataSourceFactory(
    private val sessionManager: SmbSessionManager,
) : DataSource.Factory {
    override fun createDataSource(): DataSource = SmbDataSource(sessionManager)
}
