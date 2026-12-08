package com.syntaxerror.readingstamp.ui.words

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import com.syntaxerror.readingstamp.data.repository.WordHistoryRepository
import com.syntaxerror.readingstamp.media.TtsNarrator
import com.syntaxerror.readingstamp.ui.components.rememberPauseRecordingForSpeech

/** 연 단어 창: 정리한 단어와 그 단어가 나온 문장. 단어 찾기에서 열었으면 문장이 없다(null). */
@Immutable
data class OpenedWord(val word: String, val sentence: String?)

/**
 * 단어 창을 여닫는 상태. [open]은 창을 열면서 그 단어를 찾아본 단어에 남긴다(추가 설계 5.4: 창을 열면 남긴다).
 * 남기는 일은 여는 그때 한 번만 한다. 화면을 다시 그려도 다시 남기지 않는다.
 */
@Stable
class WordSheetState(private val history: WordHistoryRepository) {

    /** 지금 연 단어 창. 닫혀 있으면 null. */
    var opened: OpenedWord? by mutableStateOf(null)
        private set

    /** [word](정리한 단어)의 창을 연다. [sentence]가 있으면 [이 문장 번역 보기]가 생긴다. */
    fun open(word: String, sentence: String? = null) {
        history.record(word)
        opened = OpenedWord(word, sentence)
    }

    fun dismiss() {
        opened = null
    }
}

@Composable
fun rememberWordSheetState(history: WordHistoryRepository): WordSheetState =
    remember(history) { WordSheetState(history) }

/**
 * 단어 창(아래에서 올라오는 창): 단어(크게), [발음 듣기], [뜻 보기], 문장이 있으면 [이 문장 번역 보기].
 * [onSpeak]는 단어를 원어민 읽기로 들려준다. 다른 바텀시트 위에 띄우려면 그 시트의 내용 안에서 부른다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordSheet(state: WordSheetState, onSpeak: (String) -> Unit) {
    val opened = state.opened ?: return
    val context = LocalContext.current
    ModalBottomSheet(
        onDismissRequest = state::dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = opened.word,
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            WordAction(
                label = "발음 듣기",
                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                primary = true,
                onClick = { onSpeak(opened.word) }
            )
            WordAction(
                label = "뜻 보기",
                icon = Icons.AutoMirrored.Rounded.MenuBook,
                onClick = { openWordLink(context, WordLinks.dictionaryUrl(opened.word)) }
            )
            opened.sentence?.let { sentence ->
                WordAction(
                    label = "이 문장 번역 보기",
                    icon = Icons.Rounded.Translate,
                    onClick = { openWordLink(context, WordLinks.translationUrl(sentence).url) }
                )
            }
            Text(
                text = if (opened.sentence != null) {
                    "뜻과 번역은 네이버 영어사전·파파고에서 열려요."
                } else {
                    "뜻은 네이버 영어사전에서 열려요."
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

/** 단어 창의 큰 단추. 아이 손가락에 맞게 높이 52dp. */
@Composable
private fun WordAction(label: String, icon: ImageVector, onClick: () -> Unit, primary: Boolean = false) {
    val modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 52.dp)
    val shape = RoundedCornerShape(50)
    val content: @Composable () -> Unit = {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.titleSmall)
    }
    if (primary) {
        Button(onClick = onClick, modifier = modifier, shape = shape) { content() }
    } else {
        FilledTonalButton(onClick = onClick, modifier = modifier, shape = shape) { content() }
    }
}

/**
 * 단어를 누를 수 있는 글. [sentences]를 빈칸 하나로 이어 보이고, 영어 단어 토막마다 누르는 곳을 둔다([WordTokens.split]).
 * 누르면 [onWord]에 정리한 단어와 그 단어가 나온 문장이 온다. 숫자·기호뿐인 토막과 빈칸은 누를 수 없다.
 * 누르는 동안 그 단어 뒤에 옅은 색을 깔아 어느 단어를 눌렀는지 보인다.
 */
@Composable
fun TappableWords(
    sentences: List<String>,
    onWord: (word: String, sentence: String) -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = Color.Unspecified
) {
    val pressedColor = MaterialTheme.colorScheme.primaryContainer
    val currentOnWord by rememberUpdatedState(onWord)
    val text = remember(sentences, pressedColor) {
        val linkStyles = TextLinkStyles(pressedStyle = SpanStyle(background = pressedColor))
        buildAnnotatedString {
            sentences.forEachIndexed { index, sentence ->
                if (index > 0) append(' ')
                for (token in WordTokens.split(sentence)) {
                    val word = token.word
                    if (word == null) {
                        append(token.text)
                        continue
                    }
                    // 누르는 곳은 보이는 글자까지만. 뒤의 빈칸은 누르는 곳이 아니다.
                    val visible = token.text.trimEnd()
                    withLink(LinkAnnotation.Clickable(tag = word, styles = linkStyles) { currentOnWord(word, sentence) }) {
                        append(visible)
                    }
                    append(token.text.substring(visible.length))
                }
            }
        }
    }
    Text(text = text, modifier = modifier, style = style, color = color)
}

/**
 * 단어 창의 [발음 듣기]에 쓰는 원어민 읽기를 이 화면에 하나 둔다. 설정의 미국/영국식과 속도를 따르고, 화면이 사라지면 끈다.
 * 읽기 엔진은 처음 들려줄 때 준비한다([TtsNarrator]). 원어민 듣기 시트처럼 이미 원어민 읽기가 있는 화면은 그것을 쓴다.
 * 녹음 중이면 읽기 전에 녹음을 일시정지한다([rememberPauseRecordingForSpeech]).
 */
@Composable
fun rememberWordSpeaker(settings: SettingsRepository): (String) -> Unit {
    val context = LocalContext.current
    val current by settings.settings.collectAsStateWithLifecycle()
    val tts = remember { TtsNarrator(context) }
    DisposableEffect(tts) {
        onDispose { tts.shutdown() }
    }
    LaunchedEffect(tts, current.voiceLocale) { tts.setVoice(current.voiceLocale) }
    val rate = current.speechRate
    val pauseRecording = rememberPauseRecordingForSpeech()
    return remember(tts, rate, pauseRecording) {
        { word: String ->
            pauseRecording()
            tts.speak(word, rate)
        }
    }
}

/**
 * 사전·번역 주소를 연다([WordLinks.open]). 열 앱이 없으면 "열 수 있는 앱이 없어요"를 잠깐 보인다.
 * 단어 창과 원어민 듣기는 바텀시트라 그 위에서도 보이게 토스트로 알린다.
 */
fun openWordLink(context: Context, url: String) {
    if (!WordLinks.open(context, url)) {
        Toast.makeText(context, NO_APP_MESSAGE, Toast.LENGTH_SHORT).show()
    }
}

private const val NO_APP_MESSAGE = "열 수 있는 앱이 없어요"
