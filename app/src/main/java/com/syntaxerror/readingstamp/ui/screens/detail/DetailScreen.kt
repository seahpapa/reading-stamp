package com.syntaxerror.readingstamp.ui.screens.detail

import com.syntaxerror.readingstamp.ui.theme.Dimens
import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syntaxerror.readingstamp.R
import com.syntaxerror.readingstamp.ReadingStampApp
import com.syntaxerror.readingstamp.data.model.ReadingSession
import com.syntaxerror.readingstamp.data.model.ReviewLoop
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.data.model.toLocalDateOrNull
import com.syntaxerror.readingstamp.media.AudioPlayerManager
import com.syntaxerror.readingstamp.media.OcrPostProcessor
import com.syntaxerror.readingstamp.media.recording.RecordingPhase
import com.syntaxerror.readingstamp.media.recording.RecordingUiState
import com.syntaxerror.readingstamp.media.recording.TakePurpose
import com.syntaxerror.readingstamp.ui.components.EmptyState
import com.syntaxerror.readingstamp.ui.components.PhotoImage
import com.syntaxerror.readingstamp.ui.components.RecordingElsewhereNotice
import com.syntaxerror.readingstamp.ui.components.RecordingPanel
import com.syntaxerror.readingstamp.ui.components.SectionCard
import com.syntaxerror.readingstamp.ui.components.SectionTitle
import com.syntaxerror.readingstamp.ui.components.StarRatingDisplay
import com.syntaxerror.readingstamp.ui.components.StickerPicker
import com.syntaxerror.readingstamp.ui.components.collectPlayback
import com.syntaxerror.readingstamp.ui.components.formatTimer
import com.syntaxerror.readingstamp.ui.theme.Blue
import com.syntaxerror.readingstamp.ui.theme.BlueSoft
import com.syntaxerror.readingstamp.ui.theme.BlueSoftStrong
import com.syntaxerror.readingstamp.ui.theme.CardBorder
import com.syntaxerror.readingstamp.ui.theme.CardWhite
import com.syntaxerror.readingstamp.ui.theme.PhotoPlaceholder
import com.syntaxerror.readingstamp.ui.theme.Success
import com.syntaxerror.readingstamp.ui.theme.SuccessBorder
import com.syntaxerror.readingstamp.ui.theme.SuccessSoft
import com.syntaxerror.readingstamp.ui.theme.TextMain
import com.syntaxerror.readingstamp.ui.theme.TextSub
import com.syntaxerror.readingstamp.ui.words.TappableWords
import com.syntaxerror.readingstamp.ui.words.WordSheet
import com.syntaxerror.readingstamp.ui.words.WordSheetState
import com.syntaxerror.readingstamp.ui.words.rememberWordSheetState
import com.syntaxerror.readingstamp.ui.words.rememberWordSpeaker
import com.syntaxerror.readingstamp.util.ShareHelper
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun DetailScreen(
    viewModel: DetailViewModel,
    snackbarHostState: SnackbarHostState,
    childMode: Boolean = false,
    familyMode: Boolean = false,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val app = context.applicationContext as ReadingStampApp
    val player = viewModel.player
    // [부모 확인 저장]을 누르면 열려 있는 글자판을 닫는다(글자판이 저장했다는 알림을 가리지 않게).
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    var speed by remember { mutableFloatStateOf(1.0f) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showExtracted by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }

    // 공유는 녹음을 .m4a로 담는 동안 잠깐 걸린다. 그동안 다시 누르면 무시한다(공유 폴더를 비우고 다시 만들므로).
    // 공유 단추가 목록 밖으로 밀려나도 준비가 끊기지 않게 화면 맨 위에 둔다.
    val shareScope = rememberCoroutineScope()
    var sharing by remember { mutableStateOf(false) }

    // '사진에서 읽은 본문'의 단어를 누르면 여는 단어 창과 그 발음(설정의 원어민 목소리·속도).
    val wordSheet = rememberWordSheetState(app.wordHistory)
    val speakWord = rememberWordSpeaker(app.settings)

    DisposableEffect(player, viewModel.previewPlayer) {
        onDispose {
            player.pause()
            viewModel.previewPlayer.stop()
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    // ---------------------------------------------------------------- 다시 녹음(아이 화면·가족 화면)
    val recording by viewModel.recording.collectAsStateWithLifecycle()
    val rerecord = rememberRerecordState(
        viewModel = viewModel,
        recording = recording,
        sessionId = viewModel.sessionId,
        snackbarHostState = snackbarHostState
    )

    // 다시 녹음하는 동안은 기존 녹음 재생을 멈춘다(스피커 소리가 마이크에 들어가지 않게).
    LaunchedEffect(rerecord.ownsRecording, recording.phase) {
        if (rerecord.ownsRecording && recording.phase == RecordingPhase.RECORDING) player.pause()
    }

    val session = state.session

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
            }
            Text(
                text = if (childMode) "내 리딩 기록" else "리딩 기록",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextMain,
                modifier = Modifier.weight(1f)
            )
            // 아이 화면에서는 확인 전 기록만 지울 수 있어(설계 6.9) 그때만 메뉴를 보인다. 부모 화면과 가족 화면에서는 늘 보인다.
            if (session != null && (!childMode || ReviewLoop.canChildDelete(session))) {
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "더보기", tint = TextSub)
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("기록 삭제", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                showMenu = false
                                showDeleteConfirm = true
                            }
                        )
                    }
                }
            }
        }

        if (session == null) {
            if (state.isLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = Dimens.screenPadding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    EmptyState(
                        emoji = "🔎",
                        title = "기록을 찾을 수 없어요",
                        description = "이미 삭제된 기록일 수 있어요."
                    )
                    // 이 기록에 다시 녹음하던 것이 남아 있으면 마저 끝내거나 버릴 수 있게 한다. 저장하면 오늘 새 기록이 된다.
                    if ((childMode || familyMode) && rerecord.ownsRecording) {
                        RerecordCard(
                            rerecord = rerecord,
                            player = viewModel.previewPlayer,
                            saving = state.isSaving,
                            savesAsNewRecord = true
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                    Button(onClick = onBack) { Text("캘린더로 돌아가기") }
                }
            }
            return@Column
        }

        val audioFile: File? = remember(session.audioPath) { app.files.resolveAudio(session.audioPath) }
        val photos: List<File> = remember(session.photoPaths) { app.files.resolvePhotos(session.photoPaths) }
        // 재생기 값은 늘 지켜보는 상태로 읽는다(collectPlayback). 이 녹음이 재생기에 들기 전에는 모두 처음 값이다.
        val playback = collectPlayback(player, audioFile)
        val totalMs = if (playback.durationMs > 0L) playback.durationMs else session.durationSec * 1000L
        val posMs = playback.positionMs
        val fraction = if (totalMs > 0L) (posMs.toFloat() / totalMs).coerceIn(0f, 1f) else 0f

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(
                start = Dimens.screenPadding,
                end = Dimens.screenPadding,
                bottom = Dimens.screenBottom
            ),
            verticalArrangement = Arrangement.spacedBy(Dimens.cardGap)
        ) {
            item {
                Column(Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
                    Text(
                        text = session.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextMain,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(5.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${formatDotDate(session.date)} | ${session.category.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSub
                        )
                        if (session.selfRating > 0) {
                            Spacer(Modifier.width(8.dp))
                            StarRatingDisplay(rating = session.selfRating, starSize = 13.dp)
                        }
                    }
                }
            }

            item {
                if (photos.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(PhotoPlaceholder),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("📄", fontSize = 30.sp)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "사진 없이 녹음한 기록이에요",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSub
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(PhotoPlaceholder)
                            .padding(6.dp)
                    ) {
                        PhotoPager(photos = photos)
                    }
                }
            }

            item {
                SectionCard {
                    if (audioFile == null) {
                        Text(
                            text = "녹음 파일을 찾을 수 없어요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else {
                        PlayerSeekBar(
                            fraction = fraction,
                            enabled = true,
                            onSeek = { value -> player.seekTo((value * totalMs).toLong()) }
                        )
                        Spacer(Modifier.height(2.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = formatTimer((posMs / 1000L).toInt()),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSub
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = formatTimer((totalMs / 1000L).toInt()),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSub
                            )
                        }

                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PlayerPill(
                                text = "-5초",
                                onClick = { player.seekBy(-5_000) },
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                onClick = { player.toggle(audioFile) },
                                modifier = Modifier.weight(1.25f),
                                shape = RoundedCornerShape(50),
                                color = Blue
                            ) {
                                Row(
                                    modifier = Modifier
                                        .heightIn(min = 44.dp)
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (playback.isPlaying) {
                                            Icons.Rounded.Pause
                                        } else {
                                            Icons.Rounded.PlayArrow
                                        },
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = if (playback.isPlaying) "일시정지" else "재생",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                }
                            }
                            PlayerPill(
                                text = "+5초",
                                onClick = { player.seekBy(5_000) },
                                modifier = Modifier.weight(1f)
                            )
                            SpeedButton(
                                speed = speed,
                                onSelect = {
                                    speed = it
                                    player.setSpeed(it)
                                },
                                modifier = Modifier.weight(0.9f)
                            )
                        }
                    }
                }
            }

            if (childMode) {
                item { ChildConfirmCard(session = session) }
                item { RerecordSection(session = session, rerecord = rerecord, state = state, viewModel = viewModel) }
            } else {
            item {
                SectionCard {
                    SectionTitle(
                        title = "부모 확인 & 칭찬 스티커",
                        subtitle = "확인 도장을 찍고 한 줄 칭찬을 남겨 주세요"
                    )
                    Spacer(Modifier.height(12.dp))

                    Surface(
                        onClick = viewModel::toggleChecked,
                        shape = RoundedCornerShape(12.dp),
                        color = if (state.checked) SuccessSoft else BlueSoft,
                        border = if (state.checked) BorderStroke(1.dp, SuccessBorder) else null
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = if (state.checked) Success else Blue,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (state.checked) "확인 완료 · 다시 누르면 취소" else "확인 도장 찍기",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (state.checked) Success else TextMain
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "칭찬 스티커",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSub
                    )
                    Spacer(Modifier.height(7.dp))
                    StickerPicker(
                        selected = state.sticker,
                        enabled = state.checked,
                        onSelect = viewModel::selectSticker
                    )

                    Spacer(Modifier.height(14.dp))
                    OutlinedTextField(
                        value = state.note,
                        onValueChange = viewModel::updateNote,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("오늘 꼬마 읽기가 어제보다 훨씬 자연스러워졌어!", color = TextSub) },
                        minLines = 2,
                        maxLines = 3,
                        shape = RoundedCornerShape(12.dp),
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

                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            focusManager.clearFocus()
                            keyboard?.hide()
                            viewModel.saveReview()
                        },
                        enabled = !state.isSaving,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(Dimens.buttonCorner),
                        colors = ButtonDefaults.buttonColors(containerColor = Blue)
                    ) {
                        if (state.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("부모 확인 저장", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
                // 가족 화면은 부모 확인 카드 아래에 아이의 '녹음 다시 올리기'를 이어서 그린다. 부모 화면은 녹음을 열지 않아 그리지 않는다.
                if (familyMode) {
                    item { RerecordSection(session = session, rerecord = rerecord, state = state, viewModel = viewModel) }
                }
            }

            if (!session.extractedText.isNullOrBlank()) {
                item {
                    SectionCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showExtracted = !showExtracted },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "사진에서 읽은 본문",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextMain
                                )
                                Text(
                                    text = if (showExtracted) "접기" else "영어 본문 보기",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSub
                                )
                            }
                            IconButton(onClick = { showExtracted = !showExtracted }) {
                                Icon(
                                    imageVector = if (showExtracted) {
                                        Icons.Rounded.ExpandLess
                                    } else {
                                        Icons.Rounded.ExpandMore
                                    },
                                    contentDescription = null,
                                    tint = TextSub
                                )
                            }
                        }
                        if (showExtracted) {
                            Spacer(Modifier.height(8.dp))
                            HorizontalDivider(color = CardBorder)
                            Spacer(Modifier.height(10.dp))
                            ReadTextWords(text = session.extractedText.orEmpty(), wordSheet = wordSheet)
                        }
                    }
                }
            }

            item {
                Column {
                    Surface(
                        onClick = {
                            if (!sharing) {
                                sharing = true
                                shareScope.launch {
                                    try {
                                        val recordingDropped = ShareHelper.shareSession(
                                            context = context,
                                            session = session,
                                            files = app.files,
                                            chooserTitle = context.getString(R.string.share_chooser_title)
                                        )
                                        // 녹음 없이 사진·글만 간다. 공유 창 위에서도 보이게 토스트로 알린다.
                                        if (recordingDropped) {
                                            Toast.makeText(context, "녹음을 붙이지 못했어요", Toast.LENGTH_SHORT).show()
                                        }
                                    } finally {
                                        sharing = false
                                    }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = Blue
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = Dimens.buttonHeight)
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (sharing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(19.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                            } else {
                                Icon(
                                    Icons.Rounded.Share,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = "카톡 · 문자로 녹음 공유하기",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    // 공유에는 녹음·사진·요약 글이 함께 간다(추가 설계 5.1).
                    Text(
                        text = "사진은 가족끼리만 보내 주세요.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSub,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "녹음이 길면 문자로는 안 갈 수 있어요. 카톡으로 보내 주세요.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSub,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    // 발음을 들려줄 때는 녹음 재생을 멈춘다(두 소리가 겹치지 않게).
    WordSheet(
        state = wordSheet,
        translator = app.translator,
        onSpeak = { word ->
            player.pause()
            speakWord(word)
        }
    )

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("기록을 지울까요?") },
            text = { Text("녹음 파일과 사진도 함께 지워지며, 되돌릴 수 없어요.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        player.stop()
                        // 아이 화면(childMode)에는 확인 전 기록에만 메뉴가 있다. 저장소도 아이의 확인된 기록 지우기는 거절한다.
                        // 가족 화면은 childMode가 false라서 메뉴가 늘 보이고 부모처럼 지운다.
                        viewModel.deleteSession(byParent = !childMode) { onBack() }
                    }
                ) { Text("지우기") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("취소") }
            }
        )
    }
}

// ------------------------------------------------------------------ 플레이어 조각

@Composable
private fun PlayerSeekBar(
    fraction: Float,
    enabled: Boolean,
    onSeek: (Float) -> Unit
) {
    var widthPx by remember { mutableIntStateOf(1) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    onSeek((offset.x / widthPx).coerceIn(0f, 1f))
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures { change, _ ->
                    onSeek((change.position.x / widthPx).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(50))
                .background(BlueSoftStrong)
        )
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(6.dp)
                .clip(RoundedCornerShape(50))
                .background(Blue)
        )
    }
}

@Composable
private fun PlayerPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = BlueSoft
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = Dimens.touchMin)
                .padding(horizontal = 6.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = TextMain
            )
        }
    }
}

@Composable
private fun SpeedButton(
    speed: Float,
    onSelect: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(50),
            color = BlueSoft,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .heightIn(min = Dimens.touchMin)
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${formatSpeedLabel(speed)}x",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = Blue
                )
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            listOf(0.75f, 1.0f, 1.25f).forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            "${formatSpeedLabel(option)}x",
                            color = if (option == speed) Blue else TextMain,
                            fontWeight = if (option == speed) FontWeight.SemiBold else FontWeight.Normal
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    }
                )
            }
        }
    }
}

private fun formatSpeedLabel(speed: Float): String =
    if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString()

// ------------------------------------------------------------------ 사진

@Composable
private fun PhotoPager(photos: List<File>) {
    val pagerState = rememberPagerState(pageCount = { photos.size })
    Column {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .height(320.dp)
        ) { page ->
            ZoomablePhoto(file = photos[page])
        }
        if (photos.size > 1) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                repeat(photos.size) { index ->
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .size(if (index == pagerState.currentPage) 8.dp else 6.dp)
                            .background(
                                if (index == pagerState.currentPage) Blue else CardBorder,
                                CircleShape
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoomablePhoto(file: File) {
    var scale by remember(file) { mutableFloatStateOf(1f) }
    var offset by remember(file) { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(16.dp))
            .background(CardWhite)
            .pointerInput(file) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 5f)
                    scale = nextScale
                    offset = if (nextScale > 1f) offset + pan else Offset.Zero
                }
            },
        contentAlignment = Alignment.Center
    ) {
        PhotoImage(
            file = file,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
            contentScale = ContentScale.Fit,
            maxSize = 1600
        )
    }
}

private fun formatDotDate(date: String): String {
    val parsed = date.toLocalDateOrNull() ?: return date
    val dayOfWeek = when (parsed.dayOfWeek.value) {
        1 -> "월"
        2 -> "화"
        3 -> "수"
        4 -> "목"
        5 -> "금"
        6 -> "토"
        else -> "일"
    }
    return "%04d.%02d.%02d (%s)".format(
        parsed.year,
        parsed.monthValue,
        parsed.dayOfMonth,
        dayOfWeek
    )
}

// ------------------------------------------------------------------ 읽은 글

/**
 * '사진에서 읽은 본문'. 줄마다(1.3부터는 한 줄에 한 문장, 1.2 기록은 한 줄에 한 문단) 단어를 누를 수 있게 보이고, 누르면
 * 단어 창이 뜬다(추가 설계 5.4). 줄을 다시 문장으로 나눠([OcrPostProcessor.splitSentences]) [이 문장 번역 보기]가 그 단어가
 * 나온 문장만 번역하게 한다.
 */
@Composable
private fun ReadTextWords(text: String, wordSheet: WordSheetState) {
    val paragraphs = remember(text) {
        text.lines().map(String::trim).filter(String::isNotEmpty).map(OcrPostProcessor::splitSentences)
    }
    Text(
        text = "단어를 누르면 발음과 뜻을 볼 수 있어요.",
        style = MaterialTheme.typography.labelSmall,
        color = TextSub
    )
    Spacer(Modifier.height(8.dp))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        paragraphs.forEach { sentences ->
            TappableWords(
                sentences = sentences,
                onWord = wordSheet::open,
                style = MaterialTheme.typography.bodyLarge,
                color = TextMain
            )
        }
    }
}

// ------------------------------------------------------------------ 아이 모드

/** 아이 모드 상세: 부모님이 남긴 확인 도장·스티커·메모를 보여 준다(수정 불가). */
@Composable
private fun ChildConfirmCard(session: ReadingSession) {
    val sticker = session.effectiveSticker
    SectionCard(
        color = if (session.parentChecked) SuccessSoft else CardWhite,
        borderColor = if (session.parentChecked) SuccessBorder else CardBorder
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when {
                    !session.parentChecked -> "⏳"
                    sticker == StickerType.NONE -> "⭐"
                    else -> sticker.emoji
                },
                fontSize = 28.sp
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (session.parentChecked) "부모님이 확인했어요!" else "부모님 확인을 기다려요",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (session.parentChecked) Success else TextMain
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = when {
                        !session.parentChecked ->
                            "녹음을 올렸어요. 부모님이 듣고 확인 도장을 남겨 주실 거예요."
                        sticker != StickerType.NONE -> "${sticker.label} ${sticker.emoji}"
                        else -> "부모님이 녹음을 듣고 확인해 주셨어요."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSub
                )
                if (session.parentChecked && !session.parentNote.isNullOrBlank()) {
                    Spacer(Modifier.height(7.dp))
                    Text(
                        text = "\"${session.parentNote}\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMain
                    )
                }
            }
        }
    }
}

/** 확인된 기록에는 다시 올리는 카드 대신 안내를 보인다. 확인된 뒤에는 새 기록으로 녹음한다(설계 6.9). */
@Composable
private fun ReRecordLockedCard() {
    SectionCard {
        Text(
            text = "확인된 기록은 새 기록으로 녹음해요",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSub
        )
    }
}

// 마이크 권한을 받은 뒤 할 일.
private const val MIC_START = "start"
private const val MIC_RETAKE = "retake"

/** 상세 화면의 '녹음 다시 올리기' 판에 필요한 상태와 동작. */
private class RerecordState(
    /** 판에 그릴 상태. */
    val panelState: RecordingUiState,
    /** 허브가 이 기록의 다시 녹음을 쥐고 있다(녹음 중·일시정지·미리 듣기). */
    val ownsRecording: Boolean,
    /** 다른 녹음(오늘 읽기나 다른 기록)이 진행 중이다. */
    val otherRecording: Boolean,
    val onStart: () -> Unit,
    val onPause: () -> Unit,
    val onResume: () -> Unit,
    val onStop: () -> Unit,
    val onSave: () -> Unit,
    val onRetake: () -> Unit,
    val onDiscard: () -> Unit
)

/** 녹음 상태에서 이 기록의 다시 녹음 판을 만든다. 시작·다시 녹음은 마이크 권한을 먼저 받는다. */
@Composable
private fun rememberRerecordState(
    viewModel: DetailViewModel,
    recording: RecordingUiState,
    sessionId: String,
    snackbarHostState: SnackbarHostState
): RerecordState {
    val context = LocalContext.current
    val app = context.applicationContext as ReadingStampApp
    val scope = rememberCoroutineScope()

    // 권한 창에 다녀오는 사이 화면이 다시 만들어져도 무엇을 하려 했는지 남긴다.
    var micAction by rememberSaveable { mutableStateOf<String?>(null) }
    val runMicAction: (String) -> Unit = { action ->
        if (action == MIC_RETAKE) viewModel.retakeRerecord() else viewModel.startRerecord()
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

    val thisTake = recording.phase != RecordingPhase.IDLE &&
        recording.purpose == TakePurpose.RERECORD && recording.sessionId == sessionId
    return RerecordState(
        // 다른 녹음이 진행 중이면 판 대신 안내를 보이므로, 판에는 이 기록의 녹음이나 녹음 전 상태만 그린다.
        panelState = if (thisTake || recording.phase == RecordingPhase.IDLE) recording else RecordingUiState(),
        ownsRecording = thisTake,
        otherRecording = recording.phase != RecordingPhase.IDLE && !thisTake,
        onStart = { withMic(MIC_START) },
        onPause = app.recorder::pause,
        onResume = app.recorder::resume,
        onStop = app.recorder::stop,
        onSave = viewModel::saveRerecord,
        onRetake = { withMic(MIC_RETAKE) },
        onDiscard = viewModel::discardRerecord
    )
}

/**
 * 상세의 '녹음 다시 올리기' 자리. 아이 화면은 확인 안내 카드 아래에, 가족 화면은 부모 확인 카드 아래에 그린다.
 * 이 기록에 다시 녹음하는 중이면 그 카드, 확인된 기록이면 잠긴 안내, 다른 녹음이 진행 중이면 그 안내, 아니면 새로 시작하는 카드다.
 */
@Composable
private fun RerecordSection(
    session: ReadingSession,
    rerecord: RerecordState,
    state: DetailUiState,
    viewModel: DetailViewModel
) {
    when {
        // 이 기록에 다시 녹음하는 중이면(확인된 뒤라도) 마저 끝내거나 버릴 수 있다. 그 사이 확인된 기록이면
        // 저장하면 오늘 새 기록이 되고, [다시 녹음]은 달지 않는다.
        rerecord.ownsRecording -> RerecordCard(
            rerecord = rerecord,
            player = viewModel.previewPlayer,
            saving = state.isSaving,
            savesAsNewRecord = !ReviewLoop.canRerecord(session)
        )

        !ReviewLoop.canRerecord(session) -> ReRecordLockedCard()
        rerecord.otherRecording -> SectionCard {
            SectionTitle(title = "녹음 다시 올리기")
            Spacer(Modifier.height(10.dp))
            RecordingElsewhereNotice(text = "다른 녹음이 진행 중이에요. 그 녹음을 마친 뒤에 다시 올릴 수 있어요.")
        }

        else -> RerecordCard(
            rerecord = rerecord,
            player = viewModel.previewPlayer,
            saving = state.isSaving,
            savesAsNewRecord = false
        )
    }
}

/**
 * 아이가 자기 녹음을 다시 올리는 카드. 부모님이 확인하기 전에만 새로 시작할 수 있고, 저장하면 새 판이 된다.
 * [savesAsNewRecord]면 다시 녹음하는 사이 그 기록이 확인됐거나 지워졌다. 저장하면 오늘 새 기록이 되고(녹음은 버리지 않는다),
 * 이 기록에 또 녹음하는 [다시 녹음]은 달지 않는다(저장·버리기만).
 */
@Composable
private fun RerecordCard(
    rerecord: RerecordState,
    player: AudioPlayerManager,
    saving: Boolean,
    savesAsNewRecord: Boolean
) {
    SectionCard {
        SectionTitle(
            title = "녹음 다시 올리기",
            subtitle = if (savesAsNewRecord) {
                "부모님이 확인했거나 지운 기록이에요. 저장하면 오늘 새 기록으로 저장돼요."
            } else {
                "부모님이 확인하기 전에만 다시 올릴 수 있어요. 저장하면 새 녹음이 부모님 확인을 기다려요."
            }
        )
        Spacer(Modifier.height(12.dp))
        RecordingPanel(
            state = rerecord.panelState,
            onStart = rerecord.onStart,
            onPause = rerecord.onPause,
            onResume = rerecord.onResume,
            onStop = rerecord.onStop,
            onSave = rerecord.onSave,
            onRetake = rerecord.onRetake.takeUnless { savesAsNewRecord },
            onDiscard = rerecord.onDiscard,
            player = player,
            saving = saving
        )
    }
}
