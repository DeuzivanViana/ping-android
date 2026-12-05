package dev.ping.app.net.speed

import dev.ping.app.data.DeviceRepository
import dev.ping.app.data.db.SpeedTestEntity
import dev.ping.app.net.NetworkInfoProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.random.Random

enum class SpeedPhase { IDLE, LATENCY, DOWNLOAD, UPLOAD, DONE, ERROR }

data class ServerMeta(
    val publicIp: String?,
    val isp: String?,
    val asn: String?,
    val city: String?,
    val country: String?,
    val colo: String?,
)

data class SpeedState(
    val phase: SpeedPhase = SpeedPhase.IDLE,
    val progress: Float = 0f,
    val currentMbps: Double = 0.0,
    val pingMs: Double? = null,
    val jitterMs: Double? = null,
    val downloadMbps: Double? = null,
    val uploadMbps: Double? = null,
    val downloadSamples: List<Float> = emptyList(),
    val uploadSamples: List<Float> = emptyList(),
    val meta: ServerMeta? = null,
    val error: String? = null,
) {
    val running: Boolean get() = phase == SpeedPhase.LATENCY || phase == SpeedPhase.DOWNLOAD || phase == SpeedPhase.UPLOAD
}

/** Internet speed test against Cloudflare's public speed test endpoints. */
class SpeedTester(
    private val repository: DeviceRepository,
    private val networkInfo: NetworkInfoProvider,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(SpeedState())
    val state: StateFlow<SpeedState> = _state.asStateFlow()
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            _state.value = SpeedState(phase = SpeedPhase.LATENCY)
            try {
                val meta = runCatching { fetchMeta() }.getOrNull()
                _state.update { it.copy(meta = meta) }

                val (ping, jitter) = measureLatency()
                _state.update { it.copy(pingMs = ping, jitterMs = jitter, phase = SpeedPhase.DOWNLOAD, progress = 0f) }

                val down = measureThroughput(upload = false)
                _state.update { it.copy(downloadMbps = down, phase = SpeedPhase.UPLOAD, progress = 0f, currentMbps = 0.0) }

                val up = measureThroughput(upload = true)
                _state.update { it.copy(uploadMbps = up, phase = SpeedPhase.DONE, progress = 1f, currentMbps = 0.0) }

                val snap = networkInfo.snapshot()
                repository.saveSpeedTest(
                    SpeedTestEntity(
                        timestamp = System.currentTimeMillis(),
                        networkId = snap.networkId,
                        ssid = snap.ssid,
                        downloadMbps = down,
                        uploadMbps = up,
                        pingMs = ping,
                        jitterMs = jitter,
                        server = meta?.colo?.let { "Cloudflare $it" },
                    )
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                _state.update { it.copy(phase = SpeedPhase.IDLE, currentMbps = 0.0) }
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        phase = SpeedPhase.ERROR,
                        error = when (e) {
                            is java.net.SocketTimeoutException -> "The connection timed out. Try again."
                            is java.net.UnknownHostException -> "No internet connection."
                            else -> e.message ?: "Speed test failed"
                        },
                        currentMbps = 0.0,
                    )
                }
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    suspend fun fetchMeta(): ServerMeta = withContext(Dispatchers.IO) {
        val conn = open("$BASE/meta")
        val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        conn.disconnect()
        ServerMeta(
            publicIp = json.optString("clientIp").ifBlank { null },
            isp = json.optString("asOrganization").ifBlank { null },
            asn = json.optInt("asn").takeIf { it > 0 }?.let { "AS$it" },
            city = json.optString("city").ifBlank { null },
            country = json.optString("country").ifBlank { null },
            colo = json.optString("colo").ifBlank { null },
        )
    }

    /** Median round-trip of small requests. Individual timeouts are tolerated; only a fully failed run is an error. */
    private fun measureLatency(): Pair<Double, Double> {
        val samples = ArrayList<Double>()
        var failures = 0
        repeat(14) { i ->
            runCatching {
                val start = System.nanoTime()
                val conn = open("$BASE/__down?bytes=0")
                conn.inputStream.use { it.readBytes() }
                // Keep-alive reuses the TLS connection, so the first two (handshake) samples are skipped.
                val ms = (System.nanoTime() - start) / 1_000_000.0
                if (i > 1) samples += ms
            }.onFailure { failures++ }
            _state.update { it.copy(progress = (i + 1) / 14f) }
        }
        if (samples.isEmpty()) {
            throw IllegalStateException(if (failures > 0) "Could not reach the speed test server. Check your internet connection." else "No latency samples")
        }
        val sorted = samples.sorted()
        val median = sorted[sorted.size / 2]
        val jitter = if (samples.size > 1) samples.zipWithNext { a, b -> abs(a - b) }.average() else 0.0
        return median to jitter
    }

    /** Runs parallel streams for a fixed time and returns the steady-state Mbps (first 25% discarded as ramp-up). */
    private suspend fun measureThroughput(upload: Boolean): Double = withContext(Dispatchers.IO) {
        val total = AtomicLong()
        val durationMs = if (upload) 8_000L else 10_000L
        val streams = if (upload) 3 else 5
        val start = System.currentTimeMillis()
        val deadline = start + durationMs
        val samples = ArrayList<Float>()
        val workers = (0 until streams).map {
            launch {
                while (isActive && System.currentTimeMillis() < deadline) {
                    runCatching { if (upload) uploadOnce(total, deadline) else downloadOnce(total, deadline) }
                        .onFailure { delay(200) }
                }
            }
        }
        var lastBytes = 0L
        var lastTime = start
        var steadyStartBytes = -1L
        var steadyStartTime = 0L
        while (System.currentTimeMillis() < deadline) {
            delay(250)
            val now = System.currentTimeMillis()
            val bytes = total.get()
            val mbps = (bytes - lastBytes) * 8.0 / ((now - lastTime).coerceAtLeast(1) / 1000.0) / 1_000_000.0
            lastBytes = bytes; lastTime = now
            // Smooth a little for a nicer live gauge.
            val smoothed = if (samples.isEmpty()) mbps else samples.last() * 0.6 + mbps * 0.4
            samples += smoothed.toFloat()
            if (steadyStartBytes < 0 && now - start >= durationMs / 4) {
                steadyStartBytes = bytes; steadyStartTime = now
            }
            _state.update {
                if (upload) it.copy(currentMbps = smoothed, uploadSamples = samples.toList(), progress = (now - start).toFloat() / durationMs)
                else it.copy(currentMbps = smoothed, downloadSamples = samples.toList(), progress = (now - start).toFloat() / durationMs)
            }
        }
        workers.forEach { it.cancel() }
        val endBytes = total.get()
        val endTime = System.currentTimeMillis()
        if (steadyStartBytes < 0) {
            steadyStartBytes = 0; steadyStartTime = start
        }
        (endBytes - steadyStartBytes) * 8.0 / ((endTime - steadyStartTime).coerceAtLeast(1) / 1000.0) / 1_000_000.0
    }

    private fun downloadOnce(total: AtomicLong, deadline: Long) {
        val conn = open("$BASE/__down?bytes=50000000")
        try {
            conn.inputStream.use { input ->
                val buf = ByteArray(64 * 1024)
                while (System.currentTimeMillis() < deadline) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total.addAndGet(n.toLong())
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun uploadOnce(total: AtomicLong, deadline: Long) {
        val size = 4 * 1024 * 1024
        val chunk = ByteArray(64 * 1024).also { Random.nextBytes(it) }
        val conn = open("$BASE/__up").apply {
            requestMethod = "POST"
            doOutput = true
            setFixedLengthStreamingMode(size)
            setRequestProperty("Content-Type", "application/octet-stream")
        }
        try {
            conn.outputStream.use { out ->
                var sent = 0
                while (sent < size) {
                    if (System.currentTimeMillis() >= deadline) return
                    val n = minOf(chunk.size, size - sent)
                    out.write(chunk, 0, n)
                    sent += n
                    total.addAndGet(n.toLong())
                }
            }
            conn.responseCode
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8000
        readTimeout = 15000
        useCaches = false
        setRequestProperty("User-Agent", "Ping-Android/1.0")
    }

    companion object {
        private const val BASE = "https://speed.cloudflare.com"
    }
}
