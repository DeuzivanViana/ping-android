package dev.ping.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.ping.app.PingApp
import dev.ping.app.data.db.DeviceEntity
import dev.ping.app.data.db.NetworkEntity
import dev.ping.app.net.WifiSnapshot
import dev.ping.app.net.scan.Probes
import dev.ping.app.net.speed.ServerMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Application.container get() = (this as PingApp).container

enum class DeviceFilter(val label: String) { ALL("All"), ONLINE("Online"), OFFLINE("Offline"), FAVORITES("Favorites") }

/** Shared state for the dashboard and the devices list. */
@OptIn(ExperimentalCoroutinesApi::class)
class NetworkViewModel(app: Application) : AndroidViewModel(app) {
    private val c = app.container

    val scan = c.scanController.state
    val live = c.liveMonitor.samples

    private val _wifi = MutableStateFlow(c.networkInfo.snapshot())
    val wifi: StateFlow<WifiSnapshot> = _wifi.asStateFlow()

    private val networkId = MutableStateFlow(_wifi.value.networkId)

    val network: StateFlow<NetworkEntity?> = networkId.flatMapLatest { id ->
        if (id == null) flowOf(null) else c.repository.observeNetwork(id)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val devices: StateFlow<List<DeviceEntity>> = networkId.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else c.repository.observeDevices(id)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filter = MutableStateFlow(DeviceFilter.ALL)
    val query = MutableStateFlow("")

    val filteredDevices: StateFlow<List<DeviceEntity>> = combine(devices, filter, query) { list, f, q ->
        list.filter { d ->
            when (f) {
                DeviceFilter.ALL -> true
                DeviceFilter.ONLINE -> d.isOnline
                DeviceFilter.OFFLINE -> !d.isOnline
                DeviceFilter.FAVORITES -> d.isFavorite
            }
        }.filter { d ->
            q.isBlank() || listOfNotNull(d.customName, d.friendlyName, d.hostname, d.ip, d.mac, d.vendor, d.brand, d.model, d.deviceType)
                .any { it.contains(q.trim(), ignoreCase = true) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _publicInfo = MutableStateFlow<ServerMeta?>(null)
    val publicInfo: StateFlow<ServerMeta?> = _publicInfo.asStateFlow()

    init {
        viewModelScope.launch {
            scan.map { it.running }.distinctUntilChanged().filter { !it }.collect { refresh() }
        }
        loadPublicInfo()
    }

    /** Called by the UI (lifecycle-aware) with each live sample, keeps Wi-Fi info fresh. */
    fun onLiveWifi(w: WifiSnapshot, isPlaceholder: Boolean) {
        if (isPlaceholder) return
        _wifi.value = w
        w.networkId?.let { networkId.value = it }
    }

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            val s = c.networkInfo.snapshot()
            _wifi.value = s
            s.networkId?.let { networkId.value = it }
        }
    }

    fun loadPublicInfo() {
        viewModelScope.launch {
            _publicInfo.value = runCatching { c.speedTester.fetchMeta() }.getOrNull() ?: _publicInfo.value
        }
    }

    fun startScan() {
        refresh()
        c.scanController.start()
    }

    fun stopScan() = c.scanController.cancel()

    fun forgetOffline() {
        val id = networkId.value ?: return
        viewModelScope.launch { c.repository.forgetOffline(id) }
    }
}

data class PingTestState(
    val running: Boolean = false,
    val samples: List<Float> = emptyList(),
    val lost: Int = 0,
    val sent: Int = 0,
)

data class DeepScanState(val running: Boolean = false, val progress: Float = 0f, val ports: List<Int>? = null)

class DeviceViewModel(app: Application, private val deviceId: String) : AndroidViewModel(app) {
    private val c = app.container

    val device: StateFlow<DeviceEntity?> = c.repository.observeDevice(deviceId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _ping = MutableStateFlow(PingTestState())
    val ping: StateFlow<PingTestState> = _ping.asStateFlow()
    private var pingJob: Job? = null

    private val _deep = MutableStateFlow(DeepScanState())
    val deep: StateFlow<DeepScanState> = _deep.asStateFlow()

    fun rename(name: String) = viewModelScope.launch { c.repository.rename(deviceId, name) }
    fun setType(type: String?) = viewModelScope.launch { c.repository.setCustomType(deviceId, type) }
    fun toggleFavorite() = viewModelScope.launch { device.value?.let { c.repository.setFavorite(deviceId, !it.isFavorite) } }
    fun setNotes(notes: String) = viewModelScope.launch { c.repository.setNotes(deviceId, notes) }
    fun forget(onDone: () -> Unit) = viewModelScope.launch { c.repository.forget(deviceId); onDone() }

    fun startPing() {
        val ip = device.value?.ip ?: return
        pingJob?.cancel()
        pingJob = viewModelScope.launch(Dispatchers.IO) {
            _ping.value = PingTestState(running = true)
            repeat(20) {
                val rtt = Probes.ping(ip, 1000)
                _ping.update { s ->
                    s.copy(
                        samples = if (rtt != null) s.samples + rtt.toFloat() else s.samples,
                        lost = s.lost + if (rtt == null) 1 else 0,
                        sent = s.sent + 1,
                    )
                }
                delay(300)
            }
            _ping.update { it.copy(running = false) }
        }
    }

    fun deepScan() {
        val ip = device.value?.ip ?: return
        if (_deep.value.running) return
        viewModelScope.launch {
            _deep.value = DeepScanState(running = true)
            val ports = withContext(Dispatchers.IO) {
                c.scanController.deepScan(ip) { p -> _deep.update { it.copy(progress = p) } }
            }
            c.repository.setOpenPorts(deviceId, ports)
            _deep.value = DeepScanState(running = false, progress = 1f, ports = ports)
        }
    }
}

class SpeedViewModel(app: Application) : AndroidViewModel(app) {
    private val c = app.container
    val state = c.speedTester.state
    val history = c.repository.observeSpeedTests().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun start() = c.speedTester.start()
    fun cancel() = c.speedTester.cancel()
    fun clearHistory() = viewModelScope.launch { c.repository.clearSpeedTests() }
}
