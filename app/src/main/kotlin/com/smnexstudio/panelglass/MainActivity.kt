package com.smnexstudio.panelglass

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import com.smnexstudio.panelglass.core.ui.NavRail
import com.smnexstudio.panelglass.core.ui.widthClass
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity

import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.smnexstudio.panelglass.core.ui.R as UiR
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.smnexstudio.panelglass.core.ui.NavTab
import com.smnexstudio.panelglass.core.ui.PillNavBar
import com.smnexstudio.panelglass.feature.read.ReadLibraryScreen
import com.smnexstudio.panelglass.feature.read.ReadViewerScreen
import com.smnexstudio.panelglass.feature.settings.SettingsScreen
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import com.smnexstudio.panelglass.core.ui.AppLocale
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.smnexstudio.panelglass.core.ui.PanelglassTheme
import dagger.hilt.android.AndroidEntryPoint

import androidx.compose.runtime.collectAsState
import com.smnexstudio.panelglass.core.data.prefs.SettingsRepository
import com.smnexstudio.panelglass.core.data.update.AppUpdates
import com.smnexstudio.panelglass.core.model.Settings
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var settingsRepo: SettingsRepository
    @Inject lateinit var updates: AppUpdates
    private var startUrl by mutableStateOf<String?>(null)
    private var startEngine by mutableStateOf<String?>(null)
    private var startExtras by mutableStateOf<LaunchExtras?>(null)

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppLocale.reapplyDefault(this)
    }





    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        startUrl = intent?.getStringExtra("url") ?: intent?.dataString
        startEngine = scriptedExtra(intent) { it.getStringExtra("engine") }
        startExtras = scriptedExtra(intent) { LaunchExtras.of(it) }
        setContent {
            val settings by settingsRepo.settings.collectAsState(initial = Settings())
            PanelglassTheme(theme = settings.appTheme) {
                PanelglassMain(startUrl, startEngine, startExtras)
                val update by updates.state.collectAsState()
                UpdateHost(update, updates)
            }
        }
        window.decorView.post { updates.checkOnStart() }
    }

    override fun onDestroy() {
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val url = intent.getStringExtra("url") ?: intent.dataString
        if (!url.isNullOrBlank()) {
            startUrl = url
            startEngine = scriptedExtra(intent) { it.getStringExtra("engine") }
            startExtras = scriptedExtra(intent) { LaunchExtras.of(it) }
        }
    }

    /**
     * The activity is exported, so any app can start it: in a release build the scripted-run extras are ignored,
     * or another app could switch the saved engine and auto-start a paid provider on a page of its choosing.
     */
    private fun <T> scriptedExtra(intent: Intent?, read: (Intent) -> T?): T? =
        if (intent != null && (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) read(intent) else null
}



private object Routes {
    const val READ = "read"
    const val READ_VIEWER = "read/viewer/{docId}"
    fun readViewer(docId: Long) = "read/viewer/$docId"
    /** `key` names a provider whose key dialog should open on arrival. */
    const val SETTINGS = "settings?key={key}"
    fun settings(keyFor: String? = null) = "settings" + (if (!keyFor.isNullOrBlank()) "?key=" + Uri.encode(keyFor) else "")
}

/** Scripted-run extras on the launch intent: `src`/`tgt` (`Lang` names) and `start` (auto-Start). Session only. */
data class LaunchExtras(val src: String?, val tgt: String?, val start: Boolean) {
    /** Whether the launch carried any of them (a scripted adb run), not just an empty set. */
    val any: Boolean get() = src != null || tgt != null || start

    companion object {
        fun of(intent: Intent?) = LaunchExtras(
            intent?.getStringExtra("src"), intent?.getStringExtra("tgt"), intent?.getBooleanExtra("start", false) == true,
        )
    }
}

@Composable
private fun PanelglassMain(startUrl: String? = null, startEngine: String? = null, startExtras: LaunchExtras? = null) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    // The tab list screens keep the bar; full-screen viewers take the full height.
    val showBar = route != null && !route.startsWith("read/viewer")

    // Phones keep the bottom pill bar; tablets, laptops and Chromebook windows get the rail on the left instead.
    val wide = widthClass().wide
    val tabs = listOf(
        NavTab(Routes.READ, stringResource(UiR.string.nav_read), Icons.AutoMirrored.Filled.MenuBook),
        NavTab("settings", stringResource(UiR.string.nav_settings), Icons.Filled.Settings),
    )
    val selectedTab = when {
        route?.startsWith(Routes.READ) == true -> Routes.READ
        else -> route?.substringBefore('?')
    }
    val onTab: (String) -> Unit = { r ->
        // A tab whose screens are already under this one (Settings opened from a Studio chapter's "Change") is gone
        // back to, where it was: the usual tab switch would save that very stack away and leave Settings in place.
        val below = nav.currentBackStack.value.dropLast(1).lastOrNull { e -> e.destination.route?.let { it == r || it.startsWith("$r/") } == true }
        if (below != null && route?.startsWith(r) != true) nav.popBackStack(below.destination.id, inclusive = false)
        else nav.navigate(if (r == "settings") Routes.settings() else r) { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true }
    }

    Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AnimatedVisibility(
            visible = showBar && wide,
            enter = slideInHorizontally(initialOffsetX = { -it }, animationSpec = tween(250)) + fadeIn(animationSpec = tween(250)),
            exit = slideOutHorizontally(targetOffsetX = { -it }, animationSpec = tween(200)) + fadeOut(animationSpec = tween(200)),
        ) {
            NavRail(tabs, selectedTab, onTab)
        }
        Scaffold(
            modifier = Modifier.weight(1f),
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                AnimatedVisibility(
                    visible = showBar && !wide,
                    enter = slideInVertically(initialOffsetY = { it }, animationSpec = tween(250)) + fadeIn(animationSpec = tween(250)),
                    exit = slideOutVertically(targetOffsetY = { it }, animationSpec = tween(200)) + fadeOut(animationSpec = tween(200)),
                ) {
                    PillNavBar(tabs = tabs, selected = selectedTab, onSelect = onTab)
                }
            },
        ) { padding ->
            // Only the tab screens sit above the pill bar. The reader pads its own bottom bar for the nav bar, and
            // padding the whole host would resize the WebView (a full page relayout) when the pill bar finishes sliding out.
            val tabPadding = Modifier.statusBarsPadding().padding(bottom = padding.calculateBottomPadding())
            NavHost(
                nav, startDestination = Routes.READ,
                modifier = Modifier.fillMaxSize(),
                enterTransition = { fadeIn(animationSpec = tween(220)) },
                exitTransition = { fadeOut(animationSpec = tween(180)) },
                popEnterTransition = { fadeIn(animationSpec = tween(220)) },
                popExitTransition = { fadeOut(animationSpec = tween(180)) },
            ) {
                composable(Routes.READ) {
                    Column(tabPadding) {
                        ReadLibraryScreen(onOpenDocument = { nav.navigate(Routes.readViewer(it)) })
                    }
                }
                composable(
                    Routes.READ_VIEWER,
                    arguments = listOf(navArgument("docId") { type = NavType.StringType }),
                ) {
                    ReadViewerScreen(onBack = { nav.popBackStack() })
                }
                composable(Routes.SETTINGS, arguments = listOf(navArgument("key") { type = NavType.StringType; defaultValue = "" })) { entry ->
                    val keyFor = entry.arguments?.getString("key").orEmpty().ifBlank { null }
                    Column(tabPadding) { SettingsScreen() }
                }
            }
        }
    }
}
