package dev.ping.app.net

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface

/** Snapshot of the current Wi-Fi connection, everything the "nerd stats" screen shows. */
data class WifiSnapshot(
    val connected: Boolean,
    val ssid: String?,
    val bssid: String?,
    val rssi: Int?,
    val linkSpeedMbps: Int?,
    val txLinkSpeedMbps: Int?,
    val rxLinkSpeedMbps: Int?,
    val frequencyMhz: Int?,
    val wifiStandard: String?,
    val security: String?,
    val ipv4: String?,
    val prefixLength: Int?,
    val ipv6: List<String>,
    val gateway: String?,
    val dnsServers: List<String>,
    val domain: String?,
    val interfaceName: String?,
    val mtu: Int?,
    val privateDns: String?,
    val dhcpServer: String?,
    val dhcpLeaseSeconds: Int?,
    val isMetered: Boolean,
    val isValidated: Boolean,
    val vpnActive: Boolean,
    val downstreamKbps: Int?,
    val upstreamKbps: Int?,
    val localMac: String?,
) {
    val channel: Int? get() = frequencyMhz?.let { WifiMath.channel(it) }
    val band: String? get() = frequencyMhz?.let { WifiMath.band(it) }
    val signalPercent: Int? get() = rssi?.let { WifiMath.signalPercent(it) }
    val subnet: Subnet? get() = if (ipv4 != null && prefixLength != null) Subnet.of(ipv4, prefixLength) else null

    /** Stable id for a network: gateway + CIDR. */
    val networkId: String? get() = subnet?.let { "${gateway ?: "?"}@${it.cidr}" }

    companion object {
        val Disconnected = WifiSnapshot(
            false, null, null, null, null, null, null, null, null, null, null, null, emptyList(), null,
            emptyList(), null, null, null, null, null, null, false, false, false, null, null, null,
        )
    }
}

object WifiMath {
    fun channel(freq: Int): Int? = when (freq) {
        2484 -> 14
        in 2412..2472 -> (freq - 2407) / 5
        in 5160..5885 -> (freq - 5000) / 5
        in 5955..7115 -> (freq - 5950) / 5
        else -> null
    }

    fun band(freq: Int): String = when {
        freq < 3000 -> "2.4 GHz"
        freq < 5925 -> "5 GHz"
        freq < 7200 -> "6 GHz"
        else -> "60 GHz"
    }

    fun signalPercent(rssi: Int): Int = ((rssi + 100) * 100 / 50).coerceIn(0, 100)

    fun signalLabel(rssi: Int): String = when {
        rssi >= -55 -> "Excellent"
        rssi >= -67 -> "Good"
        rssi >= -75 -> "Fair"
        rssi >= -85 -> "Weak"
        else -> "Very weak"
    }
}

/** IPv4 subnet math. */
data class Subnet(val network: Int, val prefix: Int) {
    val mask: Int get() = if (prefix == 0) 0 else (-1 shl (32 - prefix))
    val broadcast: Int get() = network or mask.inv()
    val cidr: String get() = "${intToIp(network)}/$prefix"
    val netmask: String get() = intToIp(mask)
    val broadcastAddress: String get() = intToIp(broadcast)
    val hostCount: Long get() = if (prefix >= 31) 0 else (1L shl (32 - prefix)) - 2

    /** Hosts to scan. Large subnets are clamped to the /22 around [center] (1022 hosts). */
    fun scanRange(center: String): List<String> {
        val effective = if (prefix < 22) Subnet(ipToInt(center) and (-1 shl 10), 22) else this
        if (effective.prefix >= 31) return emptyList()
        val first = effective.network + 1
        val last = effective.broadcast - 1
        return (first..last).map { intToIp(it) }
    }

    /** False for anything that is not a well-formed IPv4 address (names announced by devices are untrusted). */
    fun contains(ip: String): Boolean = dev.ping.app.net.scan.Untrusted.isIpv4(ip) && (ipToInt(ip) and mask) == network

    companion object {
        fun of(ip: String, prefix: Int): Subnet {
            val p = prefix.coerceIn(0, 32)
            val m = if (p == 0) 0 else (-1 shl (32 - p))
            return Subnet(ipToInt(ip) and m, p)
        }

        fun ipToInt(ip: String): Int {
            val parts = ip.split('.')
            require(parts.size == 4) { "Not an IPv4 address: $ip" }
            return parts.fold(0) { acc, s -> (acc shl 8) or (s.toInt() and 0xFF) }
        }

        fun intToIp(v: Int): String =
            "${(v ushr 24) and 0xFF}.${(v ushr 16) and 0xFF}.${(v ushr 8) and 0xFF}.${v and 0xFF}"
    }
}

class NetworkInfoProvider(private val context: Context) {

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

    /** The Wi-Fi network, even if another network (cellular, VPN) is the default. */
    fun wifiNetwork(): Network? {
        val active = connectivity.activeNetwork
        if (active != null && connectivity.getNetworkCapabilities(active)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
            return active
        }
        @Suppress("DEPRECATION")
        return connectivity.allNetworks.firstOrNull {
            connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        } ?: active?.takeIf {
            connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        }
    }

    @SuppressLint("MissingPermission", "HardwareIds")
    fun snapshot(): WifiSnapshot {
        val network = wifiNetwork() ?: return WifiSnapshot.Disconnected
        val caps = connectivity.getNetworkCapabilities(network)
        val link: LinkProperties = connectivity.getLinkProperties(network) ?: return WifiSnapshot.Disconnected

        val v4 = link.linkAddresses.firstOrNull { it.address is Inet4Address }
        val v6 = link.linkAddresses.filter { it.address is Inet6Address }.mapNotNull { it.address.hostAddress?.substringBefore('%') }
        val gateway = link.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
        val info: WifiInfo? = wifiInfo(caps)

        val ssid = info?.ssid?.trim('"')?.takeUnless { it.isBlank() || it == WifiManager.UNKNOWN_SSID.trim('<', '>') || it == "<unknown ssid>" }
        val bssid = info?.bssid?.takeUnless { it == "02:00:00:00:00:00" }

        @Suppress("DEPRECATION")
        val dhcp = runCatching { wifi.dhcpInfo }.getOrNull()

        val vpn = connectivity.activeNetwork?.let { connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) } == true

        return WifiSnapshot(
            connected = true,
            ssid = ssid,
            bssid = bssid,
            rssi = info?.rssi?.takeIf { it in -127..0 },
            linkSpeedMbps = info?.linkSpeed?.takeIf { it > 0 },
            txLinkSpeedMbps = if (Build.VERSION.SDK_INT >= 29) info?.txLinkSpeedMbps?.takeIf { it > 0 } else null,
            rxLinkSpeedMbps = if (Build.VERSION.SDK_INT >= 29) info?.rxLinkSpeedMbps?.takeIf { it > 0 } else null,
            frequencyMhz = info?.frequency?.takeIf { it > 0 },
            wifiStandard = if (Build.VERSION.SDK_INT >= 30) info?.let { standardName(it.wifiStandard) } else null,
            security = if (Build.VERSION.SDK_INT >= 31) info?.let { securityName(it.currentSecurityType) } else null,
            ipv4 = v4?.address?.hostAddress,
            prefixLength = v4?.prefixLength,
            ipv6 = v6,
            gateway = gateway,
            dnsServers = link.dnsServers.mapNotNull { it.hostAddress?.substringBefore('%') },
            domain = link.domains,
            interfaceName = link.interfaceName,
            mtu = if (Build.VERSION.SDK_INT >= 29) link.mtu.takeIf { it > 0 } else null,
            privateDns = if (Build.VERSION.SDK_INT >= 28) {
                when {
                    link.privateDnsServerName != null -> link.privateDnsServerName
                    link.isPrivateDnsActive -> "Automatic"
                    else -> "Off"
                }
            } else null,
            dhcpServer = dhcp?.serverAddress?.takeIf { it != 0 }?.let { littleEndianIp(it) },
            dhcpLeaseSeconds = dhcp?.leaseDuration?.takeIf { it > 0 },
            isMetered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false,
            isValidated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
            vpnActive = vpn,
            downstreamKbps = caps?.linkDownstreamBandwidthKbps,
            upstreamKbps = caps?.linkUpstreamBandwidthKbps,
            localMac = link.interfaceName?.let { localMac(it) },
        )
    }

    @Suppress("DEPRECATION")
    private fun wifiInfo(caps: NetworkCapabilities?): WifiInfo? {
        if (Build.VERSION.SDK_INT >= 29) {
            (caps?.transportInfo as? WifiInfo)?.let { fromCaps ->
                // transportInfo hides SSID/BSSID unless requested with location; fall back to the legacy API for those.
                val legacy = runCatching { wifi.connectionInfo }.getOrNull()
                return if (fromCaps.ssid == WifiManager.UNKNOWN_SSID && legacy != null) legacy else fromCaps
            }
        }
        return runCatching { wifi.connectionInfo }.getOrNull()
    }

    /** Local interface used to send multicast on the Wi-Fi network. */
    fun wifiInterface(): NetworkInterface? {
        val name = wifiNetwork()?.let { connectivity.getLinkProperties(it)?.interfaceName } ?: return null
        return runCatching { NetworkInterface.getByName(name) }.getOrNull()
    }

    fun wifiLocalAddress(): InetAddress? = wifiNetwork()?.let { net ->
        connectivity.getLinkProperties(net)?.linkAddresses?.firstOrNull { it.address is Inet4Address }?.address
    }

    fun createMulticastLock(): WifiManager.MulticastLock =
        wifi.createMulticastLock("ping-discovery").apply { setReferenceCounted(false) }

    private fun localMac(iface: String): String? = runCatching {
        NetworkInterface.getByName(iface)?.hardwareAddress?.joinToString(":") { "%02x".format(it) }
    }.getOrNull()?.takeUnless { it == "02:00:00:00:00:00" }

    private fun littleEndianIp(v: Int) = "${v and 0xFF}.${(v shr 8) and 0xFF}.${(v shr 16) and 0xFF}.${(v shr 24) and 0xFF}"

    private fun standardName(std: Int): String? = when (std) {
        1 -> "Legacy (802.11a/b/g)"
        4 -> "Wi-Fi 4 (802.11n)"
        5 -> "Wi-Fi 5 (802.11ac)"
        6 -> "Wi-Fi 6 (802.11ax)"
        7 -> "WiGig (802.11ad)"
        8 -> "Wi-Fi 7 (802.11be)"
        else -> null
    }

    private fun securityName(type: Int): String? = when (type) {
        0 -> "Open"
        1 -> "WEP"
        2 -> "WPA/WPA2-Personal"
        3 -> "WPA2/WPA3-Enterprise"
        4 -> "WPA3-Personal (SAE)"
        5 -> "WPA3-Enterprise 192-bit"
        6 -> "Enhanced Open (OWE)"
        7 -> "WAPI-PSK"
        8 -> "WAPI-CERT"
        9 -> "WPA3-Enterprise"
        11 -> "Passpoint R1/R2"
        12 -> "Passpoint R3"
        else -> null
    }
}
