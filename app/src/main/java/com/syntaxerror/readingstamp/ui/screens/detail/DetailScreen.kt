package com.syntaxerror.readingstamp.ui.screens.detail

import com.syntaxerror.readingstamp.ui.theme.Dimens
import android.widget.Toast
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syntaxerror.readingstamp.R
import com.syntaxerror.readingstamp.ReadingStampApp
import com.syntaxerror.readingstamp.data.local.ReadingSessionEntity
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.data.model.toLocalDateOrNull
import com.syntaxerror.readingstamp.ui.components.EmptyState
import com.syntaxerror.readingstamp.ui.components.ParentQuizDialog
import com.syntaxerror.readingstamp.ui.components.PhotoImage
import com.syntaxerror.readingstamp.ui.components.SectionCard
import com.syntaxerror.readingstamp.ui.components.SectionTitle
import com.syntaxerror.readingstamp.ui.components.StarRatingDisplay
import com.syntaxerror.readingstamp.ui.components.StickerPicker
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
import com.syntaxerror.readingstamp.util.ShareHelper
import java.io.File

@Composable
fun DetailScreen(
    viewModel: DetailViewModel,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val app = context.applicationContext as ReadingStampApp
    val appSettings by app.settings.settings.collectAsStateWithLifecycle()
    val player = viewModel.player
    val isPlaying by player.isPlaying.collectAsStateWithLifecycle()
    val currentPath by player.currentPath.collectAsStateWithLifecycle()
    val positionMs by player.positionMs.collectAsStateWithLifecycle()
    val durationMs by player.durationMs.collectAsStateWithLifecycle()

    var speed by remember { mutableFloatStateOf(1.0f) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showParentQuiz by remember { mutableStateOf(false) }
    var showExtracted by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }

    DisposableEffect(player) {
        onDispose { player.pause() }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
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
                text = "리딩 기록",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextMain,
                modifier = Modifier.weight(1f)
            )
            if (session != null) {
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
                                if (appSettings.parentLockEnabled) {
                                    showParentQuiz = true
                                } else {
                                    showDeleteConfirm = true
                                }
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
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    EmptyState(
                        emoji = "🔎",
                        title = "기록을 찾을 수 없어요",
                        description = "이미 삭제된 기록일 수 있어요."
                    )
                    Button(onClick = onBack) { Text("캘린더로 돌아가기") }
                }
            }
            return@Column
        }

        val audioFile: File? = remember(session.audioPath) { app.files.resolveAudio(session.audioPath) }
        val photos: List<File> = remember(session.photoPaths) { app.files.resolvePhotos(session.photoPaths) }
        val isCurrent = audioFile != null && player.isCurrent(audioFile) &&
            currentPath == audioFile.absolutePath
        val totalMs = when {
            isCurrent && durationMs > 0L -> durationMs
            else -> session.durationSec * 1000L
        }
        val posMs = if (isCurrent) positionMs else 0L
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
                                        imageVector = if (isCurrent && isPlaying) {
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
                                        text = if (isCurrent && isPlaying) "일시정지" else "재생",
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
                        onClick = viewModel::saveReview,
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
                            Text(
                                text = session.extractedText.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextMain
                            )
                        }
                    }
                }
            }

            item {
                Column {
                    Surface(
                        onClick = {
                            ShareHelper.shareSession(
                                context = context,
                                session = session,
                                files = app.files,
                                chooserTitle = context.getString(R.string.share_chooser_title)
                            )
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
                            Icon(
                                Icons.Rounded.Share,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(19.dp)
                            )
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
                    Text(
                        text = "공유에는 녹음 파일과 책 제목·시간 요약만 담겨요. 촬영한 교재 사진은 공유되지 않아요.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSub,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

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
                        viewModel.deleteSession { filesRemoved ->
                            if (!filesRemoved) {
                                // 기록은 지워졌지만 파일 일부가 남았다는 사실을 화면이 닫힌 뒤에도 알 수 있게 한다.
                                Toast.makeText(
                                    context,
                                    "기록은 지웠지만 녹음·사진 파일 일부를 지우지 못했어요. 다음 정리 때 다시 시도해요.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                            onBack()
                        }
                    }
                ) { Text("지우기") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("취소") }
            }
        )
    }

    if (showParentQuiz) {
        ParentQuizDialog(
            onDismiss = { showParentQuiz = false },
            onSuccess = {
                showParentQuiz = false
                showDeleteConfirm = true
            },
            title = "부모님 확인이 필요해요",
            message = "기록을 지우려면 곱셈 문제를 풀어 주세요."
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
            listOf(0.8f, 1.0f, 1.2f).forEach { option ->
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
