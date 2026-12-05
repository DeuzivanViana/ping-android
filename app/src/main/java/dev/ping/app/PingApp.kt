package dev.ping.app

import android.app.Application
import dev.ping.app.data.DeviceRepository
import dev.ping.app.data.db.PingDatabase
import dev.ping.app.net.NetworkInfoProvider
import dev.ping.app.net.OuiDatabase
import dev.ping.app.net.scan.ScanController
import dev.ping.app.net.speed.LiveMonitor
import dev.ping.app.net.speed.SpeedTester
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Tiny manual dependency container; one instance for the whole process. */
class PingApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

class AppContainer(app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val database = PingDatabase.create(app)
    val oui = OuiDatabase(app)
    val networkInfo = NetworkInfoProvider(app)
    val repository = DeviceRepository(database)
    val scanController = ScanController(app, networkInfo, oui, repository, appScope)
    val speedTester = SpeedTester(repository, networkInfo, appScope)
    val liveMonitor = LiveMonitor(networkInfo, appScope)
}
