package com.syntaxerror.readingstamp.ui.navigation

import com.syntaxerror.readingstamp.ui.theme.Dimens
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import com.syntaxerror.readingstamp.ui.theme.Blue
import com.syntaxerror.readingstamp.ui.theme.Canvas
import com.syntaxerror.readingstamp.ui.theme.CardBorder
import com.syntaxerror.readingstamp.ui.theme.CardWhite
import com.syntaxerror.readingstamp.ui.theme.TextSub

object Routes {
    const val HOME = "home"
    const val CALENDAR = "calendar"
    const val SETTINGS = "settings"
    const val DETAIL = "detail/{sessionId}"

    fun detail(sessionId: Long): String = "detail/$sessionId"
}

data class BottomTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

/**
 * 역할별 탭 구성.
 * 다음 단계(V3 부모/아이 역할 분리)에서는 이 목록만 골라 끼우면 된다.
 *  - 부모 모드: 오늘 리딩 · 캘린더 · 설정 (현재 3탭)
 *  - 아이 모드: 오늘 리딩 · 캘린더 (2탭, 설정 숨김)
 */
object ReadingTabs {
    val today = BottomTab(Routes.HOME, "오늘 리딩", Icons.Rounded.Mic)
    val calendar = BottomTab(Routes.CALENDAR, "캘린더", Icons.Rounded.CalendarMonth)
    val settings = BottomTab(Routes.SETTINGS, "설정", Icons.Rounded.Settings)

    val parent: List<BottomTab> = listOf(today, calendar, settings)
    val child: List<BottomTab> = listOf(today, calendar)
}

@Composable
fun ReadingStampRoot(tabs: List<BottomTab> = ReadingTabs.parent) {
    val context = LocalContext.current
    val app = context.applicationContext as ReadingStampApp
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    Scaffold(
        containerColor = Canvas,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (currentRoute in tabs.map { it.route }) {
                ReadingBottomBar(
                    tabs = tabs,
                    currentRoute = currentRoute,
                    onSelect = { route ->
                        if (currentRoute != route) {
                            navController.navigate(route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    }
                )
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

/** 목업 하단 탭: 아이콘 없이 글자만, 선택된 탭 위에 파란 막대. */
@Composable
private fun ReadingBottomBar(
    tabs: List<BottomTab>,
    currentRoute: String?,
    onSelect: (String) -> Unit
) {
    Surface(color = CardWhite, shadowElevation = 0.dp) {
        Column {
            HorizontalDivider(color = CardBorder, thickness = 1.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .height(Dimens.bottomBarHeight),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEach { tab ->
                    val selected = currentRoute == tab.route
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .selectable(
                                selected = selected,
                                role = Role.Tab,
                                onClick = { onSelect(tab.route) }
                            )
                            .padding(top = 9.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .width(20.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (selected) Blue else Color.Transparent)
                        )
                        Spacer(Modifier.height(9.dp))
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) Blue else TextSub
                        )
                    }
                }
            }
        }
    }
}
