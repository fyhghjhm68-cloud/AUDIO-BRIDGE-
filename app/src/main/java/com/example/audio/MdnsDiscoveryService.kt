package com.example.audio

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Real-time mDNS (Android NsdManager / Bonjour) + LAN UDP broadcast discovery service.
 * Discovers AudioBridge Desktop Host instances and peer Mobile Bridges on the local
 * network (Wi-Fi, Mobile Hotspot, USB Tethering) and updates [detectedDevices] live.
 */
class MdnsDiscoveryService(context: Context) {
    companion object {
        private const val TAG = "MdnsDiscoveryService"
        private const val STALE_DEVICE_TTL_MS = 20_000L
    }

    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _detectedDevices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val detectedDevices: StateFlow<List<DiscoveredDevice>> = _detectedDevices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _isAdvertising = MutableStateFlow(false)
    val isAdvertising: StateFlow<Boolean> = _isAdvertising.asStateFlow()

    private var multicastLock: WifiManager.MulticastLock? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var registrationListener: NsdManager.RegistrationListener? = null

    private val resolveQueue = ConcurrentLinkedQueue<NsdServiceInfo>()
    private val isResolving = AtomicBoolean(false)

    private var udpListenerJob: Job? = null
    private var udpAnnounceJob: Job? = null
    private var pruneJob: Job? = null
    private var udpSocket: DatagramSocket? = null

    private val deviceMap = LinkedHashMap<String, DiscoveredDevice>()
    private val deviceLock = Any()

    fun startDiscovery() {
        if (_isScanning.value) return
        _isScanning.value = true
        acquireMulticastLock()
        startNsdDiscovery()
        startUdpDiscoveryListener()
        startPruneLoop()
        sendUdpProbe()
    }

    fun refreshDiscovery() {
        stopNsdDiscovery()
        startNsdDiscovery()
        sendUdpProbe()
    }

    fun stopDiscovery() {
        _isScanning.value = false
        stopNsdDiscovery()
        udpListenerJob?.cancel()
        udpListenerJob = null
        pruneJob?.cancel()
        pruneJob = null
        runCatching { udpSocket?.close() }
        udpSocket = null
        releaseMulticastLock()
    }

    fun startAdvertising(
        serviceName: String = "AudioBridge-${Build.MODEL.take(16)}",
        port: Int = AudioProtocol.DEFAULT_STREAM_PORT,
        role: DeviceRole = DeviceRole.MOBILE_BRIDGE,
    ) {
        if (_isAdvertising.value) return
        _isAdvertising.value = true
        registerNsdService(serviceName, port, role)
        startUdpBeaconAnnouncer(serviceName, port, role)
    }

    fun stopAdvertising() {
        _isAdvertising.value = false
        udpAnnounceJob?.cancel()
        udpAnnounceJob = null
        val regListener = registrationListener
        registrationListener = null
        if (regListener != null) {
            runCatching { nsdManager?.unregisterService(regListener) }
        }
    }

    private fun startNsdDiscovery() {
        val manager = nsdManager ?: return
        val listener =
            object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {
                    Log.d(TAG, "mDNS discovery started for $regType")
                }

                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (!serviceInfo.serviceType.contains("_audiobridge")) return
                    resolveQueue.offer(serviceInfo)
                    drainResolveQueue()
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                    removeDeviceByName(serviceInfo.serviceName)
                }

                override fun onDiscoveryStopped(serviceType: String) {
                    Log.d(TAG, "mDNS discovery stopped")
                }

                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    Log.w(TAG, "NSD startDiscoveryFailed: $errorCode")
                    runCatching { manager.stopServiceDiscovery(this) }
                }

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                    runCatching { manager.stopServiceDiscovery(this) }
                }
            }
        discoveryListener = listener
        runCatching {
            manager.discoverServices(
                AudioProtocol.MDNS_SERVICE_TYPE,
                NsdManager.PROTOCOL_DNS_SD,
                listener,
            )
        }.onFailure {
            Log.w(TAG, "Unable to start NSD discovery: ${it.message}")
        }
    }

    private fun stopNsdDiscovery() {
        val listener = discoveryListener
        discoveryListener = null
        resolveQueue.clear()
        isResolving.set(false)
        if (listener != null) {
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
    }

    @Suppress("DEPRECATION")
    private fun drainResolveQueue() {
        if (!isResolving.compareAndSet(false, true)) return
        val next = resolveQueue.poll()
        if (next == null) {
            isResolving.set(false)
            return
        }
        val manager = nsdManager
        if (manager == null) {
            isResolving.set(false)
            return
        }

        runCatching {
            manager.resolveService(
                next,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        isResolving.set(false)
                        drainResolveQueue()
                    }

                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        val hostAddress = resolved.host?.hostAddress
                        val port = resolved.port
                        if (!hostAddress.isNullOrBlank() && port > 0) {
                            val localIps = NetworkUtils.getLocalIpSet()
                            if (!localIps.contains(hostAddress)) {
                                val roleAttr =
                                    resolved.attributes["role"]?.decodeToString()?.uppercase()
                                val role =
                                    if (roleAttr == "MOBILE_BRIDGE") {
                                        DeviceRole.MOBILE_BRIDGE
                                    } else {
                                        DeviceRole.DESKTOP_HOST
                                    }
                                upsertDevice(
                                    DiscoveredDevice(
                                        id = "$hostAddress:$port",
                                        name = resolved.serviceName,
                                        hostAddress = hostAddress,
                                        port = port,
                                        role = role,
                                        discoverySource = DiscoverySource.MDNS_NSD,
                                        lastSeenEpochMs = System.currentTimeMillis(),
                                    )
                                )
                            }
                        }
                        isResolving.set(false)
                        drainResolveQueue()
                    }
                },
            )
        }.onFailure {
            isResolving.set(false)
            drainResolveQueue()
        }
    }

    private fun registerNsdService(
        serviceName: String,
        port: Int,
        role: DeviceRole,
    ) {
        val manager = nsdManager ?: return
        val info =
            NsdServiceInfo().apply {
                this.serviceName = serviceName
                this.serviceType = AudioProtocol.MDNS_SERVICE_TYPE
                this.port = port
                setAttribute("role", role.name)
                setAttribute("proto", "pcm48k")
            }
        val listener =
            object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(nsdServiceInfo: NsdServiceInfo) {
                    Log.d(TAG, "Registered mDNS service: ${nsdServiceInfo.serviceName}")
                }

                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    Log.w(TAG, "mDNS registration failed: $errorCode")
                }

                override fun onServiceUnregistered(arg0: NsdServiceInfo) {}

                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            }
        registrationListener = listener
        runCatching {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    private fun startUdpDiscoveryListener() {
        udpListenerJob?.cancel()
        udpListenerJob =
            scope.launch {
                val socket =
                    runCatching {
                        DatagramSocket(null).apply {
                            reuseAddress = true
                            broadcast = true
                            soTimeout = 1500
                            bind(InetSocketAddress(AudioProtocol.DISCOVERY_UDP_PORT))
                        }
                    }.getOrNull() ?: return@launch
                udpSocket = socket

                val buffer = ByteArray(1024)
                while (isActive && _isScanning.value) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        socket.receive(packet)
                        val senderIp = packet.address?.hostAddress ?: continue
                        if (NetworkUtils.getLocalIpSet().contains(senderIp)) continue

                        val payload = String(packet.data, 0, packet.length, Charsets.UTF_8)
                        val json = JSONObject(payload)
                        if (json.optString("service") != "AudioBridge") continue

                        if (json.optString("type") == "PROBE" && _isAdvertising.value) {
                            // Reply directly if this phone is advertising as a Bridge
                            sendUdpAnnouncementTo(senderIp)
                            continue
                        }

                        val name = json.optString("name", "AudioBridge Host")
                        val port = json.optInt("port", AudioProtocol.DEFAULT_STREAM_PORT)
                        val roleStr = json.optString("role", DeviceRole.DESKTOP_HOST.name)
                        val role =
                            runCatching { DeviceRole.valueOf(roleStr) }
                                .getOrDefault(DeviceRole.DESKTOP_HOST)

                        upsertDevice(
                            DiscoveredDevice(
                                id = "$senderIp:$port",
                                name = name,
                                hostAddress = senderIp,
                                port = port,
                                role = role,
                                discoverySource = DiscoverySource.UDP_BROADCAST,
                                lastSeenEpochMs = System.currentTimeMillis(),
                            )
                        )
                    } catch (_: Exception) {
                        // Socket timeout or malformed packet: continue loop
                    }
                }
            }
    }

    private fun startUdpBeaconAnnouncer(
        serviceName: String,
        port: Int,
        role: DeviceRole,
    ) {
        udpAnnounceJob?.cancel()
        udpAnnounceJob =
            scope.launch {
                val payload =
                    JSONObject()
                        .put("service", "AudioBridge")
                        .put("type", "ANNOUNCE")
                        .put("name", serviceName)
                        .put("role", role.name)
                        .put("port", port)
                        .toString()
                        .toByteArray(Charsets.UTF_8)
                while (isActive && _isAdvertising.value) {
                    runCatching {
                        DatagramSocket().use { sock ->
                            sock.broadcast = true
                            val packet =
                                DatagramPacket(
                                    payload,
                                    payload.size,
                                    InetAddress.getByName("255.255.255.255"),
                                    AudioProtocol.DISCOVERY_UDP_PORT,
                                )
                            sock.send(packet)
                        }
                    }
                    delay(3_000L)
                }
            }
    }

    private fun sendUdpAnnouncementTo(targetIp: String) {
        scope.launch {
            runCatching {
                val payload =
                    JSONObject()
                        .put("service", "AudioBridge")
                        .put("type", "ANNOUNCE")
                        .put("name", "AudioBridge-${Build.MODEL.take(16)}")
                        .put("role", DeviceRole.MOBILE_BRIDGE.name)
                        .put("port", AudioProtocol.DEFAULT_STREAM_PORT)
                        .toString()
                        .toByteArray(Charsets.UTF_8)
                DatagramSocket().use { sock ->
                    val packet =
                        DatagramPacket(
                            payload,
                            payload.size,
                            InetAddress.getByName(targetIp),
                            AudioProtocol.DISCOVERY_UDP_PORT,
                        )
                    sock.send(packet)
                }
            }
        }
    }

    private fun sendUdpProbe() {
        scope.launch {
            runCatching {
                val payload =
                    JSONObject()
                        .put("service", "AudioBridge")
                        .put("type", "PROBE")
                        .toString()
                        .toByteArray(Charsets.UTF_8)
                DatagramSocket().use { sock ->
                    sock.broadcast = true
                    val packet =
                        DatagramPacket(
                            payload,
                            payload.size,
                            InetAddress.getByName("255.255.255.255"),
                            AudioProtocol.DISCOVERY_UDP_PORT,
                        )
                    sock.send(packet)
                }
            }
        }
    }

    private fun startPruneLoop() {
        pruneJob?.cancel()
        pruneJob =
            scope.launch {
                while (isActive && _isScanning.value) {
                    delay(5_000L)
                    val now = System.currentTimeMillis()
                    synchronized(deviceLock) {
                        val iter = deviceMap.entries.iterator()
                        var changed = false
                        while (iter.hasNext()) {
                            val entry = iter.next()
                            if (now - entry.value.lastSeenEpochMs > STALE_DEVICE_TTL_MS &&
                                entry.value.discoverySource == DiscoverySource.UDP_BROADCAST
                            ) {
                                iter.remove()
                                changed = true
                            }
                        }
                        if (changed) {
                            _detectedDevices.update { deviceMap.values.sortedByDescending { it.lastSeenEpochMs } }
                        }
                    }
                }
            }
    }

    private fun upsertDevice(device: DiscoveredDevice) {
        synchronized(deviceLock) {
            deviceMap[device.id] = device
            _detectedDevices.value = deviceMap.values.sortedByDescending { it.lastSeenEpochMs }
        }
    }

    private fun removeDeviceByName(name: String) {
        synchronized(deviceLock) {
            val keys = deviceMap.filterValues { it.name == name }.keys.toList()
            if (keys.isNotEmpty()) {
                keys.forEach { deviceMap.remove(it) }
                _detectedDevices.value = deviceMap.values.sortedByDescending { it.lastSeenEpochMs }
            }
        }
    }

    private fun acquireMulticastLock() {
        runCatching {
            if (multicastLock == null) {
                multicastLock =
                    wifiManager?.createMulticastLock("AudioBridgeMdnsLock")?.apply {
                        setReferenceCounted(false)
                    }
            }
            multicastLock?.acquire()
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        }
    }
}
