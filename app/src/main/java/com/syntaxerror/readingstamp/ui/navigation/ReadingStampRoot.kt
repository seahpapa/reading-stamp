package com.syntaxerror.readingstamp.ui.navigation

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.syntaxerror.readingstamp.ReadingStampApp
import com.syntaxerror.readingstamp.data.model.UserRole
import com.syntaxerror.readingstamp.media.OcrTextExtractor
import com.syntaxerror.readingstamp.ui.components.ParentQuizDialog
import com.syntaxerror.readingstamp.ui.screens.calendar.CalendarScreen
import com.syntaxerror.readingstamp.ui.screens.calendar.CalendarViewModel
import com.syntaxerror.readingstamp.ui.screens.detail.DetailScreen
import com.syntaxerror.readingstamp.ui.screens.detail.DetailViewModel
import com.syntaxerror.readingstamp.ui.screens.home.HomeScreen
import com.syntaxerror.readingstamp.ui.screens.home.HomeViewModel
import com.syntaxerror.readingstamp.ui.screens.review.ReviewScreen
import com.syntaxerror.readingstamp.ui.screens.review.ReviewViewModel
import com.syntaxerror.readingstamp.ui.screens.role.RoleSelectionScreen
import com.syntaxerror.readingstamp.ui.screens.settings.SettingsScreen
import com.syntaxerror.readingstamp.ui.screens.settings.SettingsViewModel
import com.syntaxerror.readingstamp.ui.theme.Blue
import com.syntaxerror.readingstamp.ui.theme.Canvas
import com.syntaxerror.readingstamp.ui.theme.CardBorder
import com.syntaxerror.readingstamp.ui.theme.CardWhite
import com.syntaxerror.readingstamp.ui.theme.Dimens
import com.syntaxerror.readingstamp.ui.theme.TextSub
import kotlinx.coroutines.flow.flowOf

object Routes {
    const val HOME = NavigationPlan.HOME
    const val REVIEW = NavigationPlan.REVIEW
    const val CALENDAR = NavigationPlan.CALENDAR
    const val SETTINGS = NavigationPlan.SETTINGS
    const val DETAIL = NavigationPlan.DETAIL_PATTERN

    fun detail(sessionId: Long): String = NavigationPlan.detail(sessionId)
}

data class BottomTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val badgeCount: Int = 0
)

/**
 * 역할 분리 진입점.
 * 저장된 역할이 없으면 전체 화면 역할 선택을 보여 주고, 역할이 바뀌면 내비게이션 전체를
 * 새 시작 화면부터 다시 만든다(아이/부모 화면이 섞이지 않게).
 */
@Composable
fun ReadingStampRoot() {
    val context = LocalContext.current
    val app = context.applicationContext as ReadingStampApp
    val settings by app.settings.settings.collectAsStateWithLifecycle()
    val role = settings.role

    if (role == null) {
        RoleSelectionScreen(onSelect = app.settings::setRole)
        return
    }

    key(role) {
        RoleNavigation(role = role, onRoleChange = app.settings::setRole)
    }
}

@Composable
private fun RoleNavigation(
    role: UserRole,
    onRoleChange: (UserRole) -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as ReadingStampApp
    val settings by app.settings.settings.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val profileId = settings.activeProfileId
    val pendingCountFlow = remember(profileId) {
        if (profileId == 0L) flowOf(0) else app.repository.observePendingCount(profileId)
    }
    val pendingCount by pendingCountFlow.collectAsStateWithLifecycle(initialValue = 0)

    var roleSwitchTarget by remember { mutableStateOf<UserRole?>(null) }

    val tabs = remember(role, pendingCount) { buildTabs(role, pendingCount) }

    fun go(route: String) {
        if (currentRoute != route) {
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    Scaffold(
        containerColor = Canvas,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (currentRoute in tabs.map { it.route }) {
                ReadingBottomBar(
                    tabs = tabs,
                    currentRoute = currentRoute,
                    onSelect = ::go
                )
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = NavigationPlan.startRouteFor(role),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // 부모 모드는 녹음 화면을 노출하지 않는다. 아이 모드에서만 '오늘 리딩'이 있다.
            if (NavigationPlan.showsRecording(role)) {
                composable(NavigationPlan.HOME) {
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
                        childMode = true,
                        onOpenCalendar = { go(NavigationPlan.CALENDAR) },
                        onOpenDetail = { id -> navController.navigate(NavigationPlan.detail(id)) },
                        onSwitchToParent = { roleSwitchTarget = UserRole.PARENT }
                    )
                }
            }

            if (role == UserRole.PARENT) {
                composable(NavigationPlan.REVIEW) {
                    val reviewViewModel: ReviewViewModel = viewModel(
                        factory = ReviewViewModel.factory(app.repository, app.settings)
                    )
                    ReviewScreen(
                        viewModel = reviewViewModel,
                        onOpenDetail = { id -> navController.navigate(NavigationPlan.detail(id)) }
                    )
                }
            }

            composable(NavigationPlan.CALENDAR) {
                val calendarViewModel: CalendarViewModel = viewModel(
                    factory = CalendarViewModel.factory(app.repository, app.settings, app)
                )
                CalendarScreen(
                    viewModel = calendarViewModel,
                    snackbarHostState = snackbarHostState,
                    childMode = role == UserRole.CHILD,
                    onOpenDetail = { id -> navController.navigate(NavigationPlan.detail(id)) }
                )
            }

            if (role == UserRole.PARENT) {
                composable(NavigationPlan.SETTINGS) {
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
                        snackbarHostState = snackbarHostState,
                        onRequestChildMode = { roleSwitchTarget = UserRole.CHILD }
                    )
                }
            }

            composable(
                route = NavigationPlan.DETAIL_PATTERN,
                arguments = listOf(navArgument("sessionId") { type = NavType.LongType })
            ) { entry ->
                val sessionId = entry.arguments?.getLong("sessionId") ?: 0L
                val detailViewModel: DetailViewModel = viewModel(
                    factory = DetailViewModel.factory(app.repository, sessionId, app)
                )
                DetailScreen(
                    viewModel = detailViewModel,
                    snackbarHostState = snackbarHostState,
                    childMode = role == UserRole.CHILD,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }

    roleSwitchTarget?.let { target ->
        ParentQuizDialog(
            onDismiss = { roleSwitchTarget = null },
            onSuccess = {
                roleSwitchTarget = null
                onRoleChange(target)
            },
            title = "부모님 확인",
            message = if (target == UserRole.PARENT) {
                "부모 모드로 전환하려면 곱셈 문제를 풀어 주세요."
            } else {
                "아이 모드로 전환하려면 곱셈 문제를 풀어 주세요."
            }
        )
    }
}

private fun buildTabs(role: UserRole, pendingCount: Int): List<BottomTab> =
    NavigationPlan.tabsFor(role).map { plan ->
        BottomTab(
            route = plan.route,
            label = plan.label,
            icon = iconFor(plan.route),
            badgeCount = if (plan.route == NavigationPlan.REVIEW) pendingCount else 0
        )
    }

private fun iconFor(route: String): ImageVector = when (route) {
    NavigationPlan.REVIEW -> Icons.Rounded.TaskAlt
    NavigationPlan.CALENDAR -> Icons.Rounded.CalendarMonth
    NavigationPlan.SETTINGS -> Icons.Rounded.Settings
    else -> Icons.Rounded.Mic
}

/** 목업 하단 탭: 아이콘 없이 글자만, 선택된 탭 위에 파란 막대. 확인 대기 건수는 배지로. */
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) Blue else TextSub
                            )
                            if (tab.badgeCount > 0) {
                                Spacer(Modifier.width(4.dp))
                                TabBadge(count = tab.badgeCount)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabBadge(count: Int) {
    Box(
        modifier = Modifier
            .size(17.dp)
            .clip(CircleShape)
            .background(Blue),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (count > 9) "9+" else "$count",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
    }
}
