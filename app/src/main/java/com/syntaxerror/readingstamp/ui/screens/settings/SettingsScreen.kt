package com.syntaxerror.readingstamp.ui.screens.settings

import com.syntaxerror.readingstamp.ui.theme.SwitchTrackOff
import com.syntaxerror.readingstamp.ui.theme.Dimens
import android.Manifest
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import com.syntaxerror.readingstamp.ui.components.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syntaxerror.readingstamp.BuildConfig
import com.syntaxerror.readingstamp.R
import com.syntaxerror.readingstamp.data.repository.AppSettings
import com.syntaxerror.readingstamp.media.TtsNarrator
import com.syntaxerror.readingstamp.translate.ModelState
import com.syntaxerror.readingstamp.translate.WordTranslator
import com.syntaxerror.readingstamp.ui.components.ListRow
import com.syntaxerror.readingstamp.ui.components.SectionCard
import com.syntaxerror.readingstamp.ui.components.SectionTitle
import com.syntaxerror.readingstamp.ui.components.SpeedChips
import com.syntaxerror.readingstamp.ui.components.rememberPauseRecordingForSpeech
import com.syntaxerror.readingstamp.ui.parent.PinChangeDialog
import com.syntaxerror.readingstamp.ui.parent.PinChangeViewModel
import com.syntaxerror.readingstamp.ui.theme.Blue
import com.syntaxerror.readingstamp.ui.theme.BlueSoft
import com.syntaxerror.readingstamp.ui.theme.CardBorder
import com.syntaxerror.readingstamp.ui.theme.CardWhite
import com.syntaxerror.readingstamp.ui.theme.ErrorRed
import com.syntaxerror.readingstamp.ui.theme.Success
import com.syntaxerror.readingstamp.ui.theme.TextMain
import com.syntaxerror.readingstamp.ui.theme.TextSub
import com.syntaxerror.readingstamp.util.FileStore
import com.syntaxerror.readingstamp.util.openPrivacyPolicy
import kotlinx.coroutines.launch

/**
 * 부모 화면과 가족 화면의 설정. 부모 화면은 부모 PIN으로만 열리므로 여기서는 다시 묻지 않는다.
 * [pinChange]는 '부모 PIN 바꾸기' 창, [onSwitchToChild]는 '아이 화면으로'(바로 아이 화면)다.
 * [parentGate]가 false(부모 문이 꺼진 가족 화면)면 PIN도 아이 화면도 없으므로 그 두 줄과 [PinChangeDialog]를 그리지 않는다.
 * [translator]는 '번역 데이터' 줄이 쓴다: 화면이 열릴 때 기기에 있는지 보고, 줄을 누르면 받거나(없거나 받지 못했을 때) 지울지 묻는다.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    pinChange: PinChangeViewModel,
    snackbarHostState: SnackbarHostState,
    translator: WordTranslator,
    parentGate: Boolean = true,
    onSwitchToChild: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val pinChangeState by pinChange.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val tts = viewModel.tts
    DisposableEffect(tts) {
        onDispose { tts.stop() }
    }
    LaunchedEffect(state.settings.voiceLocale) {
        tts.setVoice(state.settings.voiceLocale)
    }
    // 아이가 녹음하던 채로 부모 화면에 왔을 수 있다. 미리듣기 소리가 녹음에 들어가지 않게 읽기 전에 녹음을 일시정지한다.
    val pauseRecording = rememberPauseRecordingForSpeech()

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    LaunchedEffect(pinChangeState.message) {
        pinChangeState.message?.let {
            snackbarHostState.showSnackbar(it)
            pinChange.consumeMessage()
        }
    }

    var showProfileDialog by remember { mutableStateOf(false) }
    var showStorageDialog by remember { mutableStateOf(false) }

    // ------------------------------------------------------------- 번역 데이터
    // 화면을 열 때 번역 데이터가 기기에 있는지 본다(이미 알고 있거나 무언가 도는 중이면 아무것도 하지 않는다).
    val translationState by translator.state.collectAsStateWithLifecycle()
    LaunchedEffect(translator) { translator.refresh() }
    var showTranslationDeleteConfirm by remember { mutableStateOf(false) }
    val onTranslationDataClick: (() -> Unit)? = when (TranslationDataRules.action(translationState)) {
        TranslationDataRules.Action.NONE -> null
        TranslationDataRules.Action.DOWNLOAD -> translator::ensureModel
        TranslationDataRules.Action.ASK_DELETE -> ({ showTranslationDeleteConfirm = true })
    }

    // ------------------------------------------------------------- 알림 권한
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.setReminderEnabled(true)
        } else {
            scope.launch {
                snackbarHostState.showSnackbar("알림 권한을 허용해야 리딩 알림을 켤 수 있어요.")
            }
        }
    }

    val onReminderToggle: (Boolean) -> Unit = { enabled ->
        if (!enabled) {
            viewModel.setReminderEnabled(false)
        } else {
            val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            if (needsPermission) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                viewModel.setReminderEnabled(true)
            }
        }
    }

    val timePicker = remember(state.settings.reminderHour, state.settings.reminderMinute) {
        TimePickerDialog(
            context,
            { _, hour, minute -> viewModel.setReminderTime(hour, minute) },
            state.settings.reminderHour,
            state.settings.reminderMinute,
            false
        )
    }

    // ------------------------------------------------------------- 백업
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri -> uri?.let(viewModel::exportBackup) }

    // 고른 파일은 확인 창(아래 ImportConfirmDialog)에서 [불러오기]를 눌러야 불러온다.
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(viewModel::requestImport) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = Dimens.screenPadding,
            end = Dimens.screenPadding,
            top = Dimens.screenTop,
            bottom = Dimens.screenBottom
        ),
        verticalArrangement = Arrangement.spacedBy(Dimens.cardGap)
    ) {
        item {
            Column {
                Text("설정", style = MaterialTheme.typography.headlineSmall, color = TextMain)
                Spacer(Modifier.height(3.dp))
                Text(
                    "아이 프로필, 알림, 백업을 관리해요",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSub
                )
            }
        }

        // ------------------------------------------------------- 프로필
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(BlueSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = state.profile?.name?.take(1) ?: "아",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Blue
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = state.profile?.name ?: "우리 아이",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextMain
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "목표: 주 ${state.weeklyGoalDays}회 · 하루 ${state.dailyGoalMin}분",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSub
                        )
                    }
                    Surface(
                        onClick = { showProfileDialog = true },
                        shape = RoundedCornerShape(50),
                        color = BlueSoft
                    ) {
                        Text(
                            text = "수정",
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Blue
                        )
                    }
                }
            }
        }

        // ------------------------------------------------------- 설정 리스트
        item {
            SectionCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                ListRow(
                    title = "매일 리딩 알림",
                    subtitle = if (state.settings.reminderEnabled) {
                        "탭해서 시간 바꾸기"
                    } else {
                        "알림이 꺼져 있어요"
                    },
                    status = if (state.settings.reminderEnabled) {
                        "${koreanTime(state.settings.reminderHour, state.settings.reminderMinute)} · 켜짐"
                    } else {
                        "꺼짐"
                    },
                    statusColor = if (state.settings.reminderEnabled) Blue else TextSub,
                    onClick = {
                        if (state.settings.reminderEnabled) timePicker.show() else onReminderToggle(true)
                    },
                    trailing = {
                        Switch(
                            checked = state.settings.reminderEnabled,
                            onCheckedChange = onReminderToggle,
                            colors = blueSwitchColors()
                        )
                    }
                )
                // 부모 PIN 바꾸기와 아이 화면 전환은 부모 문이 있을 때만 쓴다(가족 화면에는 둘 다 없다).
                if (parentGate) {
                    ListRow(
                        title = "부모 PIN 바꾸기",
                        subtitle = "부모 화면을 여는 PIN을 바꿔요 · 복구 코드는 그대로",
                        status = "바꾸기",
                        onClick = pinChange::open
                    )
                    ListRow(
                        title = "아이 화면으로",
                        subtitle = "아이에게 건네기 전에 눌러요 · 부모 화면은 PIN으로 다시 열어요",
                        status = "전환",
                        onClick = onSwitchToChild
                    )
                }
                ListRow(
                    title = "기록 백업 파일 내보내기",
                    subtitle = "기기 파일로 ZIP 내보내기 (무료)",
                    status = "내보내기",
                    onClick = {
                        if (!state.isBusy) {
                            exportLauncher.launch(context.getString(R.string.backup_file_name))
                        }
                    }
                )
                ListRow(
                    title = "백업 파일 불러오기",
                    subtitle = "내보낸 ZIP 파일 복원",
                    status = "불러오기",
                    onClick = {
                        if (!state.isBusy) {
                            importLauncher.launch(
                                arrayOf("application/zip", "application/octet-stream")
                            )
                        }
                    }
                )
                ListRow(
                    title = "저장 공간 확인",
                    subtitle = "녹음 ${state.sessionCount}건 · " +
                        "${FileStore.formatBytes(state.audioUsageBytes + state.photoUsageBytes)} 사용 중",
                    status = "보기",
                    divider = false,
                    onClick = {
                        viewModel.refreshStorage()
                        showStorageDialog = true
                    }
                )
                if (state.isBusy) {
                    Row(
                        modifier = Modifier.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Blue
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("처리 중이에요…", style = MaterialTheme.typography.labelSmall, color = TextSub)
                    }
                }
            }
        }

        // ------------------------------------------------------- 음성
        item {
            SectionCard {
                SectionTitle(
                    title = "원어민 음성",
                    subtitle = "미국식·영국식 발음과 기본 속도를 고르세요"
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VoiceChip(
                        label = "🇺🇸 미국식 en-US",
                        selected = state.settings.voiceLocale == AppSettings.VOICE_US,
                        onClick = { viewModel.setVoiceLocale(AppSettings.VOICE_US) },
                        modifier = Modifier.weight(1f)
                    )
                    VoiceChip(
                        label = "🇬🇧 영국식 en-GB",
                        selected = state.settings.voiceLocale == AppSettings.VOICE_UK,
                        onClick = { viewModel.setVoiceLocale(AppSettings.VOICE_UK) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "기본 속도",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSub
                    )
                    Spacer(Modifier.width(10.dp))
                    SpeedChips(
                        options = AppSettings.SPEED_OPTIONS,
                        selected = state.settings.speechRate,
                        onSelect = viewModel::setSpeechRate
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = {
                            pauseRecording()
                            tts.speak(
                                TtsNarrator.SAMPLE_SENTENCE,
                                state.settings.speechRate
                            )
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, CardBorder)
                    ) {
                        Icon(
                            Icons.Rounded.VolumeUp,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = Blue
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("미리듣기", color = TextMain)
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "샘플 문장을 지금 목소리로 들려드려요",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSub
                    )
                }
            }
        }

        // ------------------------------------------------------- 번역 데이터
        item {
            SectionCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                ListRow(
                    title = "번역 데이터",
                    subtitle = TranslationDataRules.subtitle(translationState),
                    status = TranslationDataRules.statusLabel(translationState),
                    statusColor = when (translationState) {
                        ModelState.Ready, ModelState.Downloading -> Blue
                        is ModelState.Failed -> ErrorRed
                        else -> TextSub
                    },
                    divider = false,
                    onClick = onTranslationDataClick
                )
            }
        }

        // ------------------------------------------------------- 정보
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "또박리딩 v${BuildConfig.VERSION_NAME} · 100% 무료 · 광고 없음",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSub
                )
                PRIVACY_NOTICES.forEach { notice ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        notice,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSub,
                        textAlign = TextAlign.Center
                    )
                }
                PrivacyPolicyLink(snackbarHostState)
            }
        }
    }

    if (showProfileDialog) {
        ProfileEditDialog(
            name = state.name,
            dailyGoalMin = state.dailyGoalMin,
            weeklyGoalDays = state.weeklyGoalDays,
            onName = viewModel::updateName,
            onDailyGoal = viewModel::setDailyGoal,
            onWeeklyGoal = viewModel::setWeeklyGoal,
            onDismiss = { showProfileDialog = false },
            onSave = {
                showProfileDialog = false
                viewModel.saveProfile()
            }
        )
    }

    if (showStorageDialog) {
        AlertDialog(
            onDismissRequest = { showStorageDialog = false },
            title = { Text("저장 공간") },
            text = {
                Column {
                    StorageLine("녹음 파일", FileStore.formatBytes(state.audioUsageBytes))
                    Spacer(Modifier.height(8.dp))
                    StorageLine("페이지 사진", FileStore.formatBytes(state.photoUsageBytes))
                    Spacer(Modifier.height(8.dp))
                    StorageLine("기록", "${state.sessionCount}건")
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "녹음과 사진은 이 기기 안에 저장돼요. 공유를 누를 때만 문자·카톡으로 나가요. " +
                            "백업 파일로 다른 기기에 옮길 수 있어요.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSub
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showStorageDialog = false }) { Text("닫기") }
            }
        )
    }

    if (showTranslationDeleteConfirm) {
        TranslationDeleteDialog(
            onConfirm = {
                showTranslationDeleteConfirm = false
                translator.deleteModel()
            },
            onDismiss = { showTranslationDeleteConfirm = false }
        )
    }

    if (state.pendingImport != null) {
        ImportConfirmDialog(
            onConfirm = viewModel::confirmImport,
            onDismiss = viewModel::cancelImport
        )
    }

    if (parentGate) {
        PinChangeDialog(viewModel = pinChange)
    }
}

/**
 * 설정 맨 아래의 개인정보 안내(설계 6.7·9장): 기록이 있는 곳, 사진 속 글자 읽기(ML Kit)가 구글에 보내는 것,
 * 한국어 번역 데이터는 처음 한 번 구글에서 받는 것, 번역(ML Kit)도 구글에 기기·앱 정보를 보내는 것,
 * 단어와 문장은 기기 밖으로 나가지 않는 것(1.3.2). 마지막 안내 글은 README 3장과 설계 9장에 그대로 옮겨 적혀 있다.
 */
private val PRIVACY_NOTICES = listOf(
    "모든 기록은 이 기기 안에 저장돼요. 공유를 누를 때만 문자·카톡으로 나가요.",
    "사진 속 글자 읽기(구글 ML Kit)는 기기 안에서 하지만, 구글에 기기와 앱 정보를 보내요.",
    "한국어 번역 데이터(약 40MB)는 처음 한 번 구글에서 받아요. 번역(구글 ML Kit)도 구글에 기기와 앱 정보를 보내요(글자 읽기와 같아요). 단어와 문장은 기기 밖으로 나가지 않아요."
)

/**
 * 개인정보 안내 글 아래의 "개인정보 처리방침 보기" 줄(1.3.4). 구글 정책이 방침 링크를 상점뿐 아니라 앱 안에도 두라고 한다.
 * 누르면 기본 브라우저로 방침 페이지를 연다([openPrivacyPolicy]). 열 브라우저가 없으면 짧은 안내만 보인다.
 */
@Composable
internal fun PrivacyPolicyLink(snackbarHostState: SnackbarHostState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Box(
        modifier = Modifier
            .heightIn(min = Dimens.touchMin)
            .clickable(role = Role.Button) {
                if (!openPrivacyPolicy(context)) {
                    scope.launch { snackbarHostState.showSnackbar("브라우저를 열 수 없어요.") }
                }
            }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "개인정보 처리방침 보기",
            style = MaterialTheme.typography.labelMedium,
            color = Blue,
            textDecoration = TextDecoration.Underline
        )
    }
}

/** 받아 둔 번역 데이터를 지우기 전에 한 번 묻는다. 지워도 다시 받으면 되지만 용량이 크므로(약 40MB) 실수로 지우지 않게 한다. */
@Composable
private fun TranslationDeleteDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("번역 데이터를 지울까요?") },
        text = { Text("다시 쓰려면 한 번 더 받아야 해요") },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Blue)
            ) { Text("지우기") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}

/** 백업을 불러오기 전에 기존 기록에 더해진다는 것을 확인받는다. */
@Composable
private fun ImportConfirmDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("백업 파일 불러오기") },
        text = { Text("기존 기록에 더해집니다. 이미 있는 기록은 건너뛰어요.") },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Blue)
            ) { Text("불러오기") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}

// ------------------------------------------------------------------ 행

@Composable
private fun blueSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = Blue,
    checkedBorderColor = Blue,
    uncheckedThumbColor = Color.White,
    uncheckedTrackColor = SwitchTrackOff,
    uncheckedBorderColor = SwitchTrackOff
)

@Composable
private fun StorageLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = TextSub, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = TextMain)
    }
}

@Composable
private fun VoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = if (selected) Blue else CardWhite,
        border = if (selected) null else BorderStroke(1.dp, CardBorder)
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = Dimens.touchMin)
                .padding(horizontal = 6.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) Color.White else TextMain,
                maxLines = 1
            )
        }
    }
}

// ------------------------------------------------------------------ 프로필 수정

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileEditDialog(
    name: String,
    dailyGoalMin: Int,
    weeklyGoalDays: Int,
    onName: (String) -> Unit,
    onDailyGoal: (Int) -> Unit,
    onWeeklyGoal: (Int) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("아이 프로필") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = onName,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("별명") },
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Blue,
                        unfocusedBorderColor = CardBorder,
                        cursorColor = Blue
                    )
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    "하루 목표",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSub
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 10, 15, 20, 30).forEach { minutes ->
                        GoalChip(
                            label = "${minutes}분",
                            selected = dailyGoalMin == minutes,
                            onClick = { onDailyGoal(minutes) }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "주간 목표",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSub
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (3..7).forEach { days ->
                        GoalChip(
                            label = "주 ${days}회",
                            selected = weeklyGoalDays == days,
                            onClick = { onWeeklyGoal(days) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSave,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Blue)
            ) { Text("저장") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}

@Composable
private fun GoalChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) Blue else CardWhite,
        border = if (selected) null else BorderStroke(1.dp, CardBorder)
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color.White else TextMain
        )
    }
}

private fun koreanTime(hour: Int, minute: Int): String {
    val amPm = if (hour < 12) "오전" else "오후"
    val displayHour = when {
        hour == 0 -> 12
        hour > 12 -> hour - 12
        else -> hour
    }
    return "%s %d:%02d".format(amPm, displayHour, minute)
}
