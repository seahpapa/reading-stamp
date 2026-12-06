package com.syntaxerror.readingstamp.ui.screens.home

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syntaxerror.readingstamp.ReadingStampApp
import com.syntaxerror.readingstamp.data.local.ReadingSessionEntity
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.formatDuration
import com.syntaxerror.readingstamp.data.model.formatFriendlyDate
import com.syntaxerror.readingstamp.data.model.toDbDate
import com.syntaxerror.readingstamp.media.AudioPlayerManager
import com.syntaxerror.readingstamp.media.AudioRecorderManager
import com.syntaxerror.readingstamp.media.RecordedAudio
import com.syntaxerror.readingstamp.media.TtsNarrator
import com.syntaxerror.readingstamp.ui.components.AudioScrubber
import com.syntaxerror.readingstamp.ui.components.CategoryChip
import com.syntaxerror.readingstamp.ui.components.EmptyState
import com.syntaxerror.readingstamp.ui.components.KeepScreenOn
import com.syntaxerror.readingstamp.ui.components.PhotoThumb
import com.syntaxerror.readingstamp.ui.components.Pill
import com.syntaxerror.readingstamp.ui.components.SectionCard
import com.syntaxerror.readingstamp.ui.components.SectionTitle
import com.syntaxerror.readingstamp.ui.components.StarRatingDisplay
import com.syntaxerror.readingstamp.ui.components.StarRatingSelector
import com.syntaxerror.readingstamp.ui.components.StatColumn
import com.syntaxerror.readingstamp.ui.components.Waveform
import com.syntaxerror.readingstamp.ui.components.categoryColor
import com.syntaxerror.readingstamp.ui.components.rememberAudioPlayerManager
import com.syntaxerror.readingstamp.ui.theme.Amber
import com.syntaxerror.readingstamp.ui.theme.Coral
import com.syntaxerror.readingstamp.ui.theme.Teal
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    snackbarHostState: SnackbarHostState,
    onOpenCalendar: () -> Unit,
    onOpenDetail: (Long) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val app = context.applicationContext as ReadingStampApp
    val scope = rememberCoroutineScope()

    // ---------------------------------------------------------------- 녹음기
    val recorder = remember { AudioRecorderManager(context) }
    DisposableEffect(recorder) {
        onDispose { recorder.release() }
    }
    val recorderState by recorder.state.collectAsStateWithLifecycle()
    val elapsedSec by recorder.elapsedSec.collectAsStateWithLifecycle()
    var wave by remember { mutableStateOf(List(42) { 0.06f }) }
    var recorded by remember { mutableStateOf<RecordedAudio?>(null) }

    val previewPlayer = rememberAudioPlayerManager()
    val previewPlaying by previewPlayer.isPlaying.collectAsStateWithLifecycle()

    // ---------------------------------------------------------------- TTS
    val tts = remember { TtsNarrator(context) }
    DisposableEffect(tts) {
        onDispose { tts.shutdown() }
    }
    LaunchedEffect(state.voiceLocale) { tts.setVoice(state.voiceLocale) }

    KeepScreenOn(recorderState != AudioRecorderManager.State.IDLE)

    LaunchedEffect(recorderState) {
        if (recorderState == AudioRecorderManager.State.IDLE) return@LaunchedEffect
        while (true) {
            wave = wave.drop(1) + recorder.amplitude.value.coerceAtLeast(0.05f)
            delay(90)
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    LaunchedEffect(state.justSavedId) {
        if (state.justSavedId != 0L) {
            previewPlayer.stop()
            recorded = null
        }
    }

    // ---------------------------------------------------------------- 시작/정지
    val startRecording: () -> Unit = {
        if (recorded != null) {
            previewPlayer.stop()
            recorded = null
        }
        val file = app.files.newAudioFile()
        if (!recorder.start(file)) {
            scope.launch { snackbarHostState.showSnackbar("녹음을 시작하지 못했어요. 마이크를 확인해 주세요.") }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startRecording()
        } else {
            scope.launch { snackbarHostState.showSnackbar("마이크 권한을 허용해야 녹음할 수 있어요.") }
        }
    }

    val requestStart: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) startRecording() else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    val stopRecording: () -> Unit = {
        val result = recorder.stop()
        if (result != null) {
            recorded = result
        } else {
            scope.launch { snackbarHostState.showSnackbar("녹음이 너무 짧아요. 다시 녹음해 주세요.") }
        }
    }

    // ---------------------------------------------------------------- 사진
    var cameraTemp by remember { mutableStateOf<File?>(null) }
    val takePictureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { saved ->
        val temp = cameraTemp
        cameraTemp = null
        if (saved && temp != null) viewModel.addCameraPhoto(temp) else temp?.delete()
    }
    val launchCamera: () -> Unit = {
        val temp = app.files.newCameraTempFile()
        runCatching { temp.createNewFile() }
        cameraTemp = temp
        runCatching {
            takePictureLauncher.launch(app.files.cameraContentUri(temp))
        }.onFailure {
            scope.launch { snackbarHostState.showSnackbar("카메라를 열 수 없어요.") }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(HomeViewModel.MAX_PHOTOS)
    ) { uris -> viewModel.addPhotosFromUris(uris) }

    var showListeningSheet by remember { mutableStateOf(false) }

    // ---------------------------------------------------------------- 화면
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Column {
                        Text(
                            text = "오늘의 리딩",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = formatFriendlyDate(LocalDate.now().toDbDate()),
                            style = MaterialTheme.typography.headlineSmall
                        )
                    }
                }

                item {
                    SummaryBanner(
                        state = state,
                        onOpenCalendar = onOpenCalendar
                    )
                }

                item {
                    QuickStartCard(
                        state = state,
                        onCategory = viewModel::selectCategory,
                        onTitle = viewModel::updateTitle,
                        onRecentTitle = viewModel::useRecentTitle
                    )
                }

                item {
                    PhotoCard(
                        state = state,
                        photoFile = { name -> app.files.resolvePhoto(name) },
                        onCamera = launchCamera,
                        onGallery = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onRemove = viewModel::removePhoto
                    )
                }

                item {
                    NativeListeningCard(
                        state = state,
                        onOpen = {
                            showListeningSheet = true
                            viewModel.extractTextIfNeeded()
                        }
                    )
                }

                if (state.todaySessions.isNotEmpty()) {
                    item {
                        SectionCard {
                            SectionTitle(
                                title = "오늘 기록 ${state.todaySessions.size}개",
                                subtitle = "탭하면 녹음을 듣고 부모 확인을 할 수 있어요",
                                emoji = "🗂️"
                            )
                            Spacer(Modifier.height(10.dp))
                            state.todaySessions.take(4).forEach { session ->
                                TodaySessionRow(
                                    session = session,
                                    onClick = { onOpenDetail(session.id) }
                                )
                            }
                        }
                    }
                }

                item {
                    Text(
                        text = "촬영한 사진은 기기 내부에만 저장되며, 개인 학습 확인용으로만 사용해 주세요.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    )
                }
            }

            RecordDock(
                recorderState = recorderState,
                elapsedSec = elapsedSec,
                wave = wave,
                recorded = recorded,
                previewPlayer = previewPlayer,
                previewPlaying = previewPlaying,
                onStart = requestStart,
                onPause = { recorder.pause() },
                onResume = { recorder.resume() },
                onStop = stopRecording,
                onCancel = {
                    recorder.cancel()
                    recorded = null
                },
                onRetake = {
                    previewPlayer.stop()
                    recorded?.file?.delete()
                    recorded = null
                    requestStart()
                },
                onSave = {
                    val result = recorded
                    if (result == null) {
                        scope.launch { snackbarHostState.showSnackbar("먼저 녹음해 주세요.") }
                    } else if (!state.titleReady) {
                        scope.launch { snackbarHostState.showSnackbar("책 제목을 먼저 입력해 주세요.") }
                    } else {
                        viewModel.saveRecorded(result.file, result.durationSec)
                    }
                },
                onPreviewToggle = {
                    recorded?.let { previewPlayer.toggle(it.file) }
                }
            )
        }

        if (showListeningSheet) {
            NativeListeningSheet(
                sentences = state.extracted?.sentences.orEmpty(),
                scannedPhotos = state.extracted?.scannedPhotos ?: 0,
                isExtracting = state.isExtracting,
                hasPhotos = state.hasPhotos,
                speechRate = state.speechRate,
                tts = tts,
                onRetry = viewModel::extractText,
                onDismiss = { showListeningSheet = false }
            )
        }
    }

    if (state.justSavedId != 0L) {
        var completionRating by remember(state.justSavedId) { mutableIntStateOf(0) }
        AlertDialog(
            onDismissRequest = { viewModel.completeSave(0) },
            title = {
                Text("오늘 출석 도장 완료! 🎉", style = MaterialTheme.typography.titleLarge)
            },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "오늘 리딩을 마쳤어요.\n스스로 몇 점짜리 리딩이었나요?",
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    StarRatingSelector(
                        rating = completionRating,
                        onRatingChange = { completionRating = it }
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = when (completionRating) {
                            1 -> "오늘은 조금 아쉬웠어요. 내일 다시 해 봐요!"
                            2 -> "잘했어요! 👏"
                            3 -> "최고의 리딩이었어요! ⭐"
                            else -> "별을 눌러 스스로 평가해 보세요"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.completeSave(completionRating) }) {
                    Text(if (completionRating == 0) "도장만 찍기" else "도장 찍기")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.completeSave(0) }) { Text("나중에") }
            }
        )
    }
}

// ------------------------------------------------------------------ 요약 배너

@Composable
private fun SummaryBanner(state: HomeUiState, onOpenCalendar: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.linearGradient(
                    listOf(Coral.copy(alpha = 0.16f), Amber.copy(alpha = 0.12f))
                )
            )
            .padding(18.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "안녕, ${state.profileName}!",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "하루 목표 ${state.dailyGoalMin}분 리딩",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Pill(
                    text = if (state.stats.streakDays > 0) {
                        "🔥 ${state.stats.streakDays}일 연속"
                    } else {
                        "오늘부터 시작!"
                    },
                    color = Coral
                )
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                StatColumn(
                    value = "${state.stats.monthDays}일",
                    label = "이달 출석",
                    accent = Teal,
                    modifier = Modifier.weight(1f)
                )
                StatColumn(
                    value = "${state.stats.todayCount}건",
                    label = "오늘 기록",
                    accent = Coral,
                    modifier = Modifier.weight(1f)
                )
                StatColumn(
                    value = if (state.stats.todayDone) "완료" else "아직",
                    label = "오늘 상태",
                    accent = Amber,
                    modifier = Modifier.weight(1f)
                )
            }

            if (state.stats.pendingCount > 0) {
                Spacer(Modifier.height(14.dp))
                Surface(
                    onClick = onOpenCalendar,
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.CalendarMonth,
                            contentDescription = null,
                            tint = Coral,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "확인 대기중 ${state.stats.pendingCount}건 · 부모 확인하기",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ 빠른 시작

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickStartCard(
    state: HomeUiState,
    onCategory: (ReadingCategory) -> Unit,
    onTitle: (String) -> Unit,
    onRecentTitle: (String) -> Unit
) {
    SectionCard {
        SectionTitle(
            title = "오늘 읽을 것",
            subtitle = "유형을 고르고 책 제목을 적어 주세요",
            emoji = "✏️"
        )
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReadingCategory.entries.forEach { category ->
                CategoryChip(
                    category = category,
                    selected = state.category == category,
                    onClick = { onCategory(category) }
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = state.title,
            onValueChange = onTitle,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("책 제목") },
            placeholder = { Text("예: The Very Hungry Caterpillar") },
            shape = RoundedCornerShape(16.dp)
        )
        if (state.recentTitles.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "최근 읽은 책",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.recentTitles.forEach { title ->
                    Surface(
                        onClick = { onRecentTitle(title) },
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                        )
                    ) {
                        Text(
                            text = title,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ 사진

@Composable
private fun PhotoCard(
    state: HomeUiState,
    photoFile: (String) -> File?,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onRemove: (String) -> Unit
) {
    SectionCard {
        SectionTitle(
            title = "페이지 사진",
            subtitle = "선택 사항 · 최대 ${HomeViewModel.MAX_PHOTOS}장",
            emoji = "📷"
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.photoNames.forEach { name ->
                Box {
                    PhotoThumb(
                        file = photoFile(name),
                        modifier = Modifier.size(84.dp)
                    )
                    Surface(
                        onClick = { onRemove(name) },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(22.dp),
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.55f)
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "사진 빼기",
                            tint = Color.White,
                            modifier = Modifier.padding(4.dp)
                        )
                    }
                }
            }
            if (state.photoNames.size < HomeViewModel.MAX_PHOTOS) {
                AddPhotoTile(
                    icon = Icons.Rounded.PhotoCamera,
                    label = "촬영",
                    onClick = onCamera
                )
                AddPhotoTile(
                    icon = Icons.Rounded.PhotoLibrary,
                    label = "앨범",
                    onClick = onGallery
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "촬영한 사진은 기기 내부에만 저장되며, 개인 학습 확인용으로만 사용해 주세요.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AddPhotoTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(84.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxSize()
        ) {
            Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ------------------------------------------------------------------ 원어민 듣기 카드

@Composable
private fun NativeListeningCard(state: HomeUiState, onOpen: () -> Unit) {
    SectionCard(color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f)) {
        SectionTitle(
            title = "원어민 먼저 듣기",
            subtitle = "사진 속 영어 본문을 찾아 원어민 발음으로 들려줘요",
            emoji = "🎧"
        )
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(
                onClick = onOpen,
                enabled = state.hasPhotos,
                shape = RoundedCornerShape(50)
            ) {
                Icon(Icons.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (state.extracted != null) "문장 다시 보기" else "원어민 먼저 듣기")
            }
            Spacer(Modifier.width(10.dp))
            when {
                !state.hasPhotos -> Text(
                    "사진을 먼저 붙여 주세요",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                state.isExtracting -> Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("본문 읽는 중", style = MaterialTheme.typography.labelSmall)
                }

                state.extracted != null -> Text(
                    "문장 ${state.extracted.sentences.size}개 추출",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "자르기 없이 찍은 사진 그대로 OK · 문장을 탭하면 그 문장만 다시 들려줘요",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ------------------------------------------------------------------ 오늘 기록 행

@Composable
private fun TodaySessionRow(session: ReadingSessionEntity, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(categoryColor(session.category).copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Text(session.category.emoji, fontSize = 18.sp)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = session.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${session.category.label} · ${formatDuration(session.durationSec)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (session.selfRating > 0) {
                        Spacer(Modifier.width(6.dp))
                        StarRatingDisplay(rating = session.selfRating, starSize = 12.dp)
                    }
                }
            }
            if (session.parentChecked) {
                Text(session.stickerType.emoji.ifBlank { "✅" }, fontSize = 18.sp)
            } else {
                Pill(text = "확인 대기", color = Amber.copy(alpha = 0.18f), textColor = Amber)
            }
        }
    }
}

// ------------------------------------------------------------------ 녹음 도크

@Composable
private fun RecordDock(
    recorderState: AudioRecorderManager.State,
    elapsedSec: Int,
    wave: List<Float>,
    recorded: RecordedAudio?,
    previewPlayer: AudioPlayerManager,
    previewPlaying: Boolean,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onCancel: () -> Unit,
    onRetake: () -> Unit,
    onSave: () -> Unit,
    onPreviewToggle: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 14.dp
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            when {
                recorded != null -> Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        com.syntaxerror.readingstamp.ui.components.PlayPauseButton(
                            isPlaying = previewPlaying,
                            onClick = onPreviewToggle,
                            size = 44.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "미리듣기",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = formatDuration(recorded.durationSec),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(onClick = onRetake, shape = RoundedCornerShape(50)) {
                            Text("다시")
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = onSave, shape = RoundedCornerShape(50)) {
                            Text("저장하기")
                        }
                    }
                    AudioScrubber(
                        player = previewPlayer,
                        file = recorded.file,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                recorderState == AudioRecorderManager.State.IDLE -> Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = onStart,
                        modifier = Modifier.size(64.dp),
                        shape = CircleShape,
                        color = Coral
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Mic,
                                contentDescription = "녹음 시작",
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "녹음 시작",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "제목을 적고 버튼을 누르면 바로 녹음돼요",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                else -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            com.syntaxerror.readingstamp.ui.components.RecordingBadge(
                                recording = recorderState == AudioRecorderManager.State.RECORDING,
                                paused = recorderState == AudioRecorderManager.State.PAUSED
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = formatDuration(elapsedSec),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Waveform(
                            amplitudes = wave,
                            modifier = Modifier.fillMaxWidth(),
                            height = 28.dp
                        )
                    }
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Rounded.Close, contentDescription = "녹음 취소")
                    }
                    Surface(
                        onClick = {
                            if (recorderState == AudioRecorderManager.State.RECORDING) onPause() else onResume()
                        },
                        modifier = Modifier.size(44.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (recorderState == AudioRecorderManager.State.RECORDING) {
                                    Icons.Rounded.Pause
                                } else {
                                    Icons.Rounded.PlayArrow
                                },
                                contentDescription = if (recorderState == AudioRecorderManager.State.RECORDING) "일시정지" else "이어녹음"
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        onClick = onStop,
                        modifier = Modifier.size(56.dp),
                        shape = CircleShape,
                        color = Coral
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Stop,
                                contentDescription = "녹음 완료",
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
