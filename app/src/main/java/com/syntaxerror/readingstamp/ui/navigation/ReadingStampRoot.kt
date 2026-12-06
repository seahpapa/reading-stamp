package com.syntaxerror.readingstamp.ui.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.syntaxerror.readingstamp.ReadingStampApp
import com.syntaxerror.readingstamp.media.OcrTextExtractor
import com.syntaxerror.readingstamp.ui.screens.calendar.CalendarScreen
import com.syntaxerror.readingstamp.ui.screens.calendar.CalendarViewModel
import com.syntaxerror.readingstamp.ui.screens.detail.DetailScreen
import com.syntaxerror.readingstamp.ui.screens.detail.DetailViewModel
import com.syntaxerror.readingstamp.ui.screens.home.HomeScreen
import com.syntaxerror.readingstamp.ui.screens.home.HomeViewModel
import com.syntaxerror.readingstamp.ui.screens.settings.SettingsScreen
import com.syntaxerror.readingstamp.ui.screens.settings.SettingsViewModel

object Routes {
    const val HOME = "home"
    const val CALENDAR = "calendar"
    const val SETTINGS = "settings"
    const val DETAIL = "detail/{sessionId}"

    fun detail(sessionId: Long): String = "detail/$sessionId"
}

private data class BottomTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

@Composable
fun ReadingStampRoot() {
    val context = LocalContext.current
    val app = context.applicationContext as ReadingStampApp
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val tabs = listOf(
        BottomTab(Routes.HOME, "오늘 리딩", Icons.Rounded.Mic),
        BottomTab(Routes.CALENDAR, "캘린더", Icons.Rounded.CalendarMonth),
        BottomTab(Routes.SETTINGS, "설정", Icons.Rounded.Settings)
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (currentRoute in listOf(Routes.HOME, Routes.CALENDAR, Routes.SETTINGS)) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                if (currentRoute != tab.route) {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors()
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            composable(Routes.HOME) {
                val homeViewModel: HomeViewModel = viewModel(
                    factory = HomeViewModel.factory(
                        repository = app.repository,
                        settingsRepository = app.settings,
                        files = app.files,
                        appContext = app,
                        ocr = OcrTextExtractor(app)
                    )
                )
                HomeScreen(
                    viewModel = homeViewModel,
                    snackbarHostState = snackbarHostState,
                    onOpenCalendar = { navController.navigate(Routes.CALENDAR) },
                    onOpenDetail = { id -> navController.navigate(Routes.detail(id)) }
                )
            }

            composable(Routes.CALENDAR) {
                val calendarViewModel: CalendarViewModel = viewModel(
                    factory = CalendarViewModel.factory(app.repository, app.settings, app)
                )
                CalendarScreen(
                    viewModel = calendarViewModel,
                    snackbarHostState = snackbarHostState,
                    onOpenDetail = { id -> navController.navigate(Routes.detail(id)) }
                )
            }

            composable(Routes.SETTINGS) {
                val settingsViewModel: SettingsViewModel = viewModel(
                    factory = SettingsViewModel.factory(
                        repository = app.repository,
                        settingsRepository = app.settings,
                        backupManager = app.backupManager,
                        appContext = app
                    )
                )
                SettingsScreen(
                    viewModel = settingsViewModel,
                    snackbarHostState = snackbarHostState
                )
            }

            composable(
                route = Routes.DETAIL,
                arguments = listOf(navArgument("sessionId") { type = NavType.LongType })
            ) { entry ->
                val sessionId = entry.arguments?.getLong("sessionId") ?: 0L
                val detailViewModel: DetailViewModel = viewModel(
                    factory = DetailViewModel.factory(app.repository, sessionId, app)
                )
                DetailScreen(
                    viewModel = detailViewModel,
                    snackbarHostState = snackbarHostState,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}
