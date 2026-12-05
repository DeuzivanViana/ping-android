package dev.ping.app.net.scan

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import kotlin.random.Random

/** What a host announced about itself over mDNS / DNS-SD (Bonjour / Avahi). */
data class MdnsHost(
    val ip: String,
    val hostnames: MutableSet<String> = linkedSetOf(),
    /** Raw service types, e.g. "_googlecast._tcp". */
    val serviceTypes: MutableSet<String> = linkedSetOf(),
    /** Instance names, e.g. "Living Room TV". */
    val instanceNames: MutableSet<String> = linkedSetOf(),
    /** Merged TXT attributes (lowercase keys). */
    val txt: MutableMap<String, String> = linkedMapOf(),
    val ports: MutableSet<Int> = linkedSetOf(),
)

/**
 * Discovers devices via multicast DNS. Queries are sent from an ephemeral port, so responders reply
 * with unicast "legacy" answers straight to us (RFC 6762 §6.7): no need to bind port 5353.
 */
class MdnsScanner(
    private val iface: NetworkInterface?,
    private val localAddress: InetAddress?,
) {
    private val group = InetAddress.getByName("224.0.0.251")

    private class Packet(val source: String, val records: List<Dns.Record>)

    suspend fun scan(aliveHosts: Collection<String>, durationMs: Long = 4000): Map<String, MdnsHost> = withContext(Dispatchers.IO) {
        val socket = runCatching {
            MulticastSocket(InetSocketAddress(localAddress, 0)).apply {
                iface?.let { runCatching { networkInterface = it } }
                timeToLive = 255
                soTimeout = 200
            }
        }.getOrElse { return@withContext emptyMap() }

        val packets = ArrayList<Packet>()
        var recordCount = 0
        val deadline = System.currentTimeMillis() + durationMs

        try {
            coroutineScope {
                launch {
                    val buf = ByteArray(9000)
                    while (System.currentTimeMillis() < deadline) {
                        val p = DatagramPacket(buf, buf.size)
                        try {
                            socket.receive(p)
                            val records = Dns.parse(p.data, p.length)
                            val source = p.address.hostAddress?.takeIf(Untrusted::isIpv4)
                            // Bounded so a device flooding fake answers cannot exhaust memory.
                            if (records.isNotEmpty() && source != null) synchronized(packets) {
                                if (packets.size < MAX_PACKETS && recordCount + records.size <= MAX_RECORDS) {
                                    packets += Packet(source, records)
                                    recordCount += records.size
                                }
                            }
                        } catch (_: SocketTimeoutException) {
                        } catch (_: Exception) {
                            delay(50)
                        }
                    }
                }

                launch {
                    val queriedTypes = HashSet<String>()
                    fun sendMulticast(questions: List<Dns.Question>) {
                        questions.chunked(12).forEach { chunk ->
                            val bytes = Dns.encodeQuery(Random.nextInt(1, 0xFFFF), chunk)
                            runCatching { socket.send(DatagramPacket(bytes, bytes.size, group, 5353)) }
                        }
                    }

                    fun sendReverseLookups() {
                        aliveHosts.forEach { ip ->
                            val q = Dns.encodeQuery(Random.nextInt(1, 0xFFFF), listOf(Dns.Question(Dns.reverseName(ip), Dns.TYPE_PTR)))
                            runCatching { socket.send(DatagramPacket(q, q.size, InetAddress.getByName(ip), 5353)) }
                        }
                    }

                    // Round 1: service enumeration + well known types + direct reverse lookups.
                    val initial = listOf(SERVICES_META) + KNOWN_SERVICES
                    queriedTypes += initial
                    sendMulticast(initial.map { Dns.Question(it, Dns.TYPE_PTR) })
                    sendReverseLookups()

                    repeat(3) { round ->
                        delay(900)
                        val snapshot = synchronized(packets) { packets.toList() }
                        val all = snapshot.flatMap { it.records }
                        // Newly discovered service types.
                        val newTypes = all.filter { it.name.equals(SERVICES_META, true) }
                            .mapNotNull { (it.data as? Dns.Ptr)?.target }
                            .filter { queriedTypes.add(it.lowercase()) }
                        // Instances we have not resolved yet.
                        val instances = all.filter { it.type == Dns.TYPE_PTR && !it.name.endsWith("in-addr.arpa", true) && !it.name.equals(SERVICES_META, true) }
                            .mapNotNull { (it.data as? Dns.Ptr)?.target }.toSet()
                        val withSrv = all.filter { it.type == Dns.TYPE_SRV }.map { it.name.lowercase() }.toSet()
                        val withTxt = all.filter { it.type == Dns.TYPE_TXT }.map { it.name.lowercase() }.toSet()
                        val targets = all.mapNotNull { (it.data as? Dns.Srv)?.target }.toSet()
                        val resolved = all.filter { it.type == Dns.TYPE_A }.map { it.name.lowercase() }.toSet()

                        val questions = ArrayList<Dns.Question>()
                        newTypes.forEach { questions += Dns.Question(it, Dns.TYPE_PTR) }
                        instances.filter { it.lowercase() !in withSrv }.forEach { questions += Dns.Question(it, Dns.TYPE_SRV) }
                        instances.filter { it.lowercase() !in withTxt }.forEach { questions += Dns.Question(it, Dns.TYPE_TXT) }
                        targets.filter { it.lowercase() !in resolved }.forEach { questions += Dns.Question(it, Dns.TYPE_A) }
                        if (questions.isNotEmpty()) sendMulticast(questions)
                        if (round == 0) sendReverseLookups()
                    }
                }
            }
        } finally {
            socket.close()
        }
        assemble(packets)
    }

    private fun assemble(packets: List<Packet>): Map<String, MdnsHost> {
        val hosts = HashMap<String, MdnsHost>()
        fun host(ip: String): MdnsHost? =
            hosts[ip] ?: if (hosts.size < MAX_HOSTS && Untrusted.isIpv4(ip)) MdnsHost(ip).also { hosts[ip] = it } else null

        val aRecords = HashMap<String, String>() // hostname -> ip
        val srv = HashMap<String, Pair<Dns.Srv, String>>() // instance -> (srv, source)
        val txt = HashMap<String, Pair<Dns.Txt, String>>()
        val instanceSource = HashMap<String, String>()

        for (p in packets) for (r in p.records) {
            when (val d = r.data) {
                is Dns.A -> aRecords[r.name.lowercase()] = d.address
                is Dns.Srv -> srv[r.name.lowercase()] = d to p.source
                is Dns.Txt -> txt[r.name.lowercase()] = d to p.source
                is Dns.Ptr -> {
                    if (r.name.endsWith(".in-addr.arpa", true)) {
                        val ip = r.name.substringBefore(".in-addr", "").split('.').reversed().joinToString(".")
                        // The name is attacker controlled: only accept a well-formed IPv4 address.
                        if (Untrusted.isIpv4(ip)) host(ip)?.hostnames?.addBounded(cleanHost(d.target))
                    } else if (!r.name.equals(SERVICES_META, true)) {
                        instanceSource.putIfAbsent(d.target.lowercase(), p.source)
                    }
                }
                else -> Unit
            }
        }
        aRecords.forEach { (name, ip) -> host(ip)?.hostnames?.addBounded(cleanHost(name)) }

        // Original-case spelling of each instance, computed once (was a full rescan per instance).
        val originalCase = HashMap<String, String>()
        for (p in packets) for (r in p.records) (r.data as? Dns.Ptr)?.target?.let { originalCase.putIfAbsent(it.lowercase(), it) }

        val allInstances = instanceSource.keys + srv.keys + txt.keys.filter { it.contains("._") }
        for (instance in allInstances) {
            val s = srv[instance]
            val ip = s?.first?.target?.lowercase()?.let { aRecords[it] }
                ?: s?.second ?: instanceSource[instance] ?: txt[instance]?.second ?: continue
            val h = host(ip) ?: continue
            val typeStart = instance.indexOf("._")
            if (typeStart > 0) {
                h.serviceTypes.addBounded(instance.substring(typeStart + 1).removeSuffix(".local"))
                // keep original case from the record if available
                val orig = originalCase[instance]?.takeIf { it.length == instance.length }?.substring(0, typeStart)
                    ?: instance.substring(0, typeStart)
                h.instanceNames.addBounded(unescape(orig))
            }
            s?.let {
                if (h.ports.size < MAX_PER_HOST) h.ports += it.first.port
                h.hostnames.addBounded(cleanHost(it.first.target))
            }
            txt[instance]?.first?.toMap()?.forEach { (k, v) ->
                if (v.isNotBlank() && h.txt.size < MAX_PER_HOST) h.txt.putIfAbsent(k.take(64), v.take(256))
            }
        }
        return hosts
    }

    private fun MutableSet<String>.addBounded(value: String) {
        if (size < MAX_PER_HOST && value.isNotBlank()) add(value)
    }

    private fun cleanHost(name: String) = name.trimEnd('.').removeSuffix(".local")

    private fun unescape(s: String) = s.replace("\\032", " ").replace("\\.", ".").replace("\\", "")

    companion object {
        const val SERVICES_META = "_services._dns-sd._udp.local"
        private const val MAX_PACKETS = 2000
        private const val MAX_RECORDS = 20_000
        private const val MAX_HOSTS = 512
        private const val MAX_PER_HOST = 32

        val KNOWN_SERVICES = listOf(
            "_googlecast._tcp.local", "_airplay._tcp.local", "_raop._tcp.local", "_companion-link._tcp.local",
            "_apple-mobdev2._tcp.local", "_device-info._tcp.local", "_sleep-proxy._udp.local", "_homekit._tcp.local",
            "_hap._tcp.local", "_ipp._tcp.local", "_ipps._tcp.local", "_printer._tcp.local", "_pdl-datastream._tcp.local",
            "_scanner._tcp.local", "_uscan._tcp.local", "_http._tcp.local", "_https._tcp.local", "_smb._tcp.local",
            "_afpovertcp._tcp.local", "_adisk._tcp.local", "_ssh._tcp.local", "_sftp-ssh._tcp.local", "_workstation._tcp.local",
            "_rfb._tcp.local", "_spotify-connect._tcp.local", "_sonos._tcp.local", "_amzn-wplay._tcp.local",
            "_androidtvremote2._tcp.local", "_androidtvremote._tcp.local", "_matter._tcp.local", "_matterc._udp.local",
            "_hue._tcp.local", "_esphomelib._tcp.local", "_home-assistant._tcp.local", "_miio._udp.local",
            "_ewelink._tcp.local", "_shelly._tcp.local", "_nvstream._tcp.local", "_daap._tcp.local", "_touch-able._tcp.local",
            "_mediaremotetv._tcp.local", "_airport._tcp.local", "_dosvc._tcp.local", "_meshcop._udp.local", "_trel._udp.local",
            "_googlezone._tcp.local", "_nanoleafapi._tcp.local", "_lgsmarttv._tcp.local", "_viziocast._tcp.local",
        )
    }
}
