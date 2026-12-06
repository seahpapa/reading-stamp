package com.syntaxerror.readingstamp.ui.screens.settings

import android.Manifest
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syntaxerror.readingstamp.R
import com.syntaxerror.readingstamp.data.repository.AppSettings
import com.syntaxerror.readingstamp.media.TtsNarrator
import com.syntaxerror.readingstamp.ui.components.ParentQuizDialog
import com.syntaxerror.readingstamp.ui.components.SectionCard
import com.syntaxerror.readingstamp.ui.components.SectionTitle
import com.syntaxerror.readingstamp.ui.components.SpeedChips
import com.syntaxerror.readingstamp.util.FileStore
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    snackbarHostState: SnackbarHostState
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

    if (locked) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                Icons.Rounded.Lock,
                contentDescription = null,
                modifier = Modifier.size(44.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(12.dp))
            Text("부모님 확인이 필요해요", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            Text(
                text = "설정을 보거나 바꾸려면 곱셈 문제를 풀어 주세요.",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = { showUnlockQuiz = true },
                shape = RoundedCornerShape(50)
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
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text("설정", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "자녀 프로필, 원어민 음성, 알림, 백업을 관리해요",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ------------------------------------------------------- 프로필
        item {
            SectionCard {
                SectionTitle(
                    title = "자녀 프로필",
                    subtitle = "이름과 리딩 목표를 정해 주세요",
                    emoji = "🧒"
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = state.name,
                    onValueChange = viewModel::updateName,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("아이 이름") },
                    shape = RoundedCornerShape(16.dp)
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "하루 목표",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 10, 15, 20, 30).forEach { minutes ->
                        FilterChip(
                            selected = state.dailyGoalMin == minutes,
                            onClick = { viewModel.setDailyGoal(minutes) },
                            shape = RoundedCornerShape(50),
                            label = { Text("${minutes}분") }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "주간 목표",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (3..7).forEach { days ->
                        FilterChip(
                            selected = state.weeklyGoalDays == days,
                            onClick = { viewModel.setWeeklyGoal(days) },
                            shape = RoundedCornerShape(50),
                            label = { Text("주 ${days}회") }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = viewModel::saveProfile,
                    shape = RoundedCornerShape(50)
                ) { Text("프로필 저장") }
            }
        }

        // ------------------------------------------------------- 음성
        item {
            SectionCard {
                SectionTitle(
                    title = "원어민 음성",
                    subtitle = "미국식·영국식 발음과 기본 속도를 고르세요",
                    emoji = "🗣️"
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.settings.voiceLocale == AppSettings.VOICE_US,
                        onClick = { viewModel.setVoiceLocale(AppSettings.VOICE_US) },
                        shape = RoundedCornerShape(50),
                        label = { Text("🇺🇸 미국식 en-US") }
                    )
                    FilterChip(
                        selected = state.settings.voiceLocale == AppSettings.VOICE_UK,
                        onClick = { viewModel.setVoiceLocale(AppSettings.VOICE_UK) },
                        shape = RoundedCornerShape(50),
                        label = { Text("🇬🇧 영국식 en-GB") }
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "기본 속도",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
                        shape = RoundedCornerShape(50)
                    ) {
                        Icon(
                            Icons.Rounded.VolumeUp,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("미리듣기")
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "샘플 문장을 지금 목소리로 들려드려요",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // ------------------------------------------------------- 알림
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "매일 리딩 알림",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (state.settings.reminderEnabled) {
                                "매일 ${state.reminderTimeText}에 알려드려요"
                            } else {
                                "알림이 꺼져 있어요 · Android 13+ 알림 권한 필요"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.settings.reminderEnabled,
                        onCheckedChange = onReminderToggle
                    )
                }
                if (state.settings.reminderEnabled) {
                    TextButton(onClick = { timePicker.show() }) {
                        Text("시간 바꾸기 (${state.reminderTimeText})")
                    }
                }
            }
        }

        // ------------------------------------------------------- 부모 잠금
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "부모 잠금",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "설정 변경·기록 삭제 시 곱셈 퀴즈를 물어요",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.settings.parentLockEnabled,
                        onCheckedChange = { enabled ->
                            unlocked = true
                            viewModel.setParentLock(enabled)
                        }
                    )
                }
            }
        }

        // ------------------------------------------------------- 백업
        item {
            SectionCard {
                SectionTitle(
                    title = "백업 & 복원",
                    subtitle = "기록·녹음·사진을 ZIP 파일 하나로 보관해요",
                    emoji = "💾"
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { exportLauncher.launch(context.getString(R.string.backup_file_name)) },
                        enabled = !state.isBusy,
                        shape = RoundedCornerShape(50)
                    ) { Text("내보내기") }
                    OutlinedButton(
                        onClick = {
                            importLauncher.launch(
                                arrayOf("application/zip", "application/octet-stream")
                            )
                        },
                        enabled = !state.isBusy,
                        shape = RoundedCornerShape(50)
                    ) { Text("불러오기") }
                }
                if (state.isBusy) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("처리 중이에요…", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "저장 공간 · 녹음 ${FileStore.formatBytes(state.audioUsageBytes)} / " +
                        "사진 ${FileStore.formatBytes(state.photoUsageBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "복원한 기록은 기존 기록에 더해져요. 사진은 저작권 보호를 위해 공유되지 않아요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                    "또박리딩 v1.0.0 · 100% 무료 · 광고 없음",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "모든 기록은 이 기기 안에만 저장되며, 서버로 전송되지 않아요.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
