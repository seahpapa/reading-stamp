package com.syntaxerror.readingstamp.ui.navigation

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.syntaxerror.readingstamp.AppFeatures
import com.syntaxerror.readingstamp.ReadingStampApp
import com.syntaxerror.readingstamp.data.model.UserRole
import com.syntaxerror.readingstamp.media.OcrTextExtractor
import com.syntaxerror.readingstamp.media.recording.RecorderHub
import com.syntaxerror.readingstamp.media.recording.RecordingPhase
import com.syntaxerror.readingstamp.media.recording.Take
import com.syntaxerror.readingstamp.media.recording.TakePurpose
import com.syntaxerror.readingstamp.ui.components.RecordingRecoveryDialog
import com.syntaxerror.readingstamp.ui.parent.ParentModeController
import com.syntaxerror.readingstamp.ui.parent.PinChangeViewModel
import com.syntaxerror.readingstamp.ui.parent.PinSetupScreen
import com.syntaxerror.readingstamp.ui.parent.PinSetupStep
import com.syntaxerror.readingstamp.ui.parent.PinSetupViewModel
import com.syntaxerror.readingstamp.ui.parent.PinUnlockDialog
import com.syntaxerror.readingstamp.ui.parent.PinUnlockViewModel
import com.syntaxerror.readingstamp.ui.screens.calendar.CalendarScreen
import com.syntaxerror.readingstamp.ui.screens.calendar.CalendarViewModel
import com.syntaxerror.readingstamp.ui.screens.detail.DetailScreen
import com.syntaxerror.readingstamp.ui.screens.detail.DetailViewModel
import com.syntaxerror.readingstamp.ui.screens.home.HomeScreen
import com.syntaxerror.readingstamp.ui.screens.home.HomeViewModel
import com.syntaxerror.readingstamp.ui.screens.review.ReviewScreen
import com.syntaxerror.readingstamp.ui.screens.review.ReviewViewModel
import com.syntaxerror.readingstamp.ui.screens.settings.SettingsScreen
import com.syntaxerror.readingstamp.ui.screens.settings.SettingsViewModel
import com.syntaxerror.readingstamp.ui.theme.Blue
import com.syntaxerror.readingstamp.ui.theme.Canvas
import com.syntaxerror.readingstamp.ui.theme.CardBorder
import com.syntaxerror.readingstamp.ui.theme.CardWhite
import com.syntaxerror.readingstamp.ui.theme.Dimens
import com.syntaxerror.readingstamp.ui.theme.TextSub
import com.syntaxerror.readingstamp.ui.words.WordSearchScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

object Routes {
    const val HOME = NavigationPlan.HOME
    const val REVIEW = NavigationPlan.REVIEW
    const val CALENDAR = NavigationPlan.CALENDAR
    const val SETTINGS = NavigationPlan.SETTINGS
    const val DETAIL = NavigationPlan.DETAIL_PATTERN

    fun detail(sessionId: String): String = NavigationPlan.detail(sessionId)
}

data class BottomTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val badgeCount: Int = 0
)

/**
 * 앱 진입점(한 기기 모드, 설계 6.11).
 *
 * 아래 줄기들은 부모 문이 켜져 있을 때([AppFeatures.PARENT_GATE] = true, 1.3.0)의 것이다. 부모 문이 꺼져 있으면(무료 시험판
 * 1.3.1) 부모 PIN·복구 코드, '부모 모드' 입구와 부모 PIN 창, 5분 뒤 아이 화면으로 돌아가기를 거치지 않는다. 컨트롤러 역할과
 * 상관없이 늘 가족 화면([UserRole.FAMILY]) 하나이고, 처음에는 아이 등록만 한다. 지금 화면의 역할은 [NavigationPlan.roleFor]로 정한다.
 *
 * - 부모 PIN이 아직 없으면 처음 시작 줄기([PinSetupScreen]: 부모 PIN → 복구 코드 → 아이 등록)를 먼저 지난다.
 *   1.2에서 올린 사람도 같다.
 * - 그 뒤로는 늘 아이 화면부터다. 부모 화면은 아이 홈의 '부모 모드' 입구에서 부모 PIN([PinUnlockDialog])으로만 연다.
 * - 부모 화면에서 5분 손대지 않으면 아이 화면으로 돌아간다([ParentModeController]). 손댄 때는 맨 바깥에서 모든 터치를
 *   먼저(Initial) 보고 적는다. 이벤트는 소비하지 않아 화면 동작은 그대로다. 5분이 지난 뒤의 손길만은 아이 화면으로
 *   돌려놓고 소비해서, 곧 사라질 부모 화면의 단추가 그 손길로 눌리지 않게 한다.
 * - 역할이 바뀌면 내비게이션 전체를 새 시작 화면부터 다시 만든다(아이/부모 화면이 섞이지 않게). 옛 역할 화면들의
 *   ViewModel은 그때 지운다([RoleViewModelStores]).
 * - 아이 화면과 가족 화면에서 녹음이 없을 때 앱이 죽기 전의 녹음 묶음이 남아 있으면 "저장 안 된 녹음이 있어요"를 묻는다.
 */
@Composable
fun ReadingStampRoot() {
    val context = LocalContext.current
    val app = context.applicationContext as ReadingStampApp
    val parentMode = app.parentMode
    val setupViewModel: PinSetupViewModel = viewModel(
        factory = PinSetupViewModel.factory(app.parentLock, app.repository, app.settings, parentGate = AppFeatures.PARENT_GATE)
    )
    val setup by setupViewModel.uiState.collectAsStateWithLifecycle()
    val controllerRole by parentMode.role.collectAsStateWithLifecycle()
    // 부모 문이 꺼져 있으면 컨트롤러 역할과 상관없이 가족 화면이다. 켜져 있으면 컨트롤러가 정한 역할(1.3.0)을 따른다.
    val role = NavigationPlan.roleFor(AppFeatures.PARENT_GATE, controllerRole)
    val roleStores: RoleViewModelStores = viewModel { RoleViewModelStores() }

    ReturnToChildWhenIdle(parentMode = parentMode, role = role)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(parentMode) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        // 컨트롤러의 역할을 본다. 부모 문이 꺼져 있으면 부모 화면이 열리지 않아 늘 아이라서 아무것도 소비하지 않는다.
                        val wasParent = parentMode.role.value == UserRole.PARENT
                        parentMode.touch()
                        // 5분이 지나 이 손길로 아이 화면이 되었다면, 곧 사라질 부모 화면이 이 손길을 받지 않게 한다.
                        if (wasParent && parentMode.role.value == UserRole.CHILD) {
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
            }
    ) {
        when (setup.step) {
            PinSetupStep.Done -> key(role) {
                RoleNavigation(role = role, parentMode = parentMode, roleStores = roleStores)
            }
            // PIN이 있는지 보는 잠깐 동안은 빈 바탕만 보인다.
            PinSetupStep.Checking -> Box(
                Modifier
                    .fillMaxSize()
                    .background(Canvas)
            )
            else -> PinSetupScreen(viewModel = setupViewModel)
        }
    }
}

/**
 * 부모 화면인 동안 5분 손대지 않았는지 본다. [role]이 부모 화면이 아니면 아무것도 하지 않는다. 부모 문이 꺼져 있으면 늘
 * 가족 화면이라 이 줄기를 거치지 않는다.
 * - 화면이 보이기 시작할 때(ON_START) 바로 한 번, 보이는 동안 1초마다 본다. 다시 앞에 올 때 지난 부모 화면을 한 번도
 *   그리지 않게 ON_RESUME보다 먼저 보며, 분할 화면에서 초점이 다른 창에 있어도(멈춤 상태) 보이는 동안은 계속 본다.
 *   1초인 까닭: 대화 창·팝업은 따로 된 창이라 맨 바깥의 손길 검사([ParentModeController.touch])를 지나지 않는다. 5분이
 *   지난 뒤에도 열려 있던 부모 대화 창의 단추(지우기 등)가 눌리는 틈을 1초 안으로 줄인다.
 * - ON_RESUME에도 한 번 본다(멈췄다가 다시 앞에 올 때).
 * 화면이 뒤에 있는 동안은 보지 않는다. 그 사이 5분이 지나면 돌아올 때 위의 두 검사가, 그보다 손길이 먼저 오면
 * [ParentModeController.touch]가 아이 화면으로 돌려놓는다.
 */
@Composable
private fun ReturnToChildWhenIdle(parentMode: ParentModeController, role: UserRole) {
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { parentMode.checkIdle() }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(role, lifecycleOwner) {
        if (role != UserRole.PARENT) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                parentMode.checkIdle()
                delay(IDLE_CHECK_INTERVAL_MS)
            }
        }
    }
}

private const val IDLE_CHECK_INTERVAL_MS = 1_000L

@Composable
private fun RoleNavigation(
    role: UserRole,
    parentMode: ParentModeController,
    roleStores: RoleViewModelStores
) {
    val context = LocalContext.current
    val app = context.applicationContext as ReadingStampApp
    val settings by app.settings.settings.collectAsStateWithLifecycle()

    // 이 역할의 화면 ViewModel은 역할마다의 저장소에 둔다. 역할이 바뀌어 이 내비게이션이 사라지면 그 저장소를 비워 옛 역할의
    // ViewModel이 남아 녹음·글자 읽기를 붙잡지 않게 한다. 화면이 돌아갈 때는 역할이 그대로라 비우지 않는다(ViewModel이 남는다).
    // NavHost보다 먼저 두어, 사라질 때는 NavHost가 먼저 정리한 뒤에 비운다.
    // 지금 역할은 컨트롤러 역할이 아니라 [NavigationPlan.roleFor]로 정한다. 부모 문이 꺼져 있으면 컨트롤러는 늘 아이인데
    // 이 화면은 가족 화면이라, 컨트롤러와 바로 견주면 화면이 돌아갈 때마다 달라 보여 가족 화면의 ViewModel이 지워진다.
    val roleOwner = remember(roleStores, role) {
        object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = roleStores.storeFor(role)
        }
    }
    DisposableEffect(roleStores, role) {
        onDispose {
            val currentRole = NavigationPlan.roleFor(AppFeatures.PARENT_GATE, parentMode.role.value)
            if (currentRole != role) roleStores.clear(role)
        }
    }

    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val childId = settings.activeChildId
    val pendingCountFlow = remember(childId) {
        if (childId == null) flowOf(0) else app.repository.observePendingCount(childId)
    }
    val pendingCount by pendingCountFlow.collectAsStateWithLifecycle(initialValue = 0)

    // 아이 홈의 '부모 모드' 입구가 여는 부모님 확인 창. 화면이 돌아가도 단계와 새 복구 코드가 남게 액티비티 범위에 둔다.
    val unlockViewModel: PinUnlockViewModel = viewModel(
        factory = PinUnlockViewModel.factory(app.parentLock, parentMode)
    )

    val tabs = remember(role, pendingCount) { buildTabs(role, pendingCount) }

    Scaffold(
        containerColor = Canvas,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = { RoleBottomBar(navController = navController, tabs = tabs) }
    ) { innerPadding ->
        CompositionLocalProvider(LocalViewModelStoreOwner provides roleOwner) {
            NavHost(
                navController = navController,
                startDestination = NavigationPlan.startRouteFor(role),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // 부모 모드는 녹음 화면을 노출하지 않는다. 아이 화면과 가족 화면에만 '오늘 리딩'이 있다.
                if (NavigationPlan.showsRecording(role)) {
                    composable(NavigationPlan.HOME) {
                        val homeViewModel: HomeViewModel = viewModel(
                            factory = HomeViewModel.factory(
                                repository = app.repository,
                                settingsRepository = app.settings,
                                files = app.files,
                                appContext = app,
                                ocr = OcrTextExtractor(app),
                                recorder = app.recorder
                            )
                        )
                        HomeScreen(
                            viewModel = homeViewModel,
                            snackbarHostState = snackbarHostState,
                            childMode = true,
                            onOpenCalendar = { navController.navigateToTab(NavigationPlan.CALENDAR) },
                            onOpenDetail = { id -> navController.navigate(NavigationPlan.detail(id)) },
                            onOpenWords = { navController.navigate(NavigationPlan.WORDS) { launchSingleTop = true } },
                            // '부모 모드' 입구는 아이 화면에만 있다. 가족 화면에는 부모 문이 없어 null이고, 그러면 입구를 그리지 않는다.
                            onSwitchToParent = if (role == UserRole.CHILD) unlockViewModel::open else null
                        )
                    }
                }

                // 단어 찾기는 아이 화면과 가족 화면에만 있다. 뒤로 가면 오늘 리딩이고, 부모 화면으로 가는 길은 없다.
                if (NavigationPlan.showsWordSearch(role)) {
                    composable(NavigationPlan.WORDS) {
                        WordSearchScreen(
                            history = app.wordHistory,
                            settings = app.settings,
                            translator = app.translator,
                            onBack = rememberBackAction(navController)
                        )
                    }
                }

                if (NavigationPlan.showsReview(role)) {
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
                        childMode = role != UserRole.PARENT,
                        onOpenDetail = { id -> navController.navigate(NavigationPlan.detail(id)) }
                    )
                }

                if (NavigationPlan.showsSettings(role)) {
                    composable(NavigationPlan.SETTINGS) {
                        val settingsViewModel: SettingsViewModel = viewModel(
                            factory = SettingsViewModel.factory(
                                repository = app.repository,
                                settingsRepository = app.settings,
                                backupManager = app.backupManager,
                                appContext = app
                            )
                        )
                        val pinChangeViewModel: PinChangeViewModel = viewModel(
                            factory = PinChangeViewModel.factory(app.parentLock)
                        )
                        SettingsScreen(
                            viewModel = settingsViewModel,
                            pinChange = pinChangeViewModel,
                            snackbarHostState = snackbarHostState,
                            translator = app.translator,
                            // 부모 PIN 줄과 '아이 화면으로' 줄은 부모 화면에만 있다. 가족 화면에는 PIN도 아이 화면도 없다.
                            parentGate = role == UserRole.PARENT,
                            onSwitchToChild = parentMode::lock
                        )
                    }
                }

                composable(
                    route = NavigationPlan.DETAIL_PATTERN,
                    arguments = listOf(navArgument("sessionId") { type = NavType.StringType })
                ) { entry ->
                    val sessionId = entry.arguments?.getString("sessionId").orEmpty()
                    val detailViewModel: DetailViewModel = viewModel(
                        factory = DetailViewModel.factory(app.repository, sessionId, app, app.recorder, app.settings)
                    )
                    DetailScreen(
                        viewModel = detailViewModel,
                        snackbarHostState = snackbarHostState,
                        childMode = role == UserRole.CHILD,
                        familyMode = role == UserRole.FAMILY,
                        onBack = rememberBackAction(navController)
                    )
                }
            }
        }
    }

    // 부모 PIN 창은 아이 화면의 '부모 모드' 입구가 여는 것이라 아이 화면에만 둔다. 가족 화면에는 PIN 창이 없다.
    if (role == UserRole.CHILD) {
        PinUnlockDialog(viewModel = unlockViewModel)
    }
    // 되살린 녹음은 아이 화면·가족 화면(오늘 읽기·다시 녹음하는 상세)으로 이어지므로 녹음 화면이 있을 때만 묻는다.
    if (NavigationPlan.showsRecording(role)) {
        RecordingRecovery(
            recorder = app.recorder,
            snackbarHostState = snackbarHostState,
            onOpenToday = { navController.navigateToTab(NavigationPlan.HOME) },
            onOpenSession = { id -> navController.navigate(NavigationPlan.detail(id)) }
        )
    }
}

/**
 * 화면 안의 뒤로 단추(화살표, '캘린더로 돌아가기', 지운 뒤 닫기). 이 화면이 맨 위에 있을 때(RESUMED)만, 그리고 아래에
 * 화면이 있을 때만 한 번 뒤로 간다. 뒤로 가는 동안(화면이 바뀌는 애니메이션) 다시 누르거나 두 번 눌러도 시작 화면까지
 * 빠져 내비게이션이 빈 화면(하단 탭도 없음)이 되지 않는다. 화면의 내용 안(그 화면의 생명 주기)에서 부른다.
 */
@Composable
private fun rememberBackAction(navController: NavController): () -> Unit = dropUnlessResumed {
    if (navController.previousBackStackEntry != null) navController.popBackStack()
}

/**
 * 녹음이 없을 때(IDLE) 앱이 죽기 전에 남은 녹음 묶음이 있으면 "저장 안 된 녹음이 있어요"를 묻는다(한 번에 하나씩, 오래된 것부터).
 * [이어서 하기]·[저장하기]는 녹음을 되살린 뒤 새 기록 녹음이면 오늘 읽기로, 다시 녹음이면 그 기록의 상세로 간다.
 */
@Composable
private fun RecordingRecovery(
    recorder: RecorderHub,
    snackbarHostState: SnackbarHostState,
    onOpenToday: () -> Unit,
    onOpenSession: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recording by recorder.state.collectAsStateWithLifecycle()
    val recoverable by recorder.recoverable.collectAsStateWithLifecycle()

    val goTo: (Take) -> Unit = { take ->
        when (take.purpose) {
            TakePurpose.NEW_SESSION -> onOpenToday()
            TakePurpose.RERECORD -> take.sessionId?.let(onOpenSession)
        }
    }
    val resume: (Take) -> Unit = { take ->
        recorder.resumeRecovered(take.id)
        goTo(take)
    }
    // 마이크 권한 창에 다녀오는 사이 화면이 다시 만들어져도 어느 녹음을 이으려 했는지 남긴다.
    var resumeAfterPermission by rememberSaveable { mutableStateOf<String?>(null) }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val takeId = resumeAfterPermission
        resumeAfterPermission = null
        val take = recoverable.firstOrNull { it.id == takeId }
        when {
            !granted -> scope.launch { snackbarHostState.showSnackbar("마이크 권한을 허용해야 이어서 녹음할 수 있어요.") }
            take != null -> resume(take)
        }
    }

    val take = recoverable.firstOrNull() ?: return
    if (recording.phase != RecordingPhase.IDLE) return
    RecordingRecoveryDialog(
        take = take,
        onResume = {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (granted) {
                resume(take)
            } else {
                resumeAfterPermission = take.id
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        },
        onOpen = {
            recorder.openRecovered(take.id)
            goTo(take)
        },
        onDiscard = { recorder.discardRecovered(take.id) }
    )
}

/** 아래 탭. 지금 화면이 탭 화면일 때만 보인다. 누르면 그 탭으로 간다([navigateToTab]). */
@Composable
internal fun RoleBottomBar(navController: NavController, tabs: List<BottomTab>) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    if (currentRoute in tabs.map { it.route }) {
        ReadingBottomBar(
            tabs = tabs,
            currentRoute = currentRoute,
            onSelect = navController::navigateToTab
        )
    }
}

/**
 * 탭 화면 [route]로 간다. 이미 그 화면이면 아무것도 하지 않는다. 시작 탭 위의 화면을 덜어 내되 상태는 남겨 두고, 같은 화면을 두 번
 * 쌓지 않으며, 남겨 둔 탭이면 되살린다. 아래 탭, 아이 홈의 달력 입구, 저장 안 된 녹음 창이 쓴다.
 *
 * 지금 화면은 부른 그때 내비게이션에서 읽는다. 전에는 화면을 그릴 때의 경로를 담은 지역 함수의 참조(`::go`)를 아래 탭에 넘겼다.
 * Kotlin은 담은 값이 달라도 같은 지역 함수의 참조를 같다고 보고, Compose는 인자가 같으니 탭의 클릭 처리를 처음 만든 것으로 계속 썼다.
 * 그래서 시작 탭의 경로가 남아, 다른 탭에서 시작 탭을 누르면 "이미 그 화면"으로 보고 가지 않았다(작업 15 기기 확인 F2).
 */
internal fun NavController.navigateToTab(route: String) {
    if (currentDestination?.route == route) return
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

internal fun buildTabs(role: UserRole, pendingCount: Int): List<BottomTab> =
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
