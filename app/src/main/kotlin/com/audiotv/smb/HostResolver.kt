package com.audiotv.smb

import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.MulticastSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Resolves hostnames with strict timeouts, using direct RFC 6762 mDNS (224.0.0.251:5353)
 * for `.local` hostnames because Android TV's system DNS proxy can hang on `.local` lookups.
 */
object HostResolver {
    private const val TAG = "AudioTV-SMB"
    private const val MDNS_ADDRESS = "224.0.0.251"
    private const val MDNS_PORT = 5353
    private const val CACHE_TTL_MS = 5 * 60 * 1000L

    private val dnsExecutor = Executors.newCachedThreadPool()
    private val resolvedCache = java.util.concurrent.ConcurrentHashMap<String, Pair<InetAddress, Long>>()

    fun resolveToIpv4(host: String, timeoutMs: Int = 4_000): InetAddress {
        val clean = host.trim()
        // Fast path: already an IPv4 literal
        if (Regex("""^\d{1,3}(\.\d{1,3}){3}$""").matches(clean)) {
            return InetAddress.getByName(clean)
        }

        // Fast path: recently resolved hostname cache (avoids mDNS round-trip on SMB reconnects)
        val cacheKey = clean.lowercase()
        val now = System.currentTimeMillis()
        resolvedCache[cacheKey]?.let { (addr, expiresAt) ->
            if (now < expiresAt) return addr
        }

        // For .local hostnames, query mDNS directly first (fast & avoids Android TV dnsproxyd hangs)
        if (clean.endsWith(".local", ignoreCase = true)) {
            resolveViaMdns(clean, timeoutMs = 2_500)?.let { resolved ->
                Log.i(TAG, "Resolved $clean via mDNS -> ${resolved.hostAddress}")
                resolvedCache[cacheKey] = resolved to (System.currentTimeMillis() + CACHE_TTL_MS)
                return resolved
            }
            Log.w(TAG, "mDNS lookup for $clean timed out, trying system DNS with timeout")
        }

        // Fallback to system DNS with a hard timeout so we never block indefinitely
        val future = dnsExecutor.submit<InetAddress> { InetAddress.getByName(clean) }
        return try {
            future.get(timeoutMs.toLong(), TimeUnit.MILLISECONDS).also { resolved ->
                resolvedCache[cacheKey] = resolved to (System.currentTimeMillis() + CACHE_TTL_MS)
            }
        } catch (t: Throwable) {
            future.cancel(true)
            throw IOException("Could not resolve host '$clean'. Try using its IP address (e.g. 192.168.x.x).", t)
        }
    }

    internal fun resolveViaMdns(hostname: String, timeoutMs: Int = 2_500): InetAddress? {
        val normalizedTarget = hostname.trimEnd('.').lowercase()
        val queryPacket = buildMdnsAQuery(normalizedTarget)
        val group = InetAddress.getByName(MDNS_ADDRESS)

        // Try unicast-response mDNS query on an ephemeral UDP socket (works without multicast lock)
        return runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = 800
                socket.send(DatagramPacket(queryPacket, queryPacket.size, group, MDNS_PORT))

                val deadline = System.currentTimeMillis() + timeoutMs
                val recvBuf = ByteArray(2048)
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(recvBuf, recvBuf.size)
                    try {
                        socket.receive(packet)
                        parseMdnsARecord(recvBuf, packet.length, normalizedTarget)?.let { return@use it }
                    } catch (_: java.net.SocketTimeoutException) {
                        // Re-send once if still before deadline
                        if (System.currentTimeMillis() + 500 < deadline) {
                            socket.send(DatagramPacket(queryPacket, queryPacket.size, group, MDNS_PORT))
                        }
                    }
                }
                null
            }
        }.getOrNull() ?: runCatching {
            // Fallback: MulticastSocket listening on 5353 in case the responder only sends multicast replies
            MulticastSocket(MDNS_PORT).use { socket ->
                socket.reuseAddress = true
                socket.soTimeout = 1_000
                @Suppress("DEPRECATION")
                socket.joinGroup(group)
                socket.send(DatagramPacket(queryPacket, queryPacket.size, group, MDNS_PORT))

                val deadline = System.currentTimeMillis() + timeoutMs
                val recvBuf = ByteArray(2048)
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(recvBuf, recvBuf.size)
                    try {
                        socket.receive(packet)
                        parseMdnsARecord(recvBuf, packet.length, normalizedTarget)?.let { return@use it }
                    } catch (_: java.net.SocketTimeoutException) {
                        // continue until deadline
                    }
                }
                null
            }
        }.getOrNull()
    }

    internal fun buildMdnsAQuery(hostname: String): ByteArray {
        val out = ByteArrayOutputStream()
        // DNS Header: ID=0, Flags=0, QDCOUNT=1, ANCOUNT=0, NSCOUNT=0, ARCOUNT=0
        out.write(byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        hostname.trimEnd('.').split('.').forEach { label ->
            val bytes = label.toByteArray(StandardCharsets.UTF_8)
            out.write(bytes.size and 0xFF)
            out.write(bytes)
        }
        out.write(0) // root terminator
        // QTYPE = A (1)
        out.write(0)
        out.write(1)
        // QCLASS = IN (1) with unicast-response bit (0x8001) so responders reply directly to our socket
        out.write(0x80)
        out.write(0x01)
        return out.toByteArray()
    }

    internal fun parseMdnsARecord(buf: ByteArray, length: Int, targetHostname: String): InetAddress? {
        if (length < 12) return null
        val qdCount = ((buf[4].toInt() and 0xFF) shl 8) or (buf[5].toInt() and 0xFF)
        val anCount = ((buf[6].toInt() and 0xFF) shl 8) or (buf[7].toInt() and 0xFF)
        val arCount = ((buf[10].toInt() and 0xFF) shl 8) or (buf[11].toInt() and 0xFF)
        val totalRecords = anCount + arCount
        if (totalRecords <= 0) return null

        var offset = 12
        // Skip questions
        repeat(qdCount) {
            val (_, nextOffset) = readDnsName(buf, length, offset) ?: return null
            offset = nextOffset + 4 // QTYPE + QCLASS
            if (offset > length) return null
        }

        // Scan answer & additional records for A record matching targetHostname
        repeat(totalRecords) {
            if (offset >= length) return null
            val (name, nextOffset) = readDnsName(buf, length, offset) ?: return null
            offset = nextOffset
            if (offset + 10 > length) return null
            val type = ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)
            val rdLength = ((buf[offset + 8].toInt() and 0xFF) shl 8) or (buf[offset + 9].toInt() and 0xFF)
            offset += 10
            if (offset + rdLength > length) return null

            if (type == 1 && rdLength == 4 && name.equals(targetHostname, ignoreCase = true)) {
                val ipBytes = buf.copyOfRange(offset, offset + 4)
                return InetAddress.getByAddress(ipBytes)
            }
            offset += rdLength
        }
        return null
    }

    private fun readDnsName(buf: ByteArray, length: Int, startOffset: Int): Pair<String, Int>? {
        val labels = mutableListOf<String>()
        var pos = startOffset
        var endPos = -1
        var jumps = 0

        while (pos < length && jumps < 16) {
            val len = buf[pos].toInt() and 0xFF
            if (len == 0) {
                if (endPos == -1) endPos = pos + 1
                break
            }
            if ((len and 0xC0) == 0xC0) {
                if (pos + 1 >= length) return null
                if (endPos == -1) endPos = pos + 2
                pos = ((len and 0x3F) shl 8) or (buf[pos + 1].toInt() and 0xFF)
                jumps++
            } else {
                pos++
                if (pos + len > length) return null
                labels.add(String(buf, pos, len, StandardCharsets.UTF_8))
                pos += len
            }
        }
        if (endPos == -1) return null
        return labels.joinToString(".") to endPos
    }
}
