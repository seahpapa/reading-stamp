package com.syntaxerror.readingstamp.ui.screens.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syntaxerror.readingstamp.ReadingStampApp
import com.syntaxerror.readingstamp.R
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.data.model.formatDuration
import com.syntaxerror.readingstamp.data.model.formatFriendlyDate
import com.syntaxerror.readingstamp.ui.components.AudioScrubber
import com.syntaxerror.readingstamp.ui.components.EmptyState
import com.syntaxerror.readingstamp.ui.components.ParentQuizDialog
import com.syntaxerror.readingstamp.ui.components.PhotoImage
import com.syntaxerror.readingstamp.ui.components.Pill
import com.syntaxerror.readingstamp.ui.components.PlayPauseButton
import com.syntaxerror.readingstamp.ui.components.SectionCard
import com.syntaxerror.readingstamp.ui.components.SectionTitle
import com.syntaxerror.readingstamp.ui.components.SpeedChips
import com.syntaxerror.readingstamp.ui.components.StarRatingDisplay
import com.syntaxerror.readingstamp.ui.components.StickerPicker
import com.syntaxerror.readingstamp.ui.components.categoryColor
import com.syntaxerror.readingstamp.ui.theme.Coral
import com.syntaxerror.readingstamp.ui.theme.Teal
import com.syntaxerror.readingstamp.util.ShareHelper
import android.widget.Toast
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

    var speed by remember { mutableFloatStateOf(1.0f) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showParentQuiz by remember { mutableStateOf(false) }
    var showExtracted by remember { mutableStateOf(false) }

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
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
            }
            Text(
                text = "리딩 기록",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            if (session != null) {
                IconButton(onClick = {
                    ShareHelper.shareSession(
                        context = context,
                        session = session,
                        files = app.files,
                        chooserTitle = context.getString(R.string.share_chooser_title)
                    )
                }) {
                    Icon(Icons.Rounded.Share, contentDescription = "공유")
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
                    OutlinedButton(onClick = onBack) { Text("캘린더로 돌아가기") }
                }
            }
            return@Column
        }

        val audioFile: File? = remember(session.audioPath) { app.files.resolveAudio(session.audioPath) }
        val photos: List<File> = remember(session.photoPaths) { app.files.resolvePhotos(session.photoPaths) }

        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Pill(
                            text = "${session.category.emoji} ${session.category.label}",
                            color = categoryColor(session.category).copy(alpha = 0.16f),
                            textColor = categoryColor(session.category)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = formatFriendlyDate(session.date),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = session.title,
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "녹음 ${formatDuration(session.durationSec)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (session.selfRating > 0) {
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "아이 스스로",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(4.dp))
                            StarRatingDisplay(rating = session.selfRating, starSize = 14.dp)
                        }
                    }
                }
            }

            item {
                if (photos.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(categoryColor(session.category).copy(alpha = 0.1f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(session.category.emoji, fontSize = 34.sp)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "사진 없이 녹음한 기록이에요",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    PhotoPager(photos = photos)
                }
            }

            item {
                SectionCard {
                    SectionTitle(
                        title = "녹음 듣기",
                        subtitle = "${formatDuration(session.durationSec)} · 사진을 보며 들어 보세요",
                        emoji = "🎙️"
                    )
                    Spacer(Modifier.height(10.dp))

                    if (audioFile == null) {
                        Text(
                            text = "녹음 파일을 찾을 수 없어요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { player.seekBy(-5_000) },
                                shape = RoundedCornerShape(50)
                            ) { Text("−5초") }
                            Spacer(Modifier.width(16.dp))
                            PlayPauseButton(
                                isPlaying = player.isCurrent(audioFile) &&
                                    currentPath == audioFile.absolutePath &&
                                    isPlaying,
                                onClick = { player.toggle(audioFile) },
                                size = 64.dp
                            )
                            Spacer(Modifier.width(16.dp))
                            OutlinedButton(
                                onClick = { player.seekBy(5_000) },
                                shape = RoundedCornerShape(50)
                            ) { Text("+5초") }
                        }
                        Spacer(Modifier.height(8.dp))
                        AudioScrubber(player = player, file = audioFile)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "배속",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(8.dp))
                            SpeedChips(
                                options = listOf(0.8f, 1.0f, 1.2f),
                                selected = speed,
                                onSelect = {
                                    speed = it
                                    player.setSpeed(it)
                                }
                            )
                        }
                    }
                }
            }

            item {
                SectionCard {
                    SectionTitle(
                        title = "부모 확인",
                        subtitle = "확인 도장을 찍고 칭찬을 남겨 주세요",
                        emoji = "💮"
                    )
                    Spacer(Modifier.height(12.dp))

                    Surface(
                        onClick = viewModel::toggleChecked,
                        shape = RoundedCornerShape(50),
                        color = if (state.checked) {
                            Teal.copy(alpha = 0.18f)
                        } else {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = if (state.checked) Teal else MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (state.checked) "확인 완료 · 다시 누르면 취소" else "확인 도장 찍기",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "칭찬 스티커",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    StickerPicker(
                        selected = state.sticker,
                        enabled = state.checked,
                        onSelect = viewModel::selectSticker
                    )

                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = state.note,
                        onValueChange = viewModel::updateNote,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("한 줄 칭찬 (선택)") },
                        placeholder = { Text("예: 오늘 발음이 많이 좋아졌어!") },
                        minLines = 1,
                        maxLines = 3,
                        shape = RoundedCornerShape(16.dp)
                    )

                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = viewModel::saveReview,
                        enabled = !state.isSaving,
                        shape = RoundedCornerShape(50)
                    ) {
                        if (state.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("부모 확인 저장")
                    }
                }
            }

            if (!session.extractedText.isNullOrBlank()) {
                item {
                    SectionCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showExtracted = !showExtracted },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "📄 추출된 본문",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = if (showExtracted) "접기" else "사진에서 읽은 영어 본문 보기",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = if (showExtracted) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null
                            )
                        }
                        if (showExtracted) {
                            Spacer(Modifier.height(10.dp))
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = session.extractedText.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }

            item {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                ShareHelper.shareSession(
                                    context = context,
                                    session = session,
                                    files = app.files,
                                    chooserTitle = context.getString(R.string.share_chooser_title)
                                )
                            },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Share, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("녹음 공유")
                        }
                        OutlinedButton(
                            onClick = {
                                if (appSettings.parentLockEnabled) {
                                    showParentQuiz = true
                                } else {
                                    showDeleteConfirm = true
                                }
                            },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("기록 삭제")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "공유에는 녹음 파일과 책 제목·시간 요약만 담겨요. 촬영한 교재 사진은 공유되지 않아요.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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

@Composable
private fun PhotoPager(photos: List<File>) {
    val pagerState = rememberPagerState(pageCount = { photos.size })
    Column {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .height(330.dp)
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
                                if (index == pagerState.currentPage) Coral else MaterialTheme.colorScheme.outline,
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
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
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
