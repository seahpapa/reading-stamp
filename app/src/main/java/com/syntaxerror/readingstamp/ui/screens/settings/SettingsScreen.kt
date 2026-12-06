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
import androidx.compose.material.icons.rounded.Lock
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syntaxerror.readingstamp.BuildConfig
import com.syntaxerror.readingstamp.R
import com.syntaxerror.readingstamp.data.repository.AppSettings
import com.syntaxerror.readingstamp.media.TtsNarrator
import com.syntaxerror.readingstamp.ui.components.ListRow
import com.syntaxerror.readingstamp.ui.components.ParentQuizDialog
import com.syntaxerror.readingstamp.ui.components.SectionCard
import com.syntaxerror.readingstamp.ui.components.SectionTitle
import com.syntaxerror.readingstamp.ui.components.SpeedChips
import com.syntaxerror.readingstamp.ui.theme.Blue
import com.syntaxerror.readingstamp.ui.theme.BlueSoft
import com.syntaxerror.readingstamp.ui.theme.CardBorder
import com.syntaxerror.readingstamp.ui.theme.CardWhite
import com.syntaxerror.readingstamp.ui.theme.Success
import com.syntaxerror.readingstamp.ui.theme.TextMain
import com.syntaxerror.readingstamp.ui.theme.TextSub
import com.syntaxerror.readingstamp.util.FileStore
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    snackbarHostState: SnackbarHostState,
    onRequestChildMode: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val tts = viewModel.tts
    DisposableEffect(tts) {
        onDispose { tts.stop() }
    }
    LaunchedEffect(state.settings.voiceLocale) {
        tts.setVoice(state.settings.voiceLocale)
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    var unlocked by rememberSaveable { mutableStateOf(false) }
    var showUnlockQuiz by remember { mutableStateOf(false) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var showStorageDialog by remember { mutableStateOf(false) }
    val locked = state.settings.parentLockEnabled && !unlocked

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

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(viewModel::importBackup) }

    // ------------------------------------------------------------- 부모 잠금
    if (locked) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(BlueSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(30.dp),
                    tint = Blue
                )
            }
            Spacer(Modifier.height(16.dp))
            Text("부모님 확인이 필요해요", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            Text(
                text = "설정을 보거나 바꾸려면 곱셈 문제를 풀어 주세요.",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = TextSub
            )
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = { showUnlockQuiz = true },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Blue)
            ) { Text("부모님 확인") }
        }
        if (showUnlockQuiz) {
            ParentQuizDialog(
                onDismiss = { showUnlockQuiz = false },
                onSuccess = {
                    showUnlockQuiz = false
                    unlocked = true
                },
                title = "부모님 확인",
                message = "설정을 열려면 곱셈 문제를 풀어 주세요."
            )
        }
        return
    }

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
                ListRow(
                    title = "부모 모드 잠금",
                    subtitle = "삭제·설정 변경 시 곱셈 퀴즈",
                    status = if (state.settings.parentLockEnabled) "켜짐" else "꺼짐",
                    statusColor = if (state.settings.parentLockEnabled) Blue else TextSub,
                    onClick = {
                        unlocked = true
                        viewModel.setParentLock(!state.settings.parentLockEnabled)
                    },
                    trailing = {
                        Switch(
                            checked = state.settings.parentLockEnabled,
                            onCheckedChange = { enabled ->
                                unlocked = true
                                viewModel.setParentLock(enabled)
                            },
                            colors = blueSwitchColors()
                        )
                    }
                )
                ListRow(
                    title = "아이 모드로 전환",
                    subtitle = "같은 폰을 아이 화면으로 바꿔요 · 기록은 그대로",
                    status = "전환",
                    onClick = onRequestChildMode
                )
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
                Spacer(Modifier.height(4.dp))
                Text(
                    "모든 기록은 이 기기 안에만 저장되고 서버로 전송되지 않아요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSub,
                    textAlign = TextAlign.Center
                )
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
                        "녹음과 사진은 이 기기 안에만 저장돼요. 백업 파일로 다른 기기에 옮길 수 있어요.",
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
                    label = { Text("아이 이름") },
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
