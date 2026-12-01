package com.audiotv.smb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

data class DiscoveredSmbServer(
    val name: String,
    val host: String,
    val port: Int,
    val source: String = "mDNS",
)

/**
 * Discovers SMB servers on the local network using two complementary methods:
 * 1. Continuous mDNS/Bonjour (_smb._tcp.) discovery (macOS, Linux/Avahi, Synology, TrueNAS)
 * 2. Fast parallel TCP port-445 sweep across the local /24 subnet (Windows PCs & non-mDNS NAS)
 */
class LanServerDiscovery(private val context: Context) {

    fun discoverServers(): Flow<List<DiscoveredSmbServer>> = callbackFlow {
        val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
        if (nsdManager == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }

        val discovered = LinkedHashMap<String, DiscoveredSmbServer>()

        val discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                trySend(discovered.values.toList())
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                nsdManager.resolveService(
                    serviceInfo,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            @Suppress("DEPRECATION")
                            val hostAddr = info.host?.hostAddress ?: return
                            val server = DiscoveredSmbServer(
                                name = info.serviceName,
                                host = hostAddr,
                                port = info.port.takeIf { it > 0 } ?: 445,
                                source = "mDNS",
                            )
                            synchronized(discovered) {
                                discovered[hostAddr] = server
                                trySend(discovered.values.toList())
                            }
                        }
                    }
                )
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                synchronized(discovered) {
                    discovered.entries.removeIf { it.value.name == serviceInfo.serviceName }
                    trySend(discovered.values.toList())
                }
            }
        }

        runCatching {
            nsdManager.discoverServices("_smb._tcp.", NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        }

        awaitClose {
            runCatching { nsdManager.stopServiceDiscovery(discoveryListener) }
        }
    }

    /**
     * Scans the active local IPv4 /24 subnet for hosts listening on SMB port 445.
     * Typically completes in ~1–2 seconds using bounded concurrency.
     */
    suspend fun scanLocalSubnet(port: Int = 445, timeoutMs: Int = 320): List<DiscoveredSmbServer> =
        withContext(Dispatchers.IO) {
            val localIp = findLocalIpv4Address() ?: return@withContext emptyList()
            val prefix = localIp.substringBeforeLast('.', "")
            if (prefix.isEmpty()) return@withContext emptyList()

            Log.i(TAG, "Scanning LAN subnet $prefix.1-254 for SMB port $port (self=$localIp)")
            val semaphore = Semaphore(48)

            val found = coroutineScope {
                (1..254).map { lastOctet ->
                    val candidateIp = "$prefix.$lastOctet"
                    async {
                        if (candidateIp == localIp) return@async null
                        semaphore.withPermit {
                            if (!isPortOpen(candidateIp, port, timeoutMs)) return@withPermit null
                            val resolvedName = runCatching {
                                val hostName = InetAddress.getByName(candidateIp).canonicalHostName
                                if (hostName.isNotBlank() && hostName != candidateIp) {
                                    hostName.removeSuffix(".local").removeSuffix(".lan")
                                } else {
                                    "SMB Server ($candidateIp)"
                                }
                            }.getOrDefault("SMB Server ($candidateIp)")

                            DiscoveredSmbServer(
                                name = resolvedName,
                                host = candidateIp,
                                port = port,
                                source = "LAN",
                            )
                        }
                    }
                }.awaitAll().filterNotNull()
            }

            Log.i(TAG, "LAN SMB scan found ${found.size} servers: ${found.map { it.host }}")
            found
        }

    private fun isPortOpen(ip: String, port: Int, timeoutMs: Int): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs)
                true
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun findLocalIpv4Address(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            interfaces
                .filter { it.isUp && !it.isLoopback && !it.isVirtual }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { addr ->
                    val ip = addr.hostAddress.orEmpty()
                    ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")
                }
                ?.hostAddress
        }.getOrNull()
    }

    companion object {
        private const val TAG = "AudioTV-SMB"
    }
}
