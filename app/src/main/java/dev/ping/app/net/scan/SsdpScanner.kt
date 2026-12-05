package dev.ping.app.net.scan

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URI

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
                        val source = p.address.hostAddress?.takeIf(Untrusted::isIpv4) ?: continue
                        // Anyone on the LAN can flood us with fake replies: keep the bookkeeping bounded.
                        val list = responses[source] ?: if (responses.size < MAX_HOSTS) ArrayList<Map<String, String>>().also { responses[source] = it } else continue
                        if (list.size < MAX_REPLIES_PER_HOST) list += parseHeaders(String(p.data, 0, p.length))
                    } catch (_: SocketTimeoutException) {
                    }
                }
            }
        }

        val gate = Semaphore(MAX_PARALLEL_FETCHES)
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
                    location?.let { gate.withPermit { describe(base, it) } } ?: base
                }
            }.awaitAll().associateBy { it.ip }
        }
    }

    private fun parseHeaders(text: String): Map<String, String> =
        text.split("\r\n", "\n").drop(1).take(40).mapNotNull { line ->
            val i = line.indexOf(':')
            if (i <= 0 || i > 64) null else line.substring(0, i).trim().lowercase() to line.substring(i + 1).trim().take(512)
        }.toMap()

    private fun describe(base: UpnpInfo, location: String): UpnpInfo = runCatching {
        val url = safeLocation(location, base.ip) ?: return base
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 1500
            readTimeout = 1500
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("User-Agent", "Ping/1.0 UPnP/1.1")
        }
        val xml = Untrusted.withDeadline(conn, 4000) {
            if (conn.responseCode != 200) return base
            conn.inputStream.use { Untrusted.readBounded(it, 64_000) }.decodeToString()
        }
        // Parsed with a narrow regex on purpose: no XML parser means no XXE / entity expansion.
        // The first <device> block is the root device.
        // Linear-time pattern (no nested quantifiers), so a hostile document cannot cause catastrophic backtracking.
        fun tag(name: String) = Regex("<$name>([^<]*)</$name>", RegexOption.IGNORE_CASE)
            .find(xml)?.groupValues?.get(1)?.let(::xmlUnescape)?.let { Untrusted.text(it) }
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

    /**
     * Only fetches the description from the device that sent the SSDP reply, over plain HTTP(S).
     * A spoofed LOCATION could otherwise make the phone request arbitrary internet or LAN URLs (SSRF).
     */
    internal fun safeLocation(location: String, sourceIp: String): java.net.URL? = runCatching {
        val uri = URI(location.trim())
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        if (uri.host != sourceIp || uri.rawUserInfo != null) return null
        if (uri.port != -1 && uri.port !in 1..65535) return null
        uri.toURL()
    }.getOrNull()

    private fun xmlUnescape(s: String) = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&apos;", "'")

    companion object {
        private const val MAX_HOSTS = 256
        private const val MAX_REPLIES_PER_HOST = 16
        private const val MAX_PARALLEL_FETCHES = 8
    }
}
