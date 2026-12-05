package dev.ping.app.net.scan

import java.io.ByteArrayOutputStream

/** Minimal DNS wire format encoder/decoder, enough for mDNS / DNS-SD. */
object Dns {
    const val TYPE_A = 1
    const val TYPE_PTR = 12
    const val TYPE_TXT = 16
    const val TYPE_AAAA = 28
    const val TYPE_SRV = 33
    const val TYPE_ANY = 255
    const val CLASS_IN = 1

    sealed interface Data
    data class Ptr(val target: String) : Data
    data class Srv(val priority: Int, val weight: Int, val port: Int, val target: String) : Data
    data class Txt(val entries: List<String>) : Data {
        fun toMap(): Map<String, String> = entries.associate {
            val eq = it.indexOf('=')
            if (eq < 0) it.lowercase() to "" else it.substring(0, eq).lowercase() to it.substring(eq + 1)
        }
    }
    data class A(val address: String) : Data
    data class Other(val type: Int) : Data

    data class Record(val name: String, val type: Int, val ttl: Long, val data: Data)

    data class Question(val name: String, val type: Int)

    fun encodeQuery(id: Int, questions: List<Question>, unicastResponse: Boolean = true): ByteArray {
        val out = ByteArrayOutputStream()
        out.u16(id)
        out.u16(0) // flags: standard query
        out.u16(questions.size)
        out.u16(0); out.u16(0); out.u16(0)
        for (q in questions) {
            out.name(q.name)
            out.u16(q.type)
            out.u16(if (unicastResponse) 0x8000 or CLASS_IN else CLASS_IN)
        }
        return out.toByteArray()
    }

    /** Parses all resource records (answer, authority and additional sections). Returns empty on malformed input. */
    fun parse(buf: ByteArray, length: Int = buf.size): List<Record> = runCatching {
        val r = Reader(buf, length)
        r.u16() // id
        val flags = r.u16()
        if (flags and 0x8000 == 0) return emptyList() // not a response
        val qd = r.u16()
        val an = r.u16()
        val ns = r.u16()
        val ar = r.u16()
        repeat(qd) { r.name(); r.u16(); r.u16() }
        val records = ArrayList<Record>(minOf(an + ns + ar, 64))
        repeat(an + ns + ar) {
            val name = r.name()
            val type = r.u16()
            r.u16() // class (with cache-flush bit)
            val ttl = r.u32()
            val rdLen = r.u16()
            val start = r.pos
            val data: Data = when (type) {
                TYPE_PTR -> Ptr(r.name())
                TYPE_SRV -> Srv(r.u16(), r.u16(), r.u16(), r.name())
                TYPE_A -> if (rdLen == 4) A((0 until 4).joinToString(".") { (r.u8()).toString() }) else Other(type)
                TYPE_TXT -> {
                    val entries = ArrayList<String>()
                    val end = minOf(start + rdLen, length)
                    while (r.pos < end && entries.size < 64) {
                        val len = r.u8()
                        if (r.pos + len > end) break
                        if (len > 0) entries += String(buf, r.pos, len, Charsets.UTF_8)
                        r.pos += len
                    }
                    Txt(entries)
                }
                else -> Other(type)
            }
            r.pos = start + rdLen
            records += Record(name, type, ttl, data)
        }
        records
    }.getOrDefault(emptyList())

    /** "192.168.1.10" -> "10.1.168.192.in-addr.arpa" */
    fun reverseName(ipv4: String): String = ipv4.split('.').reversed().joinToString(".") + ".in-addr.arpa"

    private fun ByteArrayOutputStream.u16(v: Int) {
        write((v shr 8) and 0xFF); write(v and 0xFF)
    }

    private fun ByteArrayOutputStream.name(name: String) {
        for (label in name.trimEnd('.').split('.')) {
            val bytes = label.toByteArray(Charsets.UTF_8)
            write(bytes.size.coerceAtMost(63))
            write(bytes, 0, bytes.size.coerceAtMost(63))
        }
        write(0)
    }

    private class Reader(val buf: ByteArray, val length: Int) {
        var pos = 0

        fun u8(): Int {
            if (pos >= length) throw IndexOutOfBoundsException()
            return buf[pos++].toInt() and 0xFF
        }

        fun u16(): Int = (u8() shl 8) or u8()
        fun u32(): Long = (u16().toLong() shl 16) or u16().toLong()

        fun name(): String {
            val labels = ArrayList<String>()
            var p = pos
            var jumped = false
            var jumps = 0
            var nameBytes = 0
            while (true) {
                if (p >= length) throw IndexOutOfBoundsException()
                val len = buf[p].toInt() and 0xFF
                when {
                    len == 0 -> {
                        p++
                        break
                    }
                    len and 0xC0 == 0xC0 -> {
                        if (p + 1 >= length) throw IndexOutOfBoundsException()
                        val target = ((len and 0x3F) shl 8) or (buf[p + 1].toInt() and 0xFF)
                        if (!jumped) pos = p + 2
                        jumped = true
                        if (++jumps > 32) throw IllegalStateException("Compression loop")
                        p = target
                    }
                    else -> {
                        if (p + 1 + len > length) throw IndexOutOfBoundsException()
                        // RFC 1035 caps a name at 255 bytes; compression pointers could otherwise build
                        // multi-kilobyte names out of one small packet.
                        nameBytes += len + 1
                        if (nameBytes > 255) throw IllegalStateException("Name too long")
                        labels += String(buf, p + 1, len, Charsets.UTF_8)
                        p += 1 + len
                    }
                }
            }
            if (!jumped) pos = p
            return labels.joinToString(".")
        }
    }
}
