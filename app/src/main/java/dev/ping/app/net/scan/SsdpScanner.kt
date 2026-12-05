package dev.ping.app.net.scan

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URL

/** UPnP device description gathered via SSDP. */
data class UpnpInfo(
    val ip: String,
    val server: String? = null,
    val location: String? = null,
    val searchTargets: Set<String> = emptySet(),
    val friendlyName: String? = null,
    val manufacturer: String? = null,
    val modelName: String? = null,
    val modelNumber: String? = null,
    val modelDescription: String? = null,
    val deviceType: String? = null,
    val serialNumber: String? = null,
)

/** Finds UPnP devices (routers, smart TVs, media servers, speakers, consoles...) via SSDP M-SEARCH. */
class SsdpScanner(
    private val iface: NetworkInterface?,
    private val localAddress: InetAddress?,
) {
    suspend fun scan(durationMs: Long = 3000): Map<String, UpnpInfo> = withContext(Dispatchers.IO) {
        val responses = HashMap<String, MutableList<Map<String, String>>>()
        runCatching {
            MulticastSocket(InetSocketAddress(localAddress, 0)).use { socket ->
                iface?.let { runCatching { socket.networkInterface = it } }
                socket.timeToLive = 4
                socket.soTimeout = 250
                val group = InetAddress.getByName("239.255.255.250")
                val targets = listOf("ssdp:all", "upnp:rootdevice", "urn:dial-multiscreen-org:service:dial:1")
                fun search() = targets.forEach { st ->
                    val msg = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\nUSER-AGENT: Android UPnP/1.1 Ping/1.0\r\n\r\n"
                    val bytes = msg.toByteArray()
                    runCatching { socket.send(DatagramPacket(bytes, bytes.size, group, 1900)) }
                }
                search()
                val deadline = System.currentTimeMillis() + durationMs
                var resent = false
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    if (!resent && System.currentTimeMillis() > deadline - durationMs / 2) {
                        search(); resent = true
                    }
                    val p = DatagramPacket(buf, buf.size)
                    try {
                        socket.receive(p)
                        val headers = parseHeaders(String(p.data, 0, p.length))
                        responses.getOrPut(p.address.hostAddress ?: continue) { ArrayList() } += headers
                    } catch (_: SocketTimeoutException) {
                    }
                }
            }
        }

        coroutineScope {
            responses.map { (ip, list) ->
                async {
                    val location = list.firstOrNull { it["st"]?.contains("rootdevice") == true }?.get("location")
                        ?: list.firstNotNullOfOrNull { it["location"] }
                    val base = UpnpInfo(
                        ip = ip,
                        server = list.firstNotNullOfOrNull { it["server"] },
                        location = location,
                        searchTargets = list.mapNotNull { it["st"] }.toSet(),
                    )
                    location?.let { describe(base, it) } ?: base
                }
            }.awaitAll().associateBy { it.ip }
        }
    }

    private fun parseHeaders(text: String): Map<String, String> =
        text.split("\r\n", "\n").drop(1).mapNotNull { line ->
            val i = line.indexOf(':')
            if (i <= 0) null else line.substring(0, i).trim().lowercase() to line.substring(i + 1).trim()
        }.toMap()

    private fun describe(base: UpnpInfo, location: String): UpnpInfo = runCatching {
        val conn = (URL(location).openConnection() as HttpURLConnection).apply {
            connectTimeout = 1500
            readTimeout = 1500
            setRequestProperty("User-Agent", "Ping/1.0 UPnP/1.1")
        }
        val xml = conn.inputStream.use { it.readBytes().take(64_000).toByteArray().decodeToString() }
        conn.disconnect()
        // The first <device> block is the root device.
        fun tag(name: String) = Regex("<$name>\\s*([^<]+?)\\s*</$name>", RegexOption.IGNORE_CASE)
            .find(xml)?.groupValues?.get(1)?.let(::xmlUnescape)?.takeIf { it.isNotBlank() }
        base.copy(
            friendlyName = tag("friendlyName"),
            manufacturer = tag("manufacturer"),
            modelName = tag("modelName"),
            modelNumber = tag("modelNumber"),
            modelDescription = tag("modelDescription"),
            deviceType = tag("deviceType"),
            serialNumber = tag("serialNumber"),
        )
    }.getOrDefault(base)

    private fun xmlUnescape(s: String) = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&apos;", "'")
}
