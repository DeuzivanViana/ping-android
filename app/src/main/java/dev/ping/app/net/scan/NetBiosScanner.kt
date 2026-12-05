package dev.ping.app.net.scan

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.random.Random

data class NetBiosInfo(val name: String?, val workgroup: String?, val mac: String?, val isFileServer: Boolean)

/** NetBIOS node status (NBSTAT) query on UDP 137: Windows PCs, Samba servers, NAS and some printers answer. */
object NetBiosScanner {

    fun query(ip: String, timeoutMs: Int = 800): NetBiosInfo? = runCatching {
        DatagramSocket().use { socket ->
            socket.soTimeout = timeoutMs
            val id = Random.nextInt(0, 0xFFFF)
            val req = ByteArray(50)
            req[0] = (id shr 8).toByte(); req[1] = id.toByte()
            req[5] = 1 // QDCOUNT
            req[12] = 0x20
            // "*" padded with NULs, first-level encoded: 'C','K' then 'A','A' * 15
            req[13] = 'C'.code.toByte(); req[14] = 'K'.code.toByte()
            for (i in 15 until 45) req[i] = 'A'.code.toByte()
            req[45] = 0
            req[47] = 0x21 // NBSTAT
            req[49] = 0x01 // IN
            // Connected socket: the kernel drops replies from any other host, so a neighbour cannot answer
            // on behalf of this IP (and plant a fake name or MAC address).
            socket.connect(InetAddress.getByName(ip), 137)
            socket.send(DatagramPacket(req, req.size))
            val buf = ByteArray(1024)
            val p = DatagramPacket(buf, buf.size)
            socket.receive(p)
            parse(buf, p.length)
        }
    }.getOrNull()

    internal fun parse(buf: ByteArray, len: Int): NetBiosInfo? {
        if (len < 57) return null
        val count = buf[56].toInt() and 0xFF
        var off = 57
        var name: String? = null
        var group: String? = null
        var server = false
        repeat(count) {
            if (off + 18 > len) return@repeat
            val n = String(buf, off, 15, Charsets.US_ASCII).filter { it in ' '..'~' }.trim()
            val suffix = buf[off + 15].toInt() and 0xFF
            val flags = ((buf[off + 16].toInt() and 0xFF) shl 8) or (buf[off + 17].toInt() and 0xFF)
            val isGroup = flags and 0x8000 != 0
            if (suffix == 0x00 && !isGroup && name == null) name = n
            if (suffix == 0x00 && isGroup && group == null) group = n
            if (suffix == 0x20) server = true
            off += 18
        }
        val mac = if (off + 6 <= len) {
            (0 until 6).joinToString(":") { "%02x".format(buf[off + it]) }.takeUnless { it == "00:00:00:00:00:00" }
        } else null
        return NetBiosInfo(name?.takeIf { it.isNotBlank() }, group?.takeIf { it.isNotBlank() }, mac, server)
    }
}
