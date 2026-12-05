package dev.ping.app.net.scan

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Reads the kernel neighbour (ARP) table to map IPs to MAC addresses.
 * Since Android 10 apps are usually denied access to /proc/net/arp and `ip neigh`, so this
 * frequently returns nothing; the scanner then relies on other identification methods.
 */
object ArpTable {

    fun read(): Map<String, String> {
        val result = HashMap<String, String>()
        runCatching {
            File("/proc/net/arp").readLines().drop(1).forEach { line ->
                val cols = line.trim().split(Regex("\\s+"))
                if (cols.size >= 4) add(result, cols[0], cols[3])
            }
        }
        if (result.isEmpty()) runCatching {
            val proc = ProcessBuilder("ip", "neigh", "show").redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().readText()
            proc.waitFor(2, TimeUnit.SECONDS)
            out.lines().forEach { line ->
                val cols = line.trim().split(Regex("\\s+"))
                val i = cols.indexOf("lladdr")
                if (i > 0 && i + 1 < cols.size) add(result, cols[0], cols[i + 1])
            }
        }
        return result
    }

    private fun add(map: MutableMap<String, String>, ip: String, mac: String) {
        val m = mac.lowercase()
        if (m.matches(Regex("([0-9a-f]{2}:){5}[0-9a-f]{2}")) && m != "00:00:00:00:00:00" && ip.count { it == '.' } == 3) {
            map[ip] = m
        }
    }
}
