package com.syntaxerror.readingstamp.ui.screens.home

import com.syntaxerror.readingstamp.ui.theme.Dimens
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.ReadingSession
import com.syntaxerror.readingstamp.data.model.ReviewLoop
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.data.model.formatDuration
import com.syntaxerror.readingstamp.data.model.toDbDate
import com.syntaxerror.readingstamp.media.recording.RecordingPhase
import com.syntaxerror.readingstamp.media.recording.TakePurpose
import com.syntaxerror.readingstamp.ui.components.CategoryChip
import com.syntaxerror.readingstamp.ui.components.CategoryTag
import com.syntaxerror.readingstamp.ui.components.PhotoThumb
import com.syntaxerror.readingstamp.ui.components.Pill
import com.syntaxerror.readingstamp.ui.components.RecordingElsewhereNotice
import com.syntaxerror.readingstamp.ui.components.RecordingPanel
import com.syntaxerror.readingstamp.ui.components.SectionCard
import com.syntaxerror.readingstamp.ui.components.StarRatingDisplay
import com.syntaxerror.readingstamp.ui.components.StarRatingSelector
import com.syntaxerror.readingstamp.ui.theme.Blue
import com.syntaxerror.readingstamp.ui.theme.BlueSoft
import com.syntaxerror.readingstamp.ui.theme.CardBorder
import com.syntaxerror.readingstamp.ui.theme.CardWhite
import com.syntaxerror.readingstamp.ui.theme.Success
import com.syntaxerror.readingstamp.ui.theme.SuccessBorder
import com.syntaxerror.readingstamp.ui.theme.SuccessSoft
import com.syntaxerror.readingstamp.ui.theme.TextMain
import com.syntaxerror.readingstamp.ui.theme.TextSub
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

// 마이크 권한을 받은 뒤 할 일.
private const val MIC_START = "start"
private const val MIC_RETAKE = "retake"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    snackbarHostState: SnackbarHostState,
    onOpenCalendar: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenWords: () -> Unit,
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

    // ---------------------------------------------------------------- 녹음
    // 녹음은 녹음 서비스가 한다. 이 화면이 사라져도(회전·탭 이동·앱 전환) 녹음은 이어지고, 돌아오면 상태대로 다시 그린다.
    val recording by viewModel.recording.collectAsStateWithLifecycle()
    val recorder = app.recorder

    // 미리듣기 플레이어·TTS는 ViewModel이 소유하고 onCleared에서 해제한다.
    val previewPlayer = viewModel.previewPlayer

    // ---------------------------------------------------------------- TTS
    val tts = viewModel.tts
    LaunchedEffect(state.voiceLocale) { tts.setVoice(state.voiceLocale) }

    // 화면을 벗어나면 미리듣기·TTS만 멈춘다. 녹음은 멈추지 않는다.
    DisposableEffect(previewPlayer, tts) {
        onDispose {
            previewPlayer.stop()
            tts.stop()
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    // ---------------------------------------------------------------- 시작·다시 녹음(마이크 권한)
    // 권한 창에 다녀오는 사이 화면이 다시 만들어져도 무엇을 하려 했는지 남긴다.
    var micAction by rememberSaveable { mutableStateOf<String?>(null) }
    val runMicAction: (String) -> Unit = { action ->
        if (action == MIC_RETAKE) viewModel.retakeRecording() else viewModel.startRecording()
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = micAction
        micAction = null
        if (!granted) {
            scope.launch { snackbarHostState.showSnackbar("마이크 권한을 허용해야 녹음할 수 있어요.") }
        } else if (action != null) {
            runMicAction(action)
        }
    }
    val withMic: (String) -> Unit = { action ->
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            runMicAction(action)
        } else {
            micAction = action
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // 다시 녹음(상세)이 진행 중이면 그 안내만 보인다. 이 화면의 판이 그 녹음을 건드리지 않게 한다.
    val otherRecording = recording.phase != RecordingPhase.IDLE && recording.purpose != TakePurpose.NEW_SESSION

    // ---------------------------------------------------------------- 사진
    val takePictureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { saved -> viewModel.onCameraResult(saved) }
    val launchCamera: () -> Unit = {
        val temp = viewModel.newCameraTarget()
        runCatching {
            takePictureLauncher.launch(app.files.cameraContentUri(temp))
        }.onFailure {
            viewModel.onCameraResult(saved = false)
            scope.launch { snackbarHostState.showSnackbar("카메라를 열 수 없어요.") }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(HomeViewModel.MAX_PHOTOS)
    ) { uris -> viewModel.addPhotosFromUris(uris) }

    var showListeningSheet by remember { mutableStateOf(false) }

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
                SectionCard(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp)) {
                    Text(
                        text = "녹음",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextMain
                    )
                    Spacer(Modifier.height(6.dp))
                    if (otherRecording) {
                        RecordingElsewhereNotice(
                            text = "다시 올리던 녹음이 있어요. 그 기록에서 마저 끝내 주세요.",
                            actionLabel = recording.sessionId?.let { "그 기록 열기" },
                            onAction = { recording.sessionId?.let(onOpenDetail) }
                        )
                    } else {
                        RecordingPanel(
                            state = recording,
                            onStart = { withMic(MIC_START) },
                            onPause = recorder::pause,
                            onResume = recorder::resume,
                            onStop = recorder::stop,
                            onSave = viewModel::saveRecording,
                            onRetake = { withMic(MIC_RETAKE) },
                            onDiscard = viewModel::discardRecording,
                            player = previewPlayer,
                            saving = state.saving
                        )
                    }
                }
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

            item {
                WordSearchCard(onOpen = onOpenWords)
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
                wordHistory = app.wordHistory,
                translator = app.translator,
                onRetry = viewModel::extractText,
                onEdit = viewModel::editSentence,
                onRemove = viewModel::removeSentence,
                onDismiss = { showListeningSheet = false }
            )
        }
    }

    if (state.justSavedId != null) {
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
private fun ConfirmedBanner(session: ReadingSession) {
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
            text = "촬영한 사진은 이 기기 안에 저장돼요. 공유를 누를 때만 문자·카톡으로 나가요.",
            style = MaterialTheme.typography.labelSmall,
            color = TextSub
        )
    }
}

// ------------------------------------------------------------------ 원어민 듣기 카드

@Composable
private fun NativeListeningCard(state: HomeUiState, onOpen: () -> Unit) {
    val extracted = state.extracted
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
                    Icons.AutoMirrored.Rounded.VolumeUp,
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
                        extracted != null -> "문장 ${extracted.sentences.size}개를 찾았어요 · 탭해서 듣기"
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
                        text = if (extracted != null) "다시 듣기" else "듣기",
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

// ------------------------------------------------------------------ 단어 찾기 입구

/** 아이 홈의 '단어 찾기' 입구. 카드 어디를 눌러도 단어 찾기와 찾아본 단어 화면이 열린다(추가 설계 5.5). */
@Composable
private fun WordSearchCard(onOpen: () -> Unit) {
    SectionCard(
        modifier = Modifier
            .clip(RoundedCornerShape(Dimens.cardCorner))
            .clickable(onClick = onOpen)
    ) {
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
                    Icons.Rounded.Search,
                    contentDescription = null,
                    tint = Blue,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "단어 찾기",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextMain
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "모르는 영어 단어를 찾고, 찾아본 단어를 다시 봐요",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSub,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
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

// ------------------------------------------------------------------ 오늘 기록

@Composable
private fun TodayCard(
    sessions: List<ReadingSession>,
    childMode: Boolean,
    onOpenDetail: (String) -> Unit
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
