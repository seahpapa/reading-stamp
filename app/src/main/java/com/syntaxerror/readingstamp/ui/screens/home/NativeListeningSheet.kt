package com.syntaxerror.readingstamp.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syntaxerror.readingstamp.data.repository.WordHistoryRepository
import com.syntaxerror.readingstamp.media.TtsNarrator
import com.syntaxerror.readingstamp.ui.components.EmptyState
import com.syntaxerror.readingstamp.ui.components.SpeedChips
import com.syntaxerror.readingstamp.ui.components.rememberPauseRecordingForSpeech
import com.syntaxerror.readingstamp.ui.words.TappableWords
import com.syntaxerror.readingstamp.ui.words.WordLinks
import com.syntaxerror.readingstamp.ui.words.WordSheet
import com.syntaxerror.readingstamp.ui.words.openWordLink
import com.syntaxerror.readingstamp.ui.words.rememberWordSheetState

/**
 * 작은 화면에서도 녹음 버튼이 가려지지 않도록,
 * 사진 기반 '원어민 먼저 듣기' UI는 바텀시트로 분리했다.
 *
 * 문장 목록은 화면 상태([HomeViewModel])에 있다. 고치거나 뺀 문장은 시트를 닫아도 남고, 녹음을 저장하면 그대로 기록된다.
 * 문장 속 단어를 누르면 단어 창이 뜨고([WordSheet], 찾아본 단어는 [wordHistory]에 남는다), 문장 듣기는 줄 끝의 듣기 단추로
 * 한다. 위의 [전체 번역 보기]는 남은 문장 전체를 파파고로 연다(추가 설계 5.4·5.6).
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
    wordHistory: WordHistoryRepository,
    onRetry: () -> Unit,
    onEdit: (index: Int, text: String) -> Unit,
    onRemove: (index: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var speed by remember(speechRate) { mutableFloatStateOf(speechRate) }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    val wordSheet = rememberWordSheetState(wordHistory)
    // 오늘 읽기를 녹음하는 중에 원어민 읽기를 틀면 그 소리가 녹음에 들어가므로, 읽기 전에 녹음을 일시정지한다.
    val pauseRecording = rememberPauseRecordingForSpeech()

    val speakingIndex by tts.speakingIndex.collectAsStateWithLifecycle()
    val isSpeaking by tts.isSpeaking.collectAsStateWithLifecycle()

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
                            description = "읽을 문장이 크게 보이도록 다시 찍어 주세요.\n" +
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
                            text = "${sentences.size}문장",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                pauseRecording()
                                tts.speakAll(sentences, speed)
                            },
                            shape = RoundedCornerShape(50)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.VolumeUp,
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

                    Spacer(Modifier.height(8.dp))

                    TranslateAllRow(
                        sentences = sentences,
                        onOpen = { url ->
                            // 앱 밖으로 나가므로 읽던 것을 멈춘다.
                            tts.stop()
                            openWordLink(context, url)
                        }
                    )

                    Spacer(Modifier.height(14.dp))

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        itemsIndexed(sentences) { index, sentence ->
                            SentenceRow(
                                number = index + 1,
                                sentence = sentence,
                                highlighted = speakingIndex == index,
                                onWord = { word ->
                                    // 단어를 보는 동안 문장 읽기가 겹치지 않게 멈춘다.
                                    tts.stop()
                                    wordSheet.open(word, sentence)
                                },
                                // 전체 듣기와 같은 번호를 붙여 읽는 동안 이 줄이 밝아진다.
                                onSpeak = {
                                    pauseRecording()
                                    tts.speak(sentence, speed, "${TtsNarrator.ID_PREFIX_SENTENCE}$index")
                                },
                                onEdit = { editingIndex = index },
                                onRemove = {
                                    // 읽는 중인 목록이 바뀌므로 멈춘다(엉뚱한 줄이 밝아지거나 뺀 문장을 읽지 않게).
                                    tts.stop()
                                    onRemove(index)
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "단어를 누르면 발음과 뜻을 볼 수 있어요. 줄 끝의 듣기 단추를 누르면 그 문장만 들려줘요.\n" +
                            "글자가 틀렸으면 고치기, 필요 없는 문장은 빼기를 눌러요. 사진 ${scannedPhotos}장에서 읽은 문장이에요.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 시트 안에서 띄워야 시트 위에 뜬다.
        val editing = editingIndex?.let { index -> sentences.getOrNull(index)?.let { index to it } }
        if (editing != null) {
            val (index, sentence) = editing
            SentenceEditDialog(
                sentence = sentence,
                onDismiss = { editingIndex = null },
                onSave = { text ->
                    tts.stop()
                    onEdit(index, text)
                    editingIndex = null
                }
            )
        }

        // 단어 창도 이 시트 위에 띄운다. 발음은 이 시트에서 고른 속도로 들려준다.
        WordSheet(
            state = wordSheet,
            onSpeak = { word ->
                pauseRecording()
                tts.speak(word, speed)
            }
        )
    }
}

/** [전체 번역 보기]: 남은 문장 전체를 파파고로 연다. 너무 길어 앞부분만 보낼 때는 그렇다고 알린다. */
@Composable
private fun TranslateAllRow(sentences: List<String>, onOpen: (url: String) -> Unit) {
    val translation = remember(sentences) { WordLinks.translationUrl(sentences.joinToString(" ")) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(
            onClick = { onOpen(translation.url) },
            shape = RoundedCornerShape(50)
        ) {
            Icon(Icons.Rounded.Translate, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("전체 번역 보기")
        }
        if (translation.truncated) {
            Spacer(Modifier.width(10.dp))
            Text(
                text = "앞부분만 번역해요",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * 문장 한 줄: 번호, 문장(단어마다 누르면 단어 창), 줄 끝의 듣기 단추, 그 아래 [고치기]·[빼기].
 * 단어 누르기와 문장 듣기가 부딪히지 않게 문장 듣기는 줄 끝 단추로만 한다.
 */
@Composable
private fun SentenceRow(
    number: Int,
    sentence: String,
    highlighted: Boolean,
    onWord: (word: String) -> Unit,
    onSpeak: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (highlighted) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                }
            )
            .padding(start = 10.dp)
    ) {
        // 첫 줄 글자, 번호, 듣기 단추의 가운데가 같은 높이(24dp)에 오게 맞춘다.
        Row(verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier
                    .padding(top = 14.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "$number",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.width(8.dp))
            // 단어를 손가락으로 누르기 쉽게 본문 글씨(16sp, 줄 높이 24sp)로 보인다.
            TappableWords(
                sentences = listOf(sentence),
                onWord = { word, _ -> onWord(word) },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 12.dp)
            )
            IconButton(onClick = onSpeak, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = "이 문장 듣기",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 10.dp),
            horizontalArrangement = Arrangement.End
        ) {
            SentenceAction(
                label = "고치기",
                icon = Icons.Rounded.Edit,
                color = MaterialTheme.colorScheme.primary,
                onClick = onEdit
            )
            SentenceAction(
                label = "빼기",
                icon = Icons.Rounded.Close,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = onRemove
            )
        }
    }
}

/** 문장 아래 작은 단추. 아이 손가락에 맞게 누르는 곳은 48dp 이상이다. */
@Composable
private fun SentenceAction(label: String, icon: ImageVector, color: Color, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 48.dp)
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

/** 문장을 직접 고치는 글자 입력 창. 기록에는 한 줄에 한 문장이 남으므로 줄바꿈은 빈칸으로 바꾼다. */
@Composable
private fun SentenceEditDialog(
    sentence: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var text by remember(sentence) { mutableStateOf(sentence) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("문장 고치기") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.replace('\n', ' ') },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 6,
                shape = RoundedCornerShape(12.dp)
            )
        },
        confirmButton = {
            Button(onClick = { onSave(text) }, enabled = text.isNotBlank()) { Text("고치기") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}
