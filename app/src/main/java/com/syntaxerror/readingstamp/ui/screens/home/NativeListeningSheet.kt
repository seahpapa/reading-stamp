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
import com.syntaxerror.readingstamp.ui.components.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syntaxerror.readingstamp.data.repository.WordHistoryRepository
import com.syntaxerror.readingstamp.media.TtsNarrator
import com.syntaxerror.readingstamp.translate.Outcome
import com.syntaxerror.readingstamp.translate.WordTranslator
import com.syntaxerror.readingstamp.ui.components.EmptyState
import com.syntaxerror.readingstamp.ui.components.SpeedChips
import com.syntaxerror.readingstamp.ui.components.rememberPauseRecordingForSpeech
import com.syntaxerror.readingstamp.ui.words.MeaningLine
import com.syntaxerror.readingstamp.ui.words.TappableWords
import com.syntaxerror.readingstamp.ui.words.WordSheet
import com.syntaxerror.readingstamp.ui.words.WordSheetRules
import com.syntaxerror.readingstamp.ui.words.rememberWordSheetState

/**
 * 작은 화면에서도 녹음 버튼이 가려지지 않도록,
 * 사진 기반 '원어민 먼저 듣기' UI는 바텀시트로 분리했다.
 *
 * 문장 목록은 화면 상태([HomeViewModel])에 있다. 고치거나 뺀 문장은 시트를 닫아도 남고, 녹음을 저장하면 그대로 기록된다.
 * 문장 속 단어를 누르면 단어 창이 뜨고([WordSheet], 찾아본 단어는 [wordHistory]에 남는다), 문장 듣기는 줄 끝의 듣기 단추로
 * 한다. 위의 [전체 번역 보기]는 남은 문장 전체를 기기 안에서([translator]) 한국어로 번역해 문장 아래에 차례로 채운다(추가 설계
 * 5.4·5.6). 시트를 닫으면 번역도 멈춘다. 번역 데이터를 받는 일은 멈추지 않는다.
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
    translator: WordTranslator,
    onRetry: () -> Unit,
    onEdit: (index: Int, text: String) -> Unit,
    onRemove: (index: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var speed by remember(speechRate) { mutableFloatStateOf(speechRate) }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    val wordSheet = rememberWordSheetState(wordHistory)
    // 오늘 읽기를 녹음하는 중에 원어민 읽기를 틀면 그 소리가 녹음에 들어가므로, 읽기 전에 녹음을 일시정지한다.
    val pauseRecording = rememberPauseRecordingForSpeech()

    // [전체 번역 보기]: 문장마다 한국어를 차례로 채운다. 이 시트가 닫히면 효과가 취소돼 멈춘다. 번역은 문장 글을 열쇠로 둬서,
    // 문장을 고치거나 빼도 번역이 엉뚱한 줄에 붙지 않는다(바뀐 문장은 새로 번역한다).
    var showTranslations by remember { mutableStateOf(false) }
    var translateAttempt by remember { mutableIntStateOf(0) }
    var translating by remember { mutableStateOf(false) }
    val translations = remember { mutableStateMapOf<String, Outcome>() }
    val modelState by translator.state.collectAsStateWithLifecycle()
    LaunchedEffect(showTranslations, sentences, translateAttempt) {
        if (!showTranslations) return@LaunchedEffect
        translating = true
        try {
            WordSheetRules.translateAllWhenReady(translator, sentences) { sentence, outcome -> translations[sentence] = outcome }
        } finally {
            translating = false
        }
    }
    // 도는 동안 단추 곁에 보일 것: 번역 데이터를 기다리는 문장이 있으면 그 안내, 없으면 진행 표시만.
    val translateStatus: MeaningLine? = if (showTranslations && translating) {
        val waitingForData = sentences.any { translations[it] == Outcome.Preparing }
        WordSheetRules.meaningLine(if (waitingForData) Outcome.Preparing else null, modelState)
    } else {
        null
    }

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
                        status = translateStatus,
                        onTranslate = {
                            if (showTranslations) {
                                // 이미 보이는 중이면 한 번 더 눌러 번역하지 못한 문장을 다시 번역한다.
                                translateAttempt++
                            } else {
                                showTranslations = true
                            }
                        },
                        onRetry = { translateAttempt++ }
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
                                translation = if (showTranslations) translations[sentence] else null,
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
                        // 안내 글은 목록 맨 끝에 둔다. 작은 화면에서는 목록이 시트의 남는 자리를 다 써서, 목록 밖에 두면 안내 글이 잘려 보이지 않는다.
                        item {
                            Text(
                                text = "단어를 누르면 발음과 뜻을 볼 수 있어요. 줄 끝의 듣기 단추를 누르면 그 문장만 들려줘요.\n" +
                                    "글자가 틀렸으면 고치기, 필요 없는 문장은 빼기를 눌러요. 사진 ${scannedPhotos}장에서 읽은 문장이에요.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                    }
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
            translator = translator,
            onSpeak = { word ->
                pauseRecording()
                tts.speak(word, speed)
            }
        )
    }
}

/**
 * [전체 번역 보기]: 남은 문장 전체를 기기 안에서 한국어로 번역해 문장 아래에 채운다(채우는 일은 시트가 한다). 번역이 도는 동안은
 * [status]가 있어서 단추를 잠그고 곁에 작은 진행 표시를 보인다. 번역 데이터를 받는 중이면 그 안내, 받지 못했으면 안내와
 * [다시 시도]([onRetry])를 보인다. 도는 중이 아니면 [status]가 null이고, 단추를 다시 누르면 번역하지 못한 문장을 다시 번역한다.
 */
@Composable
private fun TranslateAllRow(status: MeaningLine?, onTranslate: () -> Unit, onRetry: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = onTranslate,
                enabled = status == null,
                shape = RoundedCornerShape(50)
            ) {
                Icon(Icons.Rounded.Translate, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("전체 번역 보기")
            }
            if (status is MeaningLine.Loading) {
                Spacer(Modifier.width(12.dp))
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                status.note?.let { note ->
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = note,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        if (status is MeaningLine.Notice) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = status.message,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (status.canRetry) {
                    TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("다시 시도")
                    }
                }
            }
        }
    }
}

/**
 * 문장 한 줄: 번호, 문장(단어마다 누르면 단어 창), 줄 끝의 듣기 단추, 그 아래 한국어 번역([translation], [전체 번역 보기]를 눌렀을
 * 때만), 그 아래 [고치기]·[빼기]. 번역하지 못한 문장은 그 안내 한 줄, 아직 번역하지 않았거나 번역 데이터를 기다리는 문장은 아무것도
 * 보이지 않는다(기다리는 안내는 단추 곁에 한 번만 보인다).
 * 단어 누르기와 문장 듣기가 부딪히지 않게 문장 듣기는 줄 끝 단추로만 한다.
 */
@Composable
private fun SentenceRow(
    number: Int,
    sentence: String,
    highlighted: Boolean,
    translation: Outcome?,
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
        // 번역은 영어 글자와 같은 줄에서 시작하도록 번호 동그라미(20dp)와 간격(8dp)만큼 들여 쓴다.
        when (translation) {
            is Outcome.Translated -> Text(
                text = translation.text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(start = 28.dp, end = 12.dp, bottom = 6.dp)
            )

            is Outcome.Problem -> Text(
                text = translation.message,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 28.dp, end = 12.dp, bottom = 6.dp)
            )

            Outcome.Preparing, null -> Unit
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
