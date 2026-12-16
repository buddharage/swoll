package com.swoll.app

import android.os.Bundle
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.unit.IntOffset
import androidx.navigation.NavBackStackEntry
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.filled.Face
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import com.swoll.app.coach.CoachRepository
import com.swoll.app.ui.coach.CoachChat
import com.swoll.app.ui.coach.WORKOUT_PROMPTS
import com.swoll.app.ui.onboarding.OnboardingChatScreen
import com.swoll.app.ui.progress.ProgressScreen
import com.swoll.app.ui.settings.SyncScreen
import com.swoll.app.ui.settings.ApiKeyScreen
import com.swoll.app.ui.settings.CreditsScreen
import com.swoll.app.ui.settings.SettingsScreen
import com.swoll.app.ui.theme.SwollTheme
import com.swoll.app.ui.today.TodayScreen
import com.swoll.app.ui.workout.WorkoutDetailScreen
import com.swoll.app.ui.workout.WorkoutScreen

object Routes {
    const val TODAY = "today"
    const val WORKOUT = "workout"
    const val SUMMARY = "summary"
    const val PROGRESS = "progress"
    const val SETTINGS = "settings"
    const val API_KEY = "settings/api-key"
    const val CREDITS = "settings/credits"
    const val ONBOARDING = "onboarding"
    const val SYNC = "settings/sync"
    const val HISTORY = "history/{id}"
    fun history(id: String) = "history/$id"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { SwollTheme { SwollNav() } }
    }
}

private data class Tab(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val TABS = listOf(
    Tab(Routes.TODAY, "Today", Icons.Default.Home),
    Tab(Routes.PROGRESS, "Progress", Icons.Default.ShowChart),
    Tab(Routes.SETTINGS, "Settings", Icons.Default.Settings),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwollNav() {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val app = LocalContext.current.applicationContext as SwollApp
    var coachOpen by remember { mutableStateOf(false) }
    DisposableEffect(nav) {
        app.container.coach.actions.navigate = { target ->
            app.appScope.launch(kotlinx.coroutines.Dispatchers.Main) {
                coachOpen = false
                nav.navigate(target) { launchSingleTop = true }
            }
        }
        onDispose { app.container.coach.actions.navigate = {} }
    }
    // Every exercise done ends the workout, however it got there (a logged set, a skip, Coach, or an MCP edit synced in)
    // and whatever screen is open. finishWorkout shows the summary and closes Coach.
    LaunchedEffect(Unit) {
        app.container.workouts.observeLive().map { it?.readyToFinish == true }.distinctUntilChanged().collect { ready ->
            if (ready && runCatching { app.container.coach.actions.finishWorkout() }.isSuccess) app.container.sync.syncIfSignedIn()
        }
    }
    // While the app is on screen, pick up changes made from Claude or Gemini through the MCP server: often during a
    // workout, so edits to it land between sets, and occasionally otherwise. The first pass runs on every resume.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            val activeId = app.container.db.sessions().observeActive().map { it?.id }.distinctUntilChanged()
            // Otherwise the day's summary only refreshes on the Today screen, so a weigh-in after it opened never syncs.
            if (runCatching { app.container.health.manager.connected() }.getOrDefault(false)) {
                runCatching { app.container.health.refreshToday() }
                runCatching { app.container.health.refreshDays() }
            }
            while (true) {
                app.container.sync.syncIfSignedIn()
                val wait = if (app.container.workouts.active() != null) LIVE_SYNC_MS else IDLE_SYNC_MS
                // A workout starting or ending syncs at once, so it shows up for MCP clients without waiting out the idle delay.
                kotlinx.coroutines.withTimeoutOrNull(wait) { activeId.drop(1).first() }
            }
        }
    }
    var updatePrompt by remember { mutableStateOf<com.swoll.app.update.Release?>(null) }
    LaunchedEffect(Unit) {
        val updater = app.container.updater
        updater.check(quiet = true)
        updatePrompt = (updater.state.value as? com.swoll.app.update.UpdateState.Available)?.release
    }
    updatePrompt?.let { release ->
        AlertDialog(
            onDismissRequest = { updatePrompt = null },
            title = { Text("Update available") },
            text = {
                val first = if (app.container.updater.canInstall()) "" else " The first time, Android asks you to allow Swoll to install apps; turn that on, come back, and tap Update again."
                Text("Swoll ${release.version} is out. You're on ${app.container.updater.currentVersion}.$first")
            },
            confirmButton = {
                TextButton(onClick = {
                    val updater = app.container.updater
                    if (updater.canInstall()) {
                        updatePrompt = null
                        app.appScope.launch { updater.install(release) }
                    } else {
                        updater.openInstallPermission()
                    }
                }) { Text("Update") }
            },
            dismissButton = { TextButton(onClick = { updatePrompt = null }) { Text("Later") } },
        )
    }
    Scaffold(
        floatingActionButton = {
            // The workout screen has its own Coach buttons: a floating one would cover the Log set button mid-list.
            if (route != Routes.ONBOARDING && route != Routes.API_KEY && route != Routes.WORKOUT) {
                ExtendedFloatingActionButton(onClick = { coachOpen = true }, icon = { Icon(Icons.Default.Face, null) }, text = { Text("Coach") })
            }
        },
        bottomBar = {
            if (route in TABS.map { it.route }) NavigationBar {
                TABS.forEach { tab ->
                    NavigationBarItem(
                        selected = route == tab.route,
                        onClick = {
                            nav.navigate(tab.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, tab.label) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { padding ->
        val m = Modifier.padding(padding)
        // Tabs cross-fade; pushed screens slide in from the side they go back to.
        val tabs = TABS.map { it.route }.toSet()
        fun AnimatedContentTransitionScope<NavBackStackEntry>.betweenTabs() =
            initialState.destination.route in tabs && targetState.destination.route in tabs
        val slide = tween<IntOffset>(300)
        NavHost(
            nav, startDestination = Routes.TODAY,
            enterTransition = { if (betweenTabs()) fadeIn(tween(200)) else slideIntoContainer(SlideDirection.Start, slide) + fadeIn() },
            exitTransition = { if (betweenTabs()) fadeOut(tween(200)) else slideOutOfContainer(SlideDirection.Start, slide) { it / 4 } + fadeOut() },
            popEnterTransition = { if (betweenTabs()) fadeIn(tween(200)) else slideIntoContainer(SlideDirection.End, slide) { it / 4 } + fadeIn() },
            popExitTransition = { if (betweenTabs()) fadeOut(tween(200)) else slideOutOfContainer(SlideDirection.End, slide) + fadeOut() },
        ) {
            composable(Routes.TODAY) {
                TodayScreen(onOpenWorkout = { nav.navigate(Routes.WORKOUT) }, onOpenOnboarding = { nav.navigate(Routes.ONBOARDING) }, modifier = m)
            }
            composable(Routes.WORKOUT) {
                WorkoutScreen(
                    onFinished = { nav.navigate(Routes.SUMMARY) { popUpTo(Routes.TODAY) } },
                    onExit = { nav.popBackStack(Routes.TODAY, inclusive = false) },
                    onOpenCoach = { coachOpen = true },
                    modifier = m,
                )
            }
            composable(Routes.SUMMARY) { WorkoutDetailScreen(sessionId = null, onDone = { nav.popBackStack(Routes.TODAY, inclusive = false) }, modifier = m) }
            composable(Routes.HISTORY) { entry ->
                WorkoutDetailScreen(sessionId = entry.arguments?.getString("id"), onDone = { nav.popBackStack() }, modifier = m)
            }
            composable(Routes.PROGRESS) { ProgressScreen(onOpenWorkout = { nav.navigate(Routes.history(it)) }, modifier = m) }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onApiKey = { nav.navigate(Routes.API_KEY) },
                    onOnboarding = { nav.navigate(Routes.ONBOARDING) },
                    onSync = { nav.navigate(Routes.SYNC) },
                    onCredits = { nav.navigate(Routes.CREDITS) },
                    modifier = m,
                )
            }
            composable(Routes.API_KEY) { ApiKeyScreen(onBack = { nav.popBackStack() }, modifier = m) }
            composable(Routes.CREDITS) { CreditsScreen(onBack = { nav.popBackStack() }, modifier = m) }
            composable(Routes.SYNC) { SyncScreen(onBack = { nav.popBackStack() }, modifier = m) }
            composable(Routes.ONBOARDING) {
                OnboardingChatScreen(
                    onDone = { nav.popBackStack(Routes.TODAY, inclusive = false) },
                    onNeedKey = { nav.navigate(Routes.API_KEY) },
                    modifier = m,
                )
            }
        }
    }

    if (coachOpen) {
        ModalBottomSheet(onDismissRequest = { coachOpen = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            CoachChat(
                conversation = CoachRepository.COACH,
                screen = route ?: Routes.TODAY,
                quickPrompts = if (route == Routes.WORKOUT) WORKOUT_PROMPTS else emptyList(),
                onNeedKey = { coachOpen = false; nav.navigate(Routes.API_KEY) },
                modifier = Modifier.fillMaxHeight(0.9f),
            )
        }
    }
}

private const val LIVE_SYNC_MS = 15_000L
private const val IDLE_SYNC_MS = 60_000L
