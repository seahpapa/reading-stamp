package com.syntaxerror.readingstamp.ui.words

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import com.syntaxerror.readingstamp.ui.components.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import com.syntaxerror.readingstamp.data.repository.WordHistoryRepository
import com.syntaxerror.readingstamp.media.TtsNarrator
import com.syntaxerror.readingstamp.translate.Outcome
import com.syntaxerror.readingstamp.translate.WordTranslator
import com.syntaxerror.readingstamp.ui.components.rememberPauseRecordingForSpeech

/** 연 단어 창: 정리한 단어와 그 단어가 나온 문장. 단어 찾기에서 열었으면 문장이 없다(null). */
@Immutable
data class OpenedWord(val word: String, val sentence: String?)

/**
 * 단어 창을 여닫는 상태. [open]은 창을 열면서 그 단어를 찾아본 단어에 남긴다(추가 설계 5.4: 창을 열면 남긴다).
 * 남기는 일은 여는 그때 한 번만 한다. 화면을 다시 그려도, 화면이 다시 만들어져 창이 복원돼도 다시 남기지 않는다. 창이 뜻을 번역해
 * 보이면 [saveMeaning]이 그 뜻도 남긴다.
 *
 * 열린 창은 화면이 다시 만들어져도(회전, 글자 크기·창 크기 변경, 앱이 뒤에서 죽었다 돌아옴) 같은 단어로 다시 열린다
 * ([rememberWordSheetState], [saver]). 남기는 것은 열린 단어와 그 문장 글자뿐이다. 뜻은 창이 다시 열릴 때 새로 불러온다.
 * [history]는 저장하지 않고 복원할 때 다시 연결한다. [restored]가 있으면 그 창이 열린 채 시작한다(복원용이고, 찾아본 단어에는
 * 남기지 않는다).
 */
@Stable
class WordSheetState(private val history: WordHistoryRepository, restored: OpenedWord? = null) {

    /** 지금 연 단어 창. 닫혀 있으면 null. */
    var opened: OpenedWord? by mutableStateOf(restored)
        private set

    /** [word](정리한 단어)의 창을 연다. [sentence]가 있으면 [이 문장 번역 보기]가 생긴다. */
    fun open(word: String, sentence: String? = null) {
        history.record(word)
        opened = OpenedWord(word, sentence)
    }

    fun dismiss() {
        opened = null
    }

    /** 창이 번역해 보인 [meaning]을 찾아본 단어 [word]에 남긴다(목록에 있는 단어에만 붙는다). */
    fun saveMeaning(word: String, meaning: String) {
        history.setMeaning(word, meaning)
    }

    companion object {

        /**
         * 단어 창 상태를 화면 상태 저장소(화면이 다시 만들어지거나 앱이 뒤에서 죽었다 돌아와도 남는 곳)에 맡기는 저장기. 열린 창이면
         * 단어와 문장 글자만 남긴다(문장이 없으면 단어 하나, 있으면 단어와 문장 둘). 닫힌 창은 남길 것이 없어서 null이고, 그래서 닫은
         * 창은 복원되지 않는다. 복원은 같은 단어와 문장의 창을 열린 채로 만들 뿐 창을 새로 여는 일(찾아본 단어에 남기기)은 하지
         * 않는다. 읽을 수 없는 값은 복원하지 않아(null) 닫힌 창으로 시작한다.
         */
        fun saver(history: WordHistoryRepository): Saver<WordSheetState, Any> = Saver(
            save = { state ->
                state.opened?.let { opened ->
                    ArrayList<String>(2).apply {
                        add(opened.word)
                        opened.sentence?.let { sentence -> add(sentence) }
                    }
                }
            },
            restore = { saved -> restoreOpened(saved)?.let { opened -> WordSheetState(history, restored = opened) } }
        )

        /** [saver]가 남긴 값에서 열린 단어를 되살린다. 모양이 맞지 않거나 단어가 비었으면 null. */
        private fun restoreOpened(saved: Any): OpenedWord? {
            val parts = saved as? List<*> ?: return null
            if (parts.size !in 1..2 || parts.any { it !is String }) return null
            val word = parts[0] as String
            if (word.isBlank()) return null
            return OpenedWord(word, sentence = parts.getOrNull(1) as String?)
        }
    }
}

/**
 * 단어 창 상태를 만든다. 화면이 다시 만들어져도(회전, 글자 크기·창 크기 변경) 열린 창이 같은 단어로 남는다([WordSheetState.saver]).
 * 닫은 창은 남지 않는다.
 */
@Composable
fun rememberWordSheetState(history: WordHistoryRepository): WordSheetState {
    val saver = remember(history) { WordSheetState.saver(history) }
    return rememberSaveable(history, saver = saver) { WordSheetState(history) }
}

/**
 * 단어 창(아래에서 올라오는 창): 단어(크게), [발음 듣기], 뜻, 문장이 있으면 [이 문장 번역 보기].
 * 뜻은 창이 열리면 저절로 나온다(기기 안 번역, [translator]). 번역 데이터가 없으면 받는 동안 진행 표시와 안내가 보이고, 받지 못하면
 * 안내와 [다시 시도]가 보인다. [이 문장 번역 보기]를 누르면 같은 방식으로 문장 번역이 창 안에 나온다.
 * [onSpeak]는 단어를 원어민 읽기로 들려준다. 다른 바텀시트 위에 띄우려면 그 시트의 내용 안에서 부른다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordSheet(state: WordSheetState, translator: WordTranslator, onSpeak: (String) -> Unit) {
    val opened = state.opened ?: return
    ModalBottomSheet(
        onDismissRequest = state::dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 긴 문장을 번역하면 창이 길어질 수 있다. 작은 화면에서도 끝까지 볼 수 있게 한다.
                .verticalScroll(rememberScrollState())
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
            // 뜻은 창이 열리면 저절로 나온다. 번역해 보인 뜻은 찾아본 단어에도 남는다.
            TranslationBox(
                translator = translator,
                key = opened,
                ask = { translator.translateWord(opened.word) },
                textStyle = MaterialTheme.typography.headlineMedium,
                minHeight = 76.dp,
                onTranslated = { meaning -> state.saveMeaning(opened.word, meaning) }
            )
            opened.sentence?.let { sentence ->
                SentenceTranslation(sentence = sentence, translator = translator, key = opened)
            }
        }
    }
}

/**
 * [이 문장 번역 보기]: 누르기 전에는 단추 하나, 누르면 그 자리에 문장 번역이 나온다(뜻과 같은 로딩·안내).
 * 문장 번역은 누른 뒤에야 시작한다. 번역 데이터 받기는 단어 뜻이 이미 시작해 두었다.
 */
@Composable
private fun SentenceTranslation(sentence: String, translator: WordTranslator, key: Any) {
    var shown by remember(key) { mutableStateOf(false) }
    if (!shown) {
        WordAction(
            label = "이 문장 번역 보기",
            icon = Icons.Rounded.Translate,
            onClick = { shown = true }
        )
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "이 문장 번역",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TranslationBox(
                translator = translator,
                key = key,
                ask = { translator.translateSentence(sentence) },
                textStyle = MaterialTheme.typography.titleMedium,
                minHeight = 64.dp
            )
        }
    }
}

/**
 * 번역 한 줄을 보이는 상자. 보이면 바로 [ask]로 번역을 묻고(한 번), 답이 올 때까지는 작은 진행 표시를 보인다. 무엇을 그릴지는
 * [WordSheetRules.meaningLine]이 정한다. 번역 데이터를 준비하는 중이라는 답이면 준비가 끝나는 대로 [WordSheetRules.translateWhenReady]가
 * 한 번 더 묻는다. 받기가 실패해도 저절로 다시 묻지 않는다: [다시 시도]를 누를 때만 새로 묻는다([attempt]가 효과를 새로 시작시킨다).
 * 번역한 글이 오면 [onTranslated]로 알린다. [key]가 바뀌면(다른 창) 처음부터 다시 한다.
 */
@Composable
private fun TranslationBox(
    translator: WordTranslator,
    key: Any,
    ask: suspend () -> Outcome,
    textStyle: TextStyle,
    minHeight: Dp,
    onTranslated: (String) -> Unit = {}
) {
    var outcome by remember(key) { mutableStateOf<Outcome?>(null) }
    var attempt by remember(key) { mutableIntStateOf(0) }
    val modelState by translator.state.collectAsStateWithLifecycle()
    val currentAsk by rememberUpdatedState(ask)
    val currentOnTranslated by rememberUpdatedState(onTranslated)

    LaunchedEffect(translator, key, attempt) {
        outcome = null
        WordSheetRules.translateWhenReady(translator, { currentAsk() }) { answer ->
            outcome = answer
            if (answer is Outcome.Translated) currentOnTranslated(answer.text)
        }
    }

    val line = WordSheetRules.meaningLine(outcome, modelState)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = minHeight)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            when (line) {
                is MeaningLine.Loading -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                    line.note?.let { note ->
                        Text(
                            text = note,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                is MeaningLine.Text -> Text(
                    text = line.text,
                    style = textStyle,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    textAlign = TextAlign.Center
                )

                is MeaningLine.Notice -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = line.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    if (line.canRetry) {
                        Button(
                            onClick = { attempt++ },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text("다시 시도")
                        }
                    }
                }
            }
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
