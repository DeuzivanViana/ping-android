package dev.ping.app.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.ping.app.ui.screens.DeviceDetailScreen
import dev.ping.app.ui.screens.DevicesScreen
import dev.ping.app.ui.screens.HomeScreen
import dev.ping.app.ui.screens.NerdScreen
import dev.ping.app.ui.screens.SpeedScreen
import dev.ping.app.ui.theme.Mono

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    Home("home", "Network", Icons.Rounded.Radar),
    Devices("devices", "Devices", Icons.Rounded.Devices),
    Speed("speed", "Speed", Icons.Rounded.Speed),
    Nerd("nerd", "Nerd", Icons.Rounded.Insights),
}

@Composable
fun PingRoot(requestedScreen: String? = null, onScreenHandled: () -> Unit = {}) {
    val context = LocalContext.current
    val nav = rememberNavController()
    val networkVm: NetworkViewModel = viewModel()

    // Location permission is what Android requires to reveal the Wi-Fi name.
    var hasLocation by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        hasLocation = result.values.any { it }
        networkVm.refresh()
    }
    val requestLocation = {
        permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    LaunchedEffect(Unit) { if (!hasLocation) requestLocation() }

    // Live samples only flow while the app is visible.
    val live by networkVm.live.collectAsStateWithLifecycle()
    LaunchedEffect(live) { networkVm.onLiveWifi(live.wifi, isPlaceholder = live.rxBps.isEmpty() && !live.wifi.connected) }

    // Deep link: "home", "devices", "speed", "nerd" or "device" (opens the first online device).
    val knownDevices by networkVm.devices.collectAsStateWithLifecycle()
    LaunchedEffect(requestedScreen, knownDevices.isNotEmpty()) {
        val screen = requestedScreen ?: return@LaunchedEffect
        if (screen == "device") {
            val target = knownDevices.firstOrNull { it.isOnline && !it.isSelf && !it.isGateway } ?: knownDevices.firstOrNull() ?: return@LaunchedEffect
            nav.navigate("device/${Uri.encode(target.id)}")
            onScreenHandled()
        } else Tab.entries.firstOrNull { it.route == screen }?.let { tab ->
            nav.navigate(tab.route) {
                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
            }
            onScreenHandled()
        }
    }

    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showBar = Tab.entries.any { it.route == currentRoute }

    Scaffold(
        containerColor = Mono.Black,
        bottomBar = {
            if (showBar) {
                NavigationBar(containerColor = Mono.Ink, tonalElevation = androidx.compose.ui.unit.Dp(0f)) {
                    Tab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Mono.Black,
                                selectedTextColor = Mono.Snow,
                                indicatorColor = Mono.White,
                                unselectedIconColor = Mono.Steel,
                                unselectedTextColor = Mono.Steel,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(bottom = if (showBar) padding.calculateBottomPadding() else androidx.compose.ui.unit.Dp(0f))) {
            NavHost(
                nav,
                startDestination = Tab.Home.route,
                enterTransition = { fadeIn() },
                exitTransition = { fadeOut() },
            ) {
                val openDevice: (String) -> Unit = { id -> nav.navigate("device/${Uri.encode(id)}") }
                composable(Tab.Home.route) {
                    HomeScreen(
                        vm = networkVm,
                        hasLocation = hasLocation,
                        onRequestLocation = requestLocation,
                        onOpenDevice = openDevice,
                        onSeeAll = { nav.navigate(Tab.Devices.route) },
                    )
                }
                composable(Tab.Devices.route) { DevicesScreen(networkVm, openDevice) }
                composable(Tab.Speed.route) { SpeedScreen(viewModel()) }
                composable(Tab.Nerd.route) { NerdScreen(networkVm, hasLocation, requestLocation) }
                composable(
                    "device/{id}",
                    arguments = listOf(navArgument("id") { type = NavType.StringType }),
                ) { entry ->
                    val id = Uri.decode(entry.arguments?.getString("id").orEmpty())
                    val app = LocalContext.current.applicationContext as Application
                    val vm: DeviceViewModel = viewModel(key = id) { DeviceViewModel(app, id) }
                    DeviceDetailScreen(vm, onBack = { nav.popBackStack() })
                }
            }
        }
    }
}
