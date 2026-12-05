package dev.ping.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import dev.ping.app.data.DemoData
import dev.ping.app.ui.PingRoot
import dev.ping.app.ui.theme.PingTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /** Screen requested through the launch intent (`-e screen devices`), used for deep links and screenshots. */
    private val requestedScreen = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        setContent {
            PingTheme {
                PingRoot(requestedScreen.value) { requestedScreen.value = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val container = (application as PingApp).container
        if (BuildConfig.DEBUG && intent.getBooleanExtra("demo", false)) {
            lifecycleScope.launch(Dispatchers.IO) {
                DemoData.seed(container.repository, container.networkInfo.snapshot())
            }
        }
        // The activity is exported (it is the launcher), so any app could send these extras. Starting a
        // speed test downloads data, so that hook only exists in debug builds (used for screenshots).
        if (BuildConfig.DEBUG && intent.getBooleanExtra("speedtest", false)) container.speedTester.start()
        intent.getStringExtra("screen")?.takeIf { it.length <= 16 }?.let { requestedScreen.value = it }
    }
}
