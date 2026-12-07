package com.example.audio

import java.net.Inet4Address
import java.net.NetworkInterface

data class LocalNetworkEndpoint(
    val interfaceLabel: String,
    val ipAddress: String,
)

object NetworkUtils {
    private val IPV4_REGEX =
        Regex("^((25[0-5]|2[0-4]\\d|[01]?\\d\\d?)\\.){3}(25[0-5]|2[0-4]\\d|[01]?\\d\\d?)$")

    fun isValidIpv4(host: String): Boolean = IPV4_REGEX.matches(host.trim())

    fun getLocalEndpoints(): List<LocalNetworkEndpoint> {
        val results = mutableListOf<LocalNetworkEndpoint>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        val name = iface.name.lowercase()
                        val label =
                            when {
                                name.contains("rndis") || name.contains("usb") -> "USB Tether"
                                name.contains("ap") || name.contains("softap") -> "Hotspot"
                                name.contains("wlan") -> "Wi-Fi"
                                name.contains("eth") -> "Ethernet"
                                else -> "LAN"
                            }
                        results.add(LocalNetworkEndpoint(interfaceLabel = label, ipAddress = ip))
                    }
                }
            }
        }
        return results.sortedBy {
            when (it.interfaceLabel) {
                "Wi-Fi" -> 0
                "USB Tether" -> 1
                "Hotspot" -> 2
                else -> 3
            }
        }
    }

    fun getLocalIpSet(): Set<String> = getLocalEndpoints().map { it.ipAddress }.toSet()
}
