package dev.ping.app.net

import android.content.Context
import java.util.zip.GZIPInputStream

/**
 * MAC address vendor lookup, backed by the IEEE OUI registry (bundled as assets/oui.tsv.gz).
 * Loaded lazily on first use (~35k entries).
 */
class OuiDatabase(private val context: Context) {

    private val table: Map<Int, String> by lazy { load() }

    private fun load(): Map<Int, String> {
        val map = HashMap<Int, String>(40_000)
        runCatching {
            GZIPInputStream(context.assets.open("oui.tsv.gz")).bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    val tab = line.indexOf('\t')
                    if (tab == 6) map[line.substring(0, 6).toInt(16)] = line.substring(7)
                }
            }
        }
        return map
    }

    /** Returns the vendor for a MAC address like "aa:bb:cc:dd:ee:ff", or null. */
    fun vendorFor(mac: String?): String? {
        val hex = mac?.filter { it.isLetterOrDigit() } ?: return null
        if (hex.length < 6) return null
        if (isRandomized(mac)) return null
        return table[hex.substring(0, 6).toInt(16)]
    }

    fun warmUp() {
        table.size
    }

    companion object {
        /** Locally administered bit set: phones/tablets/computers using MAC randomization ("private address"). */
        fun isRandomized(mac: String): Boolean {
            val first = mac.filter { it.isLetterOrDigit() }.take(2).toIntOrNull(16) ?: return false
            return first and 0x02 != 0
        }
    }
}
