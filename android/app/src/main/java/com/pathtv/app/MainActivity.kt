package com.pathtv.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.pathtv.app.data.Channel
import com.pathtv.app.ui.ChannelsScreen
import com.pathtv.app.ui.CountriesScreen
import com.pathtv.app.ui.Emerald
import com.pathtv.app.ui.MainViewModel
import com.pathtv.app.ui.PathTheme
import com.pathtv.app.ui.RecordingsScreen
import com.pathtv.app.ui.SavedScreen
import com.pathtv.app.ui.SearchScreen
import com.pathtv.app.ui.Surface1

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("countries", "الدول", Icons.Filled.Public),
    Tab("favorites", "المفضلة", Icons.Filled.Star),
    Tab("recent", "مؤخراً", Icons.Filled.History),
    Tab("recordings", "تسجيلاتي", Icons.Filled.VideoLibrary),
    Tab("search", "بحث", Icons.Filled.Search),
)

class MainActivity : ComponentActivity() {
    // Tab to open, e.g. "recordings" when coming from a recording notification.
    private val requestedTab = mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        requestedTab.value = intent.getStringExtra(EXTRA_TAB)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedTab.value = intent.getStringExtra(EXTRA_TAB)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(0xFF121826.toInt()),
        )
        setContent {
            PathTheme {
                val vm: MainViewModel = viewModel()
                val nav = rememberNavController()
                val entry by nav.currentBackStackEntryAsState()
                val favorites by vm.library.favorites.collectAsState()
                val recent by vm.library.recent.collectAsState()
                val tabRequest by requestedTab

                val openTab: (String) -> Unit = { route ->
                    nav.navigate(route) {
                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
                LaunchedEffect(tabRequest) {
                    tabRequest?.let { openTab(it); requestedTab.value = null }
                }

                val play: (Channel) -> Unit = { ch ->
                    vm.library.addRecent(ch)
                    startActivity(PlayerActivity.intent(this@MainActivity, ch))
                }

                Scaffold(
                    bottomBar = {
                        NavigationBar(containerColor = Surface1) {
                            tabs.forEach { tab ->
                                val selected = entry?.destination?.hierarchy?.any { it.route == tab.route } == true ||
                                    (tab.route == "countries" && entry?.destination?.route?.startsWith("channels") == true)
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { openTab(tab.route) },
                                    icon = { Icon(tab.icon, null) },
                                    label = { Text(tab.label, maxLines = 1) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = Color.Black,
                                        indicatorColor = Emerald,
                                        selectedTextColor = Emerald,
                                    ),
                                )
                            }
                        }
                    },
                ) { padding ->
                    NavHost(nav, startDestination = "countries", modifier = Modifier.padding(padding)) {
                        composable("countries") {
                            CountriesScreen(vm) { c -> nav.navigate("channels/${c.code}") }
                        }
                        composable("channels/{code}") { e ->
                            ChannelsScreen(vm, e.arguments?.getString("code") ?: "", onBack = { nav.popBackStack() }, onPlay = play)
                        }
                        composable("favorites") {
                            SavedScreen("المفضلة", favorites, "لم تضف أي قناة للمفضلة بعد.\nاضغط ☆ على أي قناة.", vm, play)
                        }
                        composable("recent") {
                            SavedScreen("شوهدت مؤخراً", recent, "لم تشاهد أي قناة بعد.", vm, play)
                        }
                        composable("recordings") { RecordingsScreen() }
                        composable("search") { SearchScreen(vm, play) }
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_TAB = "tab"
    }
}
