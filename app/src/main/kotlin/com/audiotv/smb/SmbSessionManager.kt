package com.audiotv.smb

import android.util.Log
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File
import com.rapid7.client.dcerpc.mssrvs.ServerService
import com.rapid7.client.dcerpc.transport.SMBTransportFactories
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.EnumSet
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

data class SmbShareInfo(
    val name: String,
    val remark: String = "",
)

/**
 * Random-access reader abstraction over an SMB file (also easily mockable for JVM unit tests).
 */
interface RandomAccessByteSource : Closeable {
    val length: Long
    fun read(fileOffset: Long, buffer: ByteArray, bufferOffset: Int, length: Int): Int
}

class SmbOpenFile(
    private val file: File,
    override val length: Long,
) : RandomAccessByteSource {

    override fun read(fileOffset: Long, buffer: ByteArray, bufferOffset: Int, length: Int): Int {
        if (fileOffset >= this.length || length <= 0) return -1
        return file.read(buffer, fileOffset, bufferOffset, length)
    }

    override fun close() {
        runCatching { file.close() }
    }
}

/**
 * SocketFactory that enforces a strict TCP connect timeout so unreachable hosts
 * fail fast (~8s) instead of hanging for minutes on Android TV.
 */
private class TimeoutSocketFactory(private val connectTimeoutMs: Int = 8_000) : SocketFactory() {
    override fun createSocket(): Socket = Socket()

    override fun createSocket(host: String, port: Int): Socket =
        Socket().apply { connect(InetSocketAddress(host, port), connectTimeoutMs) }

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        Socket().apply {
            bind(InetSocketAddress(localHost, localPort))
            connect(InetSocketAddress(host, port), connectTimeoutMs)
        }

    override fun createSocket(host: InetAddress, port: Int): Socket =
        Socket().apply { connect(InetSocketAddress(host, port), connectTimeoutMs) }

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
        Socket().apply {
            bind(InetSocketAddress(localAddress, localPort))
            connect(InetSocketAddress(address, port), connectTimeoutMs)
        }
}

/**
 * Manages SMBv2/v3 connections using smbj with automatic reconnection when a TV wakes from sleep.
 */
class SmbSessionManager {

    private val lock = Any()
    private val smbConfig: SmbConfig = SmbConfig.builder()
        .withSocketFactory(TimeoutSocketFactory(8_000))
        .withSigningRequired(false)
        .withDfsEnabled(true)
        .withTimeout(15, TimeUnit.SECONDS)
        // 0 = infinite idle socket read timeout so smbj's PacketReader doesn't kill healthy
        // connections while ExoPlayer plays from its 30s-120s RAM buffer. Per-request timeouts
        // are still enforced by withTimeout(15s) and TCP connect by TimeoutSocketFactory(8s).
        .withSoTimeout(0, TimeUnit.SECONDS)
        .withBufferSize(1024 * 1024)
        .build()

    private var activeConfig: SmbShareConfig? = null
    private var client: SMBClient? = null
    private var connection: Connection? = null
    private var session: Session? = null
    private var diskShare: DiskShare? = null

    fun setConfig(config: SmbShareConfig) {
        val sanitized = sanitizeConfig(config)
        synchronized(lock) {
            if (activeConfig != sanitized) {
                disconnectLocked()
                activeConfig = sanitized
            }
        }
    }

    fun disconnect() {
        synchronized(lock) {
            disconnectLocked()
        }
    }

    /**
     * Pre-warms the SMB TCP + authentication session on a background thread so the first
     * track pressed by the user starts streaming immediately without handshake latency.
     */
    fun warmUp() {
        runCatching {
            val cfg = synchronized(lock) { activeConfig } ?: return
            if (!cfg.isConfigured) return
            synchronized(lock) {
                ensureConnectedLocked(cfg)
            }
        }
    }

    private fun disconnectLocked() {
        runCatching { diskShare?.close() }
        runCatching { session?.close() }
        runCatching { connection?.close() }
        runCatching { client?.close() }
        diskShare = null
        session = null
        connection = null
        client = null
    }

    private fun ensureConnectedLocked(config: SmbShareConfig): DiskShare {
        val currentShare = diskShare
        val currentConn = connection
        if (currentShare != null && currentShare.isConnected && currentConn != null && currentConn.isConnected) {
            return currentShare
        }

        disconnectLocked()
        val rawHost = sanitizeHost(config.host)
        val shareName = config.shareName.trim().trim('/', '\\')
        Log.i(TAG, "Resolving SMB host=$rawHost port=${config.port} share=$shareName guest=${config.isGuest}")

        val resolvedAddr = HostResolver.resolveToIpv4(rawHost)
        val connectHost = resolvedAddr.hostAddress ?: rawHost
        Log.i(TAG, "Connecting to SMB $connectHost:${config.port} (from $rawHost) share=$shareName")

        // Use a fresh SMBClient per connection so smbj's internal connectionTable can never
        // return a dead/half-closed socket after a previous auth error or network drop.
        val newClient = SMBClient(smbConfig)
        var newConn: Connection? = null
        var newSess: Session? = null
        try {
            newConn = newClient.connect(connectHost, config.port)
            val auth = if (config.isGuest) {
                AuthenticationContext.guest()
            } else if (config.username.isBlank()) {
                AuthenticationContext.anonymous()
            } else {
                AuthenticationContext(
                    config.username,
                    config.password.toCharArray(),
                    config.domain.ifBlank { null }
                )
            }
            newSess = newConn.authenticate(auth)
            val newShare = newSess.connectShare(shareName) as? DiskShare
                ?: throw IOException("Share '$shareName' is not a disk share")

            Log.i(TAG, "Connected to SMB share '$shareName' on $connectHost (dialect=${newConn.negotiatedProtocol.dialect})")
            client = newClient
            connection = newConn
            session = newSess
            diskShare = newShare
            activeConfig = config
            return newShare
        } catch (t: Throwable) {
            runCatching { newSess?.close() }
            runCatching { newConn?.close() }
            runCatching { newClient.close() }
            throw t
        }
    }

    private fun <T> withShare(configOverride: SmbShareConfig? = null, block: (DiskShare) -> T): T {
        val rawCfg = configOverride ?: synchronized(lock) { activeConfig }
            ?: throw IOException("SMB share is not configured")
        val cfg = sanitizeConfig(rawCfg)

        var lastError: Throwable? = null
        repeat(2) { attempt ->
            try {
                val share = synchronized(lock) {
                    if (attempt > 0) disconnectLocked()
                    ensureConnectedLocked(cfg)
                }
                return block(share)
            } catch (apiEx: SMBApiException) {
                // Normal SMB server error (e.g. file/folder not found, access denied).
                // The SMB connection & DiskShare are still healthy — do NOT close them,
                // otherwise active audio playback on other threads gets killed!
                Log.w(TAG, "SMB API error (keeping session alive): ${apiEx.message}")
                throw IOException(apiEx.message ?: "SMB error", apiEx)
            } catch (t: Throwable) {
                Log.w(TAG, "SMB transport attempt ${attempt + 1} failed: ${t.javaClass.simpleName}: ${t.message}")
                lastError = t
                synchronized(lock) { disconnectLocked() }
            }
        }
        val friendlyMessage = when {
            lastError?.javaClass?.simpleName == "SMB2GuestSigningRequiredException" ->
                "Your SMB server requires message signing and rejects Guest login. Turn off Guest Access in SMB Settings and enter a username & password."
            else -> lastError?.message ?: lastError?.javaClass?.simpleName ?: "SMB operation failed"
        }
        throw IOException(friendlyMessage, lastError)
    }

    fun testConnection(config: SmbShareConfig): Result<Int> = runCatching {
        val sanitized = sanitizeConfig(config)
        withShare(sanitized) { share ->
            val rootPath = normalizeSmbPath(sanitized.basePath)
            share.list(rootPath).count { it.fileName != "." && it.fileName != ".." }
        }
    }

    /**
     * Enumerates available non-hidden disk shares on an SMB server via IPC$ / srvsvc (NetShareEnumAll).
     */
    fun listShares(config: SmbShareConfig): Result<List<SmbShareInfo>> = runCatching {
        val sanitized = sanitizeConfig(config)
        val rawHost = sanitized.host
        if (rawHost.isBlank()) throw IOException("Enter or select a server first.")

        val resolvedAddr = HostResolver.resolveToIpv4(rawHost)
        val connectHost = resolvedAddr.hostAddress ?: rawHost
        Log.i(TAG, "Enumerating SMB shares on $connectHost:${sanitized.port} (guest=${sanitized.isGuest})")

        val tempClient = SMBClient(smbConfig)
        var tempConn: Connection? = null
        var tempSess: Session? = null
        try {
            tempConn = tempClient.connect(connectHost, sanitized.port)
            val auth = if (sanitized.isGuest) {
                AuthenticationContext.guest()
            } else if (sanitized.username.isBlank()) {
                AuthenticationContext.anonymous()
            } else {
                AuthenticationContext(
                    sanitized.username,
                    sanitized.password.toCharArray(),
                    sanitized.domain.ifBlank { null }
                )
            }
            tempSess = tempConn.authenticate(auth)
            val transport = SMBTransportFactories.SRVSVC.getTransport(tempSess)
            val serverService = ServerService(transport)
            val shares = serverService.shares1
                .filter { info ->
                    val name = info.netName.orEmpty()
                    val isDiskShare = (info.type and 0x0FFFFFFF) == 0
                    isDiskShare && name.isNotBlank() && !name.endsWith("$")
                }
                .map { info ->
                    SmbShareInfo(
                        name = info.netName.orEmpty(),
                        remark = info.remark.orEmpty().trim(),
                    )
                }
                .sortedBy { it.name.lowercase() }

            Log.i(TAG, "Found ${shares.size} shares on $connectHost: ${shares.map { it.name }}")
            shares
        } catch (t: Throwable) {
            val friendly = when {
                t.javaClass.simpleName == "SMB2GuestSigningRequiredException" ->
                    "This server requires credentials to list shares. Turn off Guest Access, enter your username & password, then click Browse Shares."
                else -> t.message ?: t.javaClass.simpleName
            }
            throw IOException(friendly, t)
        } finally {
            runCatching { tempSess?.close() }
            runCatching { tempConn?.close() }
            runCatching { tempClient.close() }
        }
    }

    fun listDirectory(relativePath: String, configOverride: SmbShareConfig? = null): List<SmbRemoteFile> {
        val smbPath = normalizeSmbPath(relativePath)
        return withShare(configOverride) { share ->
            share.list(smbPath).mapNotNull { info ->
                val name = info.fileName
                if (name == "." || name == "..") return@mapNotNull null
                val isDir = (info.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
                val childPath = if (smbPath.isEmpty()) name else "$smbPath/$name"
                SmbRemoteFile(
                    relativePath = childPath.replace('\\', '/'),
                    name = name,
                    isDirectory = isDir,
                    sizeBytes = info.endOfFile,
                    lastModifiedMs = info.lastWriteTime.toEpochMillis(),
                )
            }
        }
    }

    fun openReadOnlyFile(relativePath: String, configOverride: SmbShareConfig? = null): SmbOpenFile {
        val smbPath = normalizeSmbPath(relativePath)
        return withShare(configOverride) { share ->
            val file = share.openFile(
                smbPath,
                EnumSet.of(AccessMask.GENERIC_READ),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                null
            )
            val size = file.fileInformation.standardInformation.endOfFile
            SmbOpenFile(file, size)
        }
    }

    fun readSmallFile(relativePath: String, maxBytes: Int = 4 * 1024 * 1024): ByteArray? {
        return runCatching {
            openReadOnlyFile(relativePath).use { openFile ->
                val targetSize = minOf(openFile.length, maxBytes.toLong()).toInt()
                if (targetSize <= 0) return@use ByteArray(0)
                val result = ByteArray(targetSize)
                var offset = 0
                while (offset < targetSize) {
                    val chunk = minOf(65536, targetSize - offset)
                    val read = openFile.read(offset.toLong(), result, offset, chunk)
                    if (read <= 0) break
                    offset += read
                }
                if (offset == targetSize) result else result.copyOf(offset)
            }
        }.getOrNull()
    }

    companion object {
        private const val TAG = "AudioTV-SMB"

        fun sanitizeHost(raw: String): String {
            return raw.trim()
                .removePrefix("smb://")
                .removePrefix("SMB://")
                .trimStart('/', '\\')
                .substringBefore('/')
                .substringBefore('\\')
                .substringBefore(':')
        }

        fun sanitizeConfig(config: SmbShareConfig): SmbShareConfig = config.copy(
            host = sanitizeHost(config.host),
            shareName = config.shareName.trim().trim('/', '\\'),
            basePath = config.basePath.trim().trim('/', '\\'),
            domain = config.domain.trim(),
        )

        fun normalizeSmbPath(path: String): String =
            path.trim('/', '\\').replace('/', '\\')
    }
}
