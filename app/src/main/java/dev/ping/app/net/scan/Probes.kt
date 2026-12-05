package dev.ping.app.net.scan

import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.TimeUnit

/** Result of a TCP connect attempt. REFUSED still proves the host is alive. */
enum class TcpResult { OPEN, REFUSED, TIMEOUT }

object Probes {

    fun tcp(ip: String, port: Int, timeoutMs: Int): TcpResult {
        val socket = Socket()
        return try {
            socket.connect(InetSocketAddress(ip, port), timeoutMs)
            TcpResult.OPEN
        } catch (e: ConnectException) {
            // ECONNREFUSED = host answered with RST. EHOSTUNREACH = no ARP reply.
            if (e.message?.contains("ECONNREFUSED") == true || e.message?.contains("refused", true) == true) TcpResult.REFUSED
            else TcpResult.TIMEOUT
        } catch (_: SocketTimeoutException) {
            TcpResult.TIMEOUT
        } catch (_: IOException) {
            TcpResult.TIMEOUT
        } finally {
            runCatching { socket.close() }
        }
    }

    /** ICMP echo (Android uses unprivileged ICMP sockets for isReachable). Returns RTT in ms. */
    fun icmp(ip: String, timeoutMs: Int): Int? {
        val start = System.nanoTime()
        return runCatching {
            if (InetAddress.getByName(ip).isReachable(timeoutMs)) ((System.nanoTime() - start) / 1_000_000).toInt() else null
        }.getOrNull()
    }

    /** Uses the system ping binary, which reports precise RTT. Falls back to [icmp]. */
    fun ping(ip: String, timeoutMs: Int = 1000): Double? {
        val viaBinary = runCatching {
            val secs = ((timeoutMs + 999) / 1000).coerceAtLeast(1)
            val proc = ProcessBuilder("/system/bin/ping", "-c", "1", "-W", secs.toString(), ip).redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().readText()
            proc.waitFor(timeoutMs + 1500L, TimeUnit.MILLISECONDS)
            proc.destroy()
            Regex("time[=<]([0-9.]+)\\s*ms").find(out)?.groupValues?.get(1)?.toDouble()
        }.getOrNull()
        return viaBinary ?: icmp(ip, timeoutMs)?.toDouble()
    }

    /** Time to complete a TCP handshake, a good latency proxy when ICMP is blocked. */
    fun tcpLatency(ip: String, port: Int, timeoutMs: Int = 1500): Double? {
        val start = System.nanoTime()
        return when (tcp(ip, port, timeoutMs)) {
            TcpResult.TIMEOUT -> null
            else -> (System.nanoTime() - start) / 1_000_000.0
        }
    }

    fun reverseDns(ip: String): String? = runCatching {
        val addr = InetAddress.getByName(ip)
        addr.canonicalHostName.takeIf { it != ip && it.isNotBlank() }
    }.getOrNull()

    data class HttpInfo(val server: String?, val title: String?, val realm: String?)

    /** GET / and grab the Server header, the HTML <title> and any Basic auth realm (routers love those). */
    fun http(ip: String, port: Int, https: Boolean = false): HttpInfo? = runCatching {
        val url = URL("${if (https) "https" else "http"}://$ip:$port/")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 1200
            readTimeout = 1500
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Ping/1.0")
        }
        try {
            val code = conn.responseCode
            val server = conn.getHeaderField("Server")
            val realm = conn.getHeaderField("WWW-Authenticate")?.let { Regex("realm=\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
            val body = runCatching {
                (if (code >= 400) conn.errorStream else conn.inputStream)?.use { s ->
                    val bytes = ByteArray(16_384)
                    var total = 0
                    while (total < bytes.size) {
                        val n = s.read(bytes, total, bytes.size - total)
                        if (n <= 0) break
                        total += n
                    }
                    String(bytes, 0, total, Charsets.UTF_8)
                }
            }.getOrNull().orEmpty()
            val title = Regex("<title[^>]*>\\s*([^<]{1,80}?)\\s*</title>", RegexOption.IGNORE_CASE).find(body)?.groupValues?.get(1)
            HttpInfo(server, title, realm).takeIf { server != null || title != null || realm != null }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}

/** Well-known TCP ports used for fingerprinting and the "deep scan" in the device details. */
object Ports {
    val names: Map<Int, String> = linkedMapOf(
        20 to "FTP data", 21 to "FTP", 22 to "SSH", 23 to "Telnet", 25 to "SMTP", 53 to "DNS", 80 to "HTTP",
        81 to "HTTP alt", 88 to "Kerberos", 110 to "POP3", 111 to "RPC", 135 to "MS RPC", 139 to "NetBIOS",
        143 to "IMAP", 389 to "LDAP", 443 to "HTTPS", 445 to "SMB", 515 to "LPD printer", 548 to "AFP (Apple)",
        554 to "RTSP (camera/stream)", 587 to "SMTP submission", 631 to "IPP printer", 853 to "DNS over TLS",
        873 to "rsync", 993 to "IMAPS", 1080 to "SOCKS", 1400 to "Sonos", 1433 to "MS SQL", 1723 to "PPTP VPN",
        1883 to "MQTT", 1900 to "UPnP", 2049 to "NFS", 3000 to "LG webOS / dev server", 3001 to "LG webOS",
        3306 to "MySQL", 3389 to "Remote Desktop", 3689 to "DAAP (iTunes)", 4070 to "Spotify Connect",
        5000 to "UPnP / Synology", 5001 to "Synology HTTPS", 5060 to "SIP (VoIP)", 5353 to "mDNS", 5357 to "WSD",
        5432 to "PostgreSQL", 5555 to "Android ADB", 5900 to "VNC", 6466 to "Android TV remote", 6467 to "Android TV pairing",
        7000 to "AirPlay", 7100 to "AirPlay mirroring", 8000 to "HTTP alt", 8001 to "Samsung TV", 8002 to "Samsung TV (TLS)",
        8008 to "Google Cast", 8009 to "Google Cast", 8060 to "Roku", 8080 to "HTTP proxy/alt", 8081 to "HTTP alt",
        8123 to "Home Assistant", 8443 to "HTTPS alt", 8883 to "MQTT (TLS)", 8888 to "HTTP alt", 8899 to "IP camera",
        9000 to "HTTP alt", 9080 to "HTTP alt", 9100 to "Raw printing (JetDirect)", 9295 to "PlayStation Remote Play",
        10001 to "Ubiquiti", 32400 to "Plex", 34567 to "DVR / camera (XMEye)", 37777 to "Dahua / Intelbras DVR",
        49152 to "UPnP", 50000 to "UPnP / SAP", 55443 to "Yeelight", 62078 to "Apple iPhone/iPad sync",
    )

    /** Ports probed during discovery: cheap and very telling. */
    val discovery = listOf(80, 443, 62078, 445, 22, 8080, 554, 7000, 8008, 9100)

    /** Extra ports probed on alive hosts to classify them. */
    val fingerprint = listOf(
        21, 22, 23, 53, 80, 135, 139, 443, 445, 515, 548, 554, 631, 1400, 1883, 3000, 3001, 3389, 5000, 5001,
        5555, 6466, 7000, 8001, 8002, 8008, 8009, 8060, 8080, 8123, 8443, 8899, 9100, 9295, 32400, 34567, 37777, 62078,
    )

    val deep: List<Int> = (names.keys + (1..1024).filter { it in setOf(1, 7, 9, 13, 19, 37, 79, 102, 113, 119, 161, 179, 199, 427, 465, 497, 502, 636, 993, 995) }).distinct().sorted()

    fun label(port: Int) = names[port] ?: "Unknown"
}
