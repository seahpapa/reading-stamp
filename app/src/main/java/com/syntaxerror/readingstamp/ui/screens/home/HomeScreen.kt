package com.syntaxerror.readingstamp.ui.screens.home

import com.syntaxerror.readingstamp.ui.theme.Dimens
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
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
import com.syntaxerror.readingstamp.data.model.ReviewLoop
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.data.model.formatDuration
import com.syntaxerror.readingstamp.data.model.toDbDate
import com.syntaxerror.readingstamp.media.AudioPlayerManager
import com.syntaxerror.readingstamp.media.AudioRecorderManager
import com.syntaxerror.readingstamp.media.RecordedAudio
import com.syntaxerror.readingstamp.ui.components.AudioScrubber
import com.syntaxerror.readingstamp.ui.components.CategoryChip
import com.syntaxerror.readingstamp.ui.components.CategoryTag
import com.syntaxerror.readingstamp.ui.components.KeepScreenOn
import com.syntaxerror.readingstamp.ui.components.PhotoThumb
import com.syntaxerror.readingstamp.ui.components.Pill
import com.syntaxerror.readingstamp.ui.components.SectionCard
import com.syntaxerror.readingstamp.ui.components.StarRatingDisplay
import com.syntaxerror.readingstamp.ui.components.StarRatingSelector
import com.syntaxerror.readingstamp.ui.components.Waveform
import com.syntaxerror.readingstamp.ui.components.formatTimer
import com.syntaxerror.readingstamp.ui.theme.Blue
import com.syntaxerror.readingstamp.ui.theme.BlueSoft
import com.syntaxerror.readingstamp.ui.theme.CardBorder
import com.syntaxerror.readingstamp.ui.theme.CardWhite
import com.syntaxerror.readingstamp.ui.theme.Coral
import com.syntaxerror.readingstamp.ui.theme.CoralSoft
import com.syntaxerror.readingstamp.ui.theme.Success
import com.syntaxerror.readingstamp.ui.theme.SuccessBorder
import com.syntaxerror.readingstamp.ui.theme.SuccessSoft
import com.syntaxerror.readingstamp.ui.theme.TextMain
import com.syntaxerror.readingstamp.ui.theme.TextSub
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.sin

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    snackbarHostState: SnackbarHostState,
    onOpenCalendar: () -> Unit,
    onOpenDetail: (Long) -> Unit,
    childMode: Boolean = false,
    onSwitchToParent: (() -> Unit)? = null
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val app = context.applicationContext as ReadingStampApp
    val scope = rememberCoroutineScope()

    // 아이 모드: 오늘 부모님이 확인한 기록이 있으면 상단에 칭찬 카드를 띄운다.
    val confirmedToday = remember(state.todaySessions) {
        ReviewLoop.confirmedOn(state.todaySessions, LocalDate.now().toDbDate())
    }

    // ---------------------------------------------------------------- 녹음기
    // 녹음기·미리듣기 플레이어·TTS는 ViewModel이 소유하고 onCleared에서 해제한다.
    val recorder = viewModel.recorder
    val recorderState by recorder.state.collectAsStateWithLifecycle()
    val elapsedSec by recorder.elapsedSec.collectAsStateWithLifecycle()
    var wave by remember { mutableStateOf(List(36) { 0.06f }) }
    var recorded by remember { mutableStateOf<RecordedAudio?>(null) }

    val previewPlayer = viewModel.previewPlayer
    val previewPlaying by previewPlayer.isPlaying.collectAsStateWithLifecycle()

    // ---------------------------------------------------------------- TTS
    val tts = viewModel.tts
    LaunchedEffect(state.voiceLocale) { tts.setVoice(state.voiceLocale) }

    // 화면을 벗어나면 진행 중인 녹음·미리듣기·TTS를 멈춘다(자원은 ViewModel이 해제).
    DisposableEffect(recorder, previewPlayer, tts) {
        onDispose {
            recorder.cancel()
            previewPlayer.stop()
            tts.stop()
        }
    }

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
            wave = List(36) { 0.06f }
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

    val restWave = remember {
        List(36) { index ->
            0.14f + 0.30f * abs(sin(index * 0.61)).toFloat()
        }
    }

    // ---------------------------------------------------------------- 화면
    Box(Modifier.fillMaxSize()) {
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
            if (childMode && onSwitchToParent != null) {
                item { ParentModeEntry(onSwitch = onSwitchToParent) }
            }

            item {
                HeroCard(
                    state = state,
                    childMode = childMode,
                    onOpenCalendar = onOpenCalendar
                )
            }

            if (childMode && confirmedToday != null) {
                item {
                    ConfirmedBanner(session = confirmedToday)
                }
            }

            item {
                ReadingSetupCard(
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
                RecordingCard(
                    recorderState = recorderState,
                    elapsedSec = elapsedSec,
                    wave = if (recorderState == AudioRecorderManager.State.IDLE && recorded == null) {
                        restWave
                    } else {
                        wave
                    },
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
                        wave = List(36) { 0.06f }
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
                    TodayCard(
                        sessions = state.todaySessions,
                        childMode = childMode,
                        onOpenDetail = onOpenDetail
                    )
                }
            }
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
                        color = TextSub
                    )
                    if (childMode) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "저장하면 부모님께 확인을 기다려요.",
                            style = MaterialTheme.typography.labelSmall,
                            color = Blue,
                            textAlign = TextAlign.Center
                        )
                    }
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

// ------------------------------------------------------------------ 히어로 카드

@Composable
private fun ParentModeEntry(onSwitch: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        Surface(
            onClick = onSwitch,
            shape = RoundedCornerShape(50),
            color = CardWhite,
            border = BorderStroke(1.dp, CardBorder)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = TextSub,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = "부모 모드",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSub
                )
            }
        }
    }
}

/** 부모님이 오늘 리딩을 확인했을 때 아이에게 보여 주는 칭찬 카드. */
@Composable
private fun ConfirmedBanner(session: ReadingSessionEntity) {
    val sticker = session.effectiveSticker
    SectionCard(color = SuccessSoft, borderColor = SuccessBorder) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (sticker == StickerType.NONE) "⭐" else sticker.emoji,
                fontSize = 30.sp
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "부모님이 확인했어요!",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Success
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = buildString {
                        append(session.title)
                        if (sticker != StickerType.NONE) append(" · ${sticker.label}")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!session.parentNote.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "\"${session.parentNote}\"",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMain
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroCard(
    state: HomeUiState,
    childMode: Boolean,
    onOpenCalendar: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Dimens.cardCorner))
            .background(Blue)
            .padding(horizontal = 20.dp, vertical = 18.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${state.profileName}의 영어 리딩",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.86f)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (state.stats.streakDays > 0) {
                        "연속 ${state.stats.streakDays}일째\n읽고 있어요!"
                    } else {
                        "오늘 첫 리딩을\n시작해 볼까요?"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    lineHeight = 30.sp
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = Color.White.copy(alpha = 0.18f)
            ) {
                Text(
                    text = "이달 ${state.stats.monthCount}회",
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        }

        if (state.stats.pendingCount > 0) {
            Spacer(Modifier.height(14.dp))
            Surface(
                onClick = onOpenCalendar,
                shape = RoundedCornerShape(12.dp),
                color = Color.White.copy(alpha = 0.16f)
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
                        tint = Color.White,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (childMode) {
                            "부모님 확인 대기 ${state.stats.pendingCount}건"
                        } else {
                            "확인 대기중 ${state.stats.pendingCount}건 · 부모 확인하기"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ 읽을 것 입력

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadingSetupCard(
    state: HomeUiState,
    onCategory: (ReadingCategory) -> Unit,
    onTitle: (String) -> Unit,
    onRecentTitle: (String) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = "무엇을 읽었나요?",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = TextMain,
            modifier = Modifier.padding(horizontal = 4.dp)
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
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = state.title,
            onValueChange = onTitle,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("책 제목을 적어 주세요", color = TextSub) },
            shape = RoundedCornerShape(Dimens.fieldCorner),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = CardWhite,
                unfocusedContainerColor = CardWhite,
                focusedBorderColor = Blue,
                unfocusedBorderColor = CardBorder,
                focusedTextColor = TextMain,
                unfocusedTextColor = TextMain,
                cursorColor = Blue
            )
        )
        if (state.recentTitles.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.recentTitles.take(2).forEach { title ->
                    Surface(
                        onClick = { onRecentTitle(title) },
                        shape = RoundedCornerShape(50),
                        color = BlueSoft
                    ) {
                        Text(
                            text = "최근: $title",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = Blue,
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
    var showAddMenu by remember { mutableStateOf(false) }

    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(BlueSoft),
                contentAlignment = Alignment.Center
            ) {
                Text("📷", fontSize = 20.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "읽은 페이지 사진 (${state.photoNames.size}/${HomeViewModel.MAX_PHOTOS})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextMain
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "시스템 카메라 · 갤러리 (선택)",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSub
                )
            }
            if (state.photoNames.size < HomeViewModel.MAX_PHOTOS) {
                Box {
                    Surface(
                        onClick = { showAddMenu = true },
                        shape = RoundedCornerShape(50),
                        color = BlueSoft
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.Add,
                                contentDescription = null,
                                tint = Blue,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = "추가",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Blue
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = showAddMenu,
                        onDismissRequest = { showAddMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("카메라로 촬영") },
                            leadingIcon = { Icon(Icons.Rounded.PhotoCamera, contentDescription = null) },
                            onClick = {
                                showAddMenu = false
                                onCamera()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("앨범에서 고르기") },
                            leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = null) },
                            onClick = {
                                showAddMenu = false
                                onGallery()
                            }
                        )
                    }
                }
            }
        }

        if (state.photoNames.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.photoNames.forEach { name ->
                    Box {
                        PhotoThumb(
                            file = photoFile(name),
                            modifier = Modifier.size(76.dp)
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
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = "촬영한 사진은 기기 안에만 저장되고 서버로 전송되지 않아요.",
            style = MaterialTheme.typography.labelSmall,
            color = TextSub
        )
    }
}

// ------------------------------------------------------------------ 녹음 카드

@Composable
private fun RecordingCard(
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
    val recording = recorderState != AudioRecorderManager.State.IDLE
    val paused = recorderState == AudioRecorderManager.State.PAUSED
    val timerSec = recorded?.durationSec ?: elapsedSec

    SectionCard(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "녹음",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextMain,
                modifier = Modifier.weight(1f)
            )
            when {
                recording -> TextButton(onClick = onCancel) {
                    Text("취소", color = TextSub)
                }

                recorded != null -> Text(
                    text = "미리듣기",
                    style = MaterialTheme.typography.labelMedium,
                    color = Blue,
                    fontWeight = FontWeight.SemiBold
                )

                else -> Text(
                    text = "최대 10분",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSub
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                text = formatTimer(timerSec),
                fontSize = 46.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.SansSerif,
                letterSpacing = 1.sp,
                color = TextMain
            )
            if (recording) {
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (paused) CoralSoft else Coral.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = if (paused) "일시정지" else "녹음 중",
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (paused) TextSub else Coral
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Waveform(
            amplitudes = wave,
            modifier = Modifier.fillMaxWidth(),
            height = 44.dp,
            barColor = if (recording) Blue else Blue.copy(alpha = 0.55f)
        )

        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                when {
                    recorded != null -> SmallPill(
                        text = "다시",
                        onClick = onRetake,
                        enabled = true,
                        filled = false
                    )

                    recording -> SmallPill(
                        text = if (paused) "이어녹음" else "일시정지",
                        onClick = if (paused) onResume else onPause,
                        enabled = true,
                        filled = true
                    )

                    else -> SmallPill(
                        text = "일시정지",
                        onClick = {},
                        enabled = false,
                        filled = true
                    )
                }
            }

            if (recorded != null) {
                Surface(
                    onClick = onPreviewToggle,
                    modifier = Modifier.size(74.dp),
                    shape = CircleShape,
                    color = Blue
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (previewPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (previewPlaying) "미리듣기 일시정지" else "미리듣기 재생",
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
            } else {
                Surface(
                    onClick = if (recording) onStop else onStart,
                    modifier = Modifier.size(74.dp),
                    shape = CircleShape,
                    color = Coral
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (recording) {
                            Box(
                                Modifier
                                    .size(24.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.White)
                            )
                        } else {
                            Icon(
                                Icons.Rounded.Mic,
                                contentDescription = "녹음 시작",
                                tint = Color.White,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                }
            }

            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Surface(
                    onClick = onSave,
                    enabled = recorded != null,
                    shape = RoundedCornerShape(50),
                    color = if (recorded != null) CardWhite else CardWhite,
                    border = BorderStroke(
                        Dimens.cardBorder,
                        if (recorded != null) Success else CardBorder
                    )
                ) {
                    Text(
                        text = "저장하기",
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (recorded != null) Success else TextSub.copy(alpha = 0.5f)
                    )
                }
            }
        }

        if (recorded != null) {
            Spacer(Modifier.height(10.dp))
            AudioScrubber(player = previewPlayer, file = recorded.file)
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = when {
                recording -> "녹음 중 화면이 꺼지지 않아요"
                recorded != null -> "저장하면 오늘 기록에 도장이 찍혀요"
                else -> "빨간 버튼을 누르면 바로 녹음이 시작돼요"
            },
            style = MaterialTheme.typography.labelSmall,
            color = TextSub,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun SmallPill(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean,
    filled: Boolean
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        color = if (filled) BlueSoft else CardWhite,
        border = if (filled) null else BorderStroke(1.dp, CardBorder)
    ) {
        Text(
            text = text,
            modifier = Modifier
                .heightIn(min = 40.dp)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            style = MaterialTheme.typography.labelLarge,
            color = when {
                !enabled -> TextSub.copy(alpha = 0.45f)
                filled -> Blue
                else -> TextMain
            },
            fontWeight = FontWeight.SemiBold
        )
    }
}

// ------------------------------------------------------------------ 원어민 듣기 카드

@Composable
private fun NativeListeningCard(state: HomeUiState, onOpen: () -> Unit) {
    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(BlueSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.VolumeUp,
                    contentDescription = null,
                    tint = Blue,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "원어민 먼저 듣기",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextMain
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = when {
                        !state.hasPhotos -> "사진을 붙이면 영어 본문을 원어민 발음으로 들려줘요"
                        state.isExtracting -> "사진에서 영어 본문을 읽는 중이에요"
                        state.extracted != null -> "문장 ${state.extracted.sentences.size}개를 찾았어요 · 탭해서 듣기"
                        else -> "사진 속 영어 본문을 찾아 원어민 발음으로 들려줘요"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSub,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (state.hasPhotos) {
                Surface(
                    onClick = onOpen,
                    shape = RoundedCornerShape(50),
                    color = BlueSoft
                ) {
                    Text(
                        text = if (state.extracted != null) "다시 듣기" else "듣기",
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Blue
                    )
                }
            } else {
                Text(
                    text = "사진 필요",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSub.copy(alpha = 0.7f)
                )
            }
        }
    }
}

// ------------------------------------------------------------------ 오늘 기록

@Composable
private fun TodayCard(
    sessions: List<ReadingSessionEntity>,
    childMode: Boolean,
    onOpenDetail: (Long) -> Unit
) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "오늘 기록",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextMain,
                modifier = Modifier.weight(1f)
            )
            Pill(text = "${sessions.size}건", color = BlueSoft, textColor = Blue)
        }
        Spacer(Modifier.height(8.dp))
        sessions.forEach { session ->
            Surface(
                onClick = { onOpenDetail(session.id) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
                shape = RoundedCornerShape(12.dp),
                color = CardWhite
            ) {
                Row(
                    modifier = Modifier.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CategoryTag(session.category)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = session.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = TextMain,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        Spacer(Modifier.height(3.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = formatDuration(session.durationSec),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSub
                            )
                            if (session.selfRating > 0) {
                                Spacer(Modifier.width(8.dp))
                                StarRatingDisplay(rating = session.selfRating, starSize = 12.dp)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when {
                                    childMode && session.parentChecked ->
                                        "부모님 확인 완료 ${session.effectiveSticker.emoji}".trim()
                                    childMode -> "부모님 확인 대기중"
                                    session.parentChecked -> "칭찬 완료"
                                    else -> "부모 확인 대기중"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (session.parentChecked) Success else TextSub
                            )
                        }
                    }
                    Icon(
                        Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = TextSub.copy(alpha = 0.6f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
