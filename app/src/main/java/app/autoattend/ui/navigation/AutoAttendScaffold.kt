package app.autoattend.ui.navigation

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.autoattend.R
import app.autoattend.ui.dashboard.DashboardRoute
import app.autoattend.ui.dashboard.DashboardViewModel
import app.autoattend.ui.history.HistoryRoute
import app.autoattend.ui.history.HistoryViewModel
import app.autoattend.ui.schedule.ScheduleRoute
import app.autoattend.ui.schedule.ScheduleViewModel
import app.autoattend.ui.settings.SettingsRoute
import app.autoattend.ui.settings.SettingsViewModel

private object Routes {
    const val HOME = "home"
    const val SCHEDULE = "schedule"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
}

private data class Destination(val route: String, val label: Int, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val destinations = listOf(
    Destination(Routes.HOME, R.string.nav_home, Icons.Filled.Home),
    Destination(Routes.SCHEDULE, R.string.nav_schedule, Icons.Filled.DateRange),
    Destination(Routes.HISTORY, R.string.nav_history, Icons.Filled.List),
    Destination(Routes.SETTINGS, R.string.nav_settings, Icons.Filled.Settings),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoAttendScaffold(onOpenDialer: () -> Unit) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val current = backStack?.destination?.route ?: Routes.HOME
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val title = when (current) {
        Routes.SCHEDULE -> stringResource(R.string.schedule_title)
        Routes.HISTORY -> stringResource(R.string.history_title)
        Routes.SETTINGS -> stringResource(R.string.settings_title)
        else -> stringResource(R.string.app_name)
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(title) },
                actions = {
                    IconButton(onClick = onOpenDialer) {
                        Icon(Icons.Filled.Phone, contentDescription = stringResource(R.string.cd_dial_pad))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            if (!wide) {
                NavigationBar {
                    destinations.forEach { destination ->
                        NavigationBarItem(
                            selected = current == destination.route,
                            onClick = { navController.navigateTab(destination.route) },
                            icon = { Icon(destination.icon, contentDescription = null) },
                            label = { Text(stringResource(destination.label)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Row(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (wide) {
                NavigationRail(modifier = Modifier.widthIn(max = 96.dp)) {
                    destinations.forEach { destination ->
                        NavigationRailItem(
                            selected = current == destination.route,
                            onClick = { navController.navigateTab(destination.route) },
                            icon = { Icon(destination.icon, contentDescription = stringResource(destination.label)) },
                            label = { Text(stringResource(destination.label)) },
                        )
                    }
                }
            }
            NavHost(
                navController = navController,
                startDestination = Routes.HOME,
                modifier = Modifier.fillMaxSize(),
            ) {
                composable(Routes.HOME) {
                    val viewModel: DashboardViewModel = hiltViewModel()
                    DashboardRoute(
                        viewModel = viewModel,
                        onEditSchedule = { navController.navigateTab(Routes.SCHEDULE) },
                        onOpenSettings = { navController.navigateTab(Routes.SETTINGS) },
                    )
                }
                composable(Routes.SCHEDULE) {
                    val viewModel: ScheduleViewModel = hiltViewModel()
                    ScheduleRoute(viewModel)
                }
                composable(Routes.HISTORY) {
                    val viewModel: HistoryViewModel = hiltViewModel()
                    HistoryRoute(viewModel)
                }
                composable(Routes.SETTINGS) {
                    val viewModel: SettingsViewModel = hiltViewModel()
                    SettingsRoute(viewModel)
                }
            }
        }
    }
}

private fun androidx.navigation.NavController.navigateTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
