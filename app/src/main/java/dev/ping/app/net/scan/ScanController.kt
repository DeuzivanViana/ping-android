package dev.ping.app.net.scan

import android.content.Context
import android.os.Build
import dev.ping.app.data.DeviceRepository
import dev.ping.app.data.db.DeviceEntity
import dev.ping.app.data.db.NetworkEntity
import dev.ping.app.net.Classification
import dev.ping.app.net.DeviceClassifier
import dev.ping.app.net.Fingerprint
import dev.ping.app.net.NetworkInfoProvider
import dev.ping.app.net.OuiDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

data class ScanState(
    val running: Boolean = false,
    val phase: String = "",
    val progress: Float = 0f,
    val found: Int = 0,
    val lastFinishedAt: Long? = null,
    val lastDurationMs: Long? = null,
    val error: String? = null,
)

/**
 * Orchestrates a full network scan:
 *  1. host discovery (ICMP + TCP connect, refused connections count as alive),
 *  2. neighbour table (MAC) lookup where Android allows it,
 *  3. identification: mDNS/Bonjour, SSDP/UPnP, NetBIOS, reverse DNS, port fingerprint, HTTP banners,
 *  4. classification and persistence (devices not seen are marked offline, never deleted).
 */
class ScanController(
    private val context: Context,
    private val networkInfo: NetworkInfoProvider,
    private val oui: OuiDatabase,
    private val repository: DeviceRepository,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(ScanState())
    val state: StateFlow<ScanState> = _state.asStateFlow()
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            val started = System.currentTimeMillis()
            _state.update { it.copy(running = true, phase = "Preparing", progress = 0f, found = 0, error = null) }
            val error = runCatching { runScan(started) }.exceptionOrNull()
            _state.update {
                it.copy(
                    running = false,
                    phase = if (error == null) "Done" else "Stopped",
                    progress = if (error == null) 1f else it.progress,
                    lastFinishedAt = System.currentTimeMillis(),
                    lastDurationMs = System.currentTimeMillis() - started,
                    error = error?.takeUnless { e -> e is kotlinx.coroutines.CancellationException }?.message,
                )
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    private suspend fun runScan(startedAt: Long) {
        val snap = networkInfo.snapshot()
        val ip = snap.ipv4
        val subnet = snap.subnet
        val networkId = snap.networkId
        if (!snap.connected || ip == null || subnet == null || networkId == null) {
            throw IllegalStateException("Connect to a Wi-Fi network to scan it.")
        }
        val gateway = snap.gateway
        repository.saveNetwork(
            NetworkEntity(networkId, snap.ssid, snap.bssid, gateway ?: "", subnet.cidr, startedAt, startedAt)
        )

        val pool = Executors.newFixedThreadPool(160)
        val io = pool.asCoroutineDispatcher()
        try {
            withContext(io) { oui.warmUp() }
            val targets = subnet.scanRange(ip).filter { it != ip }
            val alive = Collections.synchronizedMap(LinkedHashMap<String, Int?>()) // ip -> latency
            val done = AtomicInteger()

            // The phone itself.
            saveBasic(networkId, ip, isSelf = true, isGateway = false, latency = 0, now = startedAt, mac = snap.localMac)
            _state.update { it.copy(found = 1, phase = "Discovering devices") }

            // ---------- 1. Discovery ----------
            val gate = Semaphore(96)
            coroutineScope {
                targets.map { host ->
                    async(io) {
                        gate.withPermit {
                            ensureActive()
                            val latency = discover(host)
                            if (latency != null) {
                                alive[host] = latency.takeIf { it >= 0 }
                                saveBasic(networkId, host, false, host == gateway, latency.takeIf { it >= 0 }, startedAt, null)
                                _state.update { it.copy(found = alive.size + 1) }
                            }
                            val d = done.incrementAndGet()
                            if (d % 8 == 0) _state.update { it.copy(progress = 0.55f * d / targets.size) }
                        }
                    }
                }.awaitAll()
            }

            // ---------- 2. Neighbour table ----------
            _state.update { it.copy(phase = "Reading neighbour table", progress = 0.56f) }
            val arp = withContext(io) { ArpTable.read() }
            arp.keys.filter { it !in alive && it != ip && subnet.contains(it) }.forEach { alive[it] = null }
            if (gateway != null && gateway !in alive) alive[gateway] = null

            // ---------- 3. Identification ----------
            _state.update { it.copy(phase = "Identifying devices", progress = 0.6f) }
            val lock = networkInfo.createMulticastLock()
            runCatching { lock.acquire() }
            try {
                coroutineScope {
                    val iface = networkInfo.wifiInterface()
                    val local = networkInfo.wifiLocalAddress()
                    val mdnsJob = async(io) { runCatching { MdnsScanner(iface, local).scan(alive.keys.toList()) }.getOrDefault(emptyMap()) }
                    val ssdpJob = async(io) { runCatching { SsdpScanner(iface, local).scan() }.getOrDefault(emptyMap()) }

                    val hostList = alive.keys.toList()
                    val perHostDone = AtomicInteger()
                    val perHost = hostList.map { host ->
                        async(io) {
                            val ports = fingerprintPorts(host)
                            val nb = NetBiosScanner.query(host)
                            val rdns = Probes.reverseDns(host)
                            val httpPort = listOf(80, 8080, 8000, 8008, 443, 8443).firstOrNull { it in ports }
                            val http = httpPort?.let { Probes.http(host, it, https = it == 443 || it == 8443) }
                            val n = perHostDone.incrementAndGet()
                            _state.update { s -> s.copy(progress = 0.6f + 0.35f * n / hostList.size.coerceAtLeast(1)) }
                            host to PerHost(ports, nb, rdns, http)
                        }
                    }.awaitAll().toMap()

                    val mdns = mdnsJob.await()
                    val ssdp = ssdpJob.await()

                    // Devices that only answered mDNS/SSDP.
                    (mdns.keys + ssdp.keys).filter { it !in alive && it != ip && subnet.contains(it) }.forEach { alive[it] = null }
                    val arpLate = withContext(io) { ArpTable.read() }.ifEmpty { arp }

                    _state.update { it.copy(phase = "Classifying", progress = 0.97f, found = alive.size + 1) }
                    for (host in alive.keys.toList()) {
                        val ph = perHost[host]
                        val mac = arpLate[host] ?: ph?.netbios?.mac
                        val fp = Fingerprint(
                            ip = host,
                            mac = mac,
                            vendor = oui.vendorFor(mac),
                            reverseDns = ph?.rdns,
                            mdns = mdns[host],
                            upnp = ssdp[host],
                            netbios = ph?.netbios,
                            http = ph?.http,
                            openPorts = ph?.ports.orEmpty(),
                            isGateway = host == gateway,
                        )
                        save(networkId, fp, DeviceClassifier.classify(fp), alive[host], startedAt)
                    }
                    // Self, with whatever mDNS knows about us.
                    val selfFp = Fingerprint(
                        ip = ip, mac = snap.localMac, mdns = mdns[ip], isSelf = true,
                        selfBrand = Build.MANUFACTURER.replaceFirstChar { it.uppercase() },
                        selfModel = Build.MODEL,
                    )
                    save(networkId, selfFp, DeviceClassifier.classify(selfFp).copy(name = "This device (${Build.MODEL})"), 0, startedAt)
                }
            } finally {
                runCatching { lock.release() }
            }

            repository.markOffline(networkId, startedAt)
            val finished = System.currentTimeMillis()
            repository.saveNetwork(
                NetworkEntity(networkId, snap.ssid, snap.bssid, gateway ?: "", subnet.cidr, startedAt, finished, finished - startedAt)
            )
        } finally {
            pool.shutdownNow()
        }
    }

    private data class PerHost(val ports: Set<Int>, val netbios: NetBiosInfo?, val rdns: String?, val http: Probes.HttpInfo?)

    /** Returns latency in ms (or -1 if alive but unmeasured), null if the host looks offline. */
    private fun discover(host: String): Int? {
        // Nudge the host with a NetBIOS packet: fills the ARP cache even if it ignores everything else.
        runCatching {
            java.net.DatagramSocket().use { s ->
                val b = ByteArray(50)
                s.send(java.net.DatagramPacket(b, b.size, java.net.InetAddress.getByName(host), 137))
            }
        }
        Probes.icmp(host, 400)?.let { return it }
        for (port in Ports.discovery) {
            val start = System.nanoTime()
            when (Probes.tcp(host, port, 220)) {
                TcpResult.OPEN, TcpResult.REFUSED -> return ((System.nanoTime() - start) / 1_000_000).toInt()
                TcpResult.TIMEOUT -> Unit
            }
        }
        // Second, slower ICMP chance for sleepy phones.
        return Probes.icmp(host, 900)
    }

    private suspend fun fingerprintPorts(host: String): Set<Int> = coroutineScope {
        Ports.fingerprint.map { port -> async { port to Probes.tcp(host, port, 450) } }
            .awaitAll().filter { it.second == TcpResult.OPEN }.map { it.first }.toSet()
    }

    /** Full port scan for the details screen. */
    suspend fun deepScan(host: String, onProgress: (Float) -> Unit): List<Int> {
        val pool = Executors.newFixedThreadPool(64)
        val io = pool.asCoroutineDispatcher()
        try {
            val done = AtomicInteger()
            val ports = Ports.deep
            return coroutineScope {
                ports.map { port ->
                    async(io) {
                        val r = Probes.tcp(host, port, 700)
                        onProgress(done.incrementAndGet().toFloat() / ports.size)
                        port.takeIf { r == TcpResult.OPEN }
                    }
                }.awaitAll().filterNotNull()
            }
        } finally {
            pool.shutdownNow()
        }
    }

    private suspend fun saveBasic(networkId: String, ip: String, isSelf: Boolean, isGateway: Boolean, latency: Int?, now: Long, mac: String?) {
        repository.saveScanned(
            DeviceEntity(
                id = DeviceRepository.ipKey(networkId, ip),
                networkId = networkId,
                ip = ip,
                mac = null,
                macRandomized = mac?.let { OuiDatabase.isRandomized(it) } ?: false,
                isGateway = isGateway,
                isSelf = isSelf,
                isOnline = true,
                latencyMs = latency,
                deviceType = when {
                    isSelf -> "PHONE"
                    isGateway -> "ROUTER"
                    else -> "UNKNOWN"
                },
                confidence = if (isSelf || isGateway) 60 else 0,
                friendlyName = if (isSelf) "This device (${Build.MODEL})" else null,
                firstSeen = now,
                lastSeen = System.currentTimeMillis(),
            )
        )
    }

    private suspend fun save(networkId: String, fp: Fingerprint, c: Classification, latency: Int?, now: Long) {
        val usableMac = fp.mac?.takeUnless { it == "02:00:00:00:00:00" }
        repository.saveScanned(
            DeviceEntity(
                id = if (usableMac != null) DeviceRepository.macKey(networkId, usableMac) else DeviceRepository.ipKey(networkId, fp.ip),
                networkId = networkId,
                ip = fp.ip,
                mac = usableMac,
                macRandomized = usableMac?.let { OuiDatabase.isRandomized(it) } ?: false,
                vendor = Untrusted.text(fp.vendor),
                hostname = Untrusted.text(c.hostname),
                netbiosName = Untrusted.text(fp.netbios?.name),
                friendlyName = Untrusted.text(c.name),
                brand = Untrusted.text(c.brand),
                model = Untrusted.text(c.model),
                os = Untrusted.text(c.os),
                deviceType = c.type.name,
                confidence = c.confidence,
                services = c.services.mapNotNull { Untrusted.text(it.replace(',', ' ')) }.distinct().take(40).joinToString(","),
                openPorts = fp.openPorts.sorted().joinToString(","),
                // Every device-supplied string is cleaned (control/bidi characters, length) before it is stored.
                evidence = c.evidence.take(40).joinToString("\n") { "${Untrusted.text(it.first, 40).orEmpty()}\t${Untrusted.text(it.second, 200).orEmpty()}" },
                latencyMs = latency,
                isGateway = fp.isGateway,
                isSelf = fp.isSelf,
                isOnline = true,
                firstSeen = now,
                lastSeen = System.currentTimeMillis(),
            )
        )
    }
}
