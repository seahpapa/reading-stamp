package com.syntaxerror.readingstamp.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syntaxerror.readingstamp.media.TtsNarrator
import com.syntaxerror.readingstamp.ui.components.EmptyState
import com.syntaxerror.readingstamp.ui.components.SpeedChips

/**
 * 작은 화면에서도 녹음 버튼이 가려지지 않도록,
 * 사진 기반 '원어민 먼저 듣기' UI는 바텀시트로 분리했다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NativeListeningSheet(
    sentences: List<String>,
    scannedPhotos: Int,
    isExtracting: Boolean,
    hasPhotos: Boolean,
    speechRate: Float,
    tts: TtsNarrator,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var speed by remember(speechRate) { mutableFloatStateOf(speechRate) }
    var excluded by remember(sentences) { mutableStateOf(emptySet<Int>()) }

    val speakingIndex by tts.speakingIndex.collectAsStateWithLifecycle()
    val isSpeaking by tts.isSpeaking.collectAsStateWithLifecycle()

    val playable = remember(sentences, excluded) {
        sentences.indices.filter { it !in excluded }
    }
    val highlightedRow = if (speakingIndex in playable.indices) playable[speakingIndex] else -1

    ModalBottomSheet(
        onDismissRequest = {
            tts.stop()
            onDismiss()
        },
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "🎧 원어민 먼저 듣기",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "사진에서 찾은 영어 본문을 원어민 발음으로 들려줘요",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))

            when {
                !hasPhotos -> {
                    EmptyState(
                        emoji = "📷",
                        title = "사진이 아직 없어요",
                        description = "책 페이지를 찍거나 앨범에서 골라 주세요."
                    )
                }

                isExtracting -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "사진에서 영어 본문을 읽는 중이에요…",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "처음 한 번은 글자인식 모델을 준비하느라 조금 걸릴 수 있어요.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                sentences.isEmpty() -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        EmptyState(
                            emoji = "🔍",
                            title = "영어 본문을 찾지 못했어요",
                            description = "기사 본문이 크게 보이도록 다시 찍어 주세요.\n" +
                                "글자만 선명하게 나오면 훨씬 잘 찾아요."
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onRetry, shape = RoundedCornerShape(50)) {
                                Text("다시 읽기")
                            }
                            FilledTonalButton(
                                onClick = {
                                    tts.stop()
                                    onDismiss()
                                },
                                shape = RoundedCornerShape(50)
                            ) {
                                Text("닫기")
                            }
                        }
                    }
                }

                else -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "속도",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(10.dp))
                        SpeedChips(
                            options = listOf(0.7f, 0.85f, 1.0f),
                            selected = speed,
                            onSelect = {
                                speed = it
                                tts.stop()
                            }
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "${playable.size}문장",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                tts.speakAll(playable.map { sentences[it] }, speed)
                            },
                            enabled = playable.isNotEmpty(),
                            shape = RoundedCornerShape(50)
                        ) {
                            Icon(
                                Icons.Rounded.VolumeUp,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("전체 듣기")
                        }
                        FilledTonalButton(
                            onClick = { tts.stop() },
                            enabled = isSpeaking,
                            shape = RoundedCornerShape(50)
                        ) {
                            Text("정지")
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        itemsIndexed(sentences) { index, sentence ->
                            val isExcluded = index in excluded
                            val isHighlighted = highlightedRow == index
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (isHighlighted) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                        }
                                    )
                                    .clickable(enabled = !isExcluded) {
                                        tts.speak(sentence, speed, "row$index")
                                    }
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${index + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = sentence,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isExcluded) {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = {
                                        excluded = if (isExcluded) excluded - index else excluded + index
                                    },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = if (isExcluded) "다시 넣기" else "듣지 않기",
                                        modifier = Modifier.size(15.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "문장을 누르면 그 문장만 다시 들려줘요. X를 누르면 듣지 않아요.\n" +
                            "사진 ${scannedPhotos}장에서 ${sentences.size}문장을 찾았어요.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
