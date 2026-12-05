package dev.ping.app.net.scan

import java.io.InputStream
import java.net.HttpURLConnection
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Helpers for data that comes from other devices on the network (mDNS, SSDP/UPnP, NetBIOS, HTTP banners).
 * Anything on the LAN can send us arbitrary bytes, so every value is validated, bounded and cleaned here.
 */
object Untrusted {

    /** Longest string we keep from a device (names, models, banners...). */
    const val MAX_TEXT = 120

    /**
     * Cleans a string announced by a device before it is stored or shown: drops control characters and
     * invisible formatting characters (bidi overrides such as U+202E can visually reverse text and spoof
     * names), collapses whitespace and caps the length.
     */
    fun text(raw: String?, max: Int = MAX_TEXT): String? {
        if (raw == null) return null
        val sb = StringBuilder(minOf(raw.length, max + 1))
        var lastSpace = true
        var i = 0
        while (i < raw.length && sb.length < max) {
            val cp = raw.codePointAt(i)
            i += Character.charCount(cp)
            val type = Character.getType(cp)
            val drop = type == Character.CONTROL.toInt() || type == Character.FORMAT.toInt() ||
                type == Character.SURROGATE.toInt() || type == Character.PRIVATE_USE.toInt() ||
                type == Character.UNASSIGNED.toInt() || cp == 0xFFFD
            val space = Character.isWhitespace(cp) || Character.isSpaceChar(cp)
            when {
                space -> if (!lastSpace) { sb.append(' '); lastSpace = true }
                drop -> Unit
                else -> { sb.appendCodePoint(cp); lastSpace = false }
            }
        }
        return sb.toString().trim().takeIf { it.isNotEmpty() }
    }

    /** True only for a canonical dotted IPv4 address ("192.168.1.10"): 4 decimal octets, 0..255, no signs. */
    fun isIpv4(s: String?): Boolean {
        if (s == null || s.length !in 7..15) return false
        val parts = s.split('.')
        if (parts.size != 4) return false
        return parts.all { p ->
            p.isNotEmpty() && p.length <= 3 && p.all { it in '0'..'9' } &&
                (p.length == 1 || p[0] != '0') && p.toInt() <= 255
        }
    }

    /** Reads at most [limit] bytes; the caller is responsible for an overall deadline (see [withDeadline]). */
    fun readBounded(input: InputStream, limit: Int): ByteArray {
        val buf = ByteArray(limit)
        var total = 0
        while (total < limit) {
            val n = input.read(buf, total, limit - total)
            if (n <= 0) break
            total += n
        }
        return buf.copyOf(total)
    }

    @PublishedApi
    internal val watchdog: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "ping-http-watchdog").apply { isDaemon = true }
    }

    /**
     * Runs [block] and force-closes [conn] after [totalMs]. `readTimeout` only bounds a single read, so a
     * device that trickles one byte per second could otherwise stall a scan for hours.
     */
    inline fun <T> withDeadline(conn: HttpURLConnection, totalMs: Long, block: () -> T): T {
        val kill = watchdog.schedule({ runCatching { conn.disconnect() } }, totalMs, TimeUnit.MILLISECONDS)
        try {
            return block()
        } finally {
            kill.cancel(false)
            runCatching { conn.disconnect() }
        }
    }
}
