package com.syntaxerror.readingstamp.media

import android.content.Context
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 사진에서 뽑아낸 영어 본문.
 * [sentences]는 문장별 재청취용으로 나눈 목록이다(원어민 듣기에서 아이가 고치고 뺀 뒤의 목록이 기록에 남는다).
 * [skippedLines]는 본문이 아니라고 버린 OCR 줄 수다.
 * [titleCandidate]는 첫 사진의 줄로만 구한 제목 후보다([HeadlineFinder.titleOf]). 첫 사진에 큰 글씨 제목이 없거나 첫 사진을
 * 읽지 못했으면 null이다. 읽은 그때 제목 칸에 쓰고 따로 남기지 않는다.
 */
data class ExtractedText(
    val sentences: List<String>,
    val scannedPhotos: Int,
    val skippedLines: Int,
    val titleCandidate: String? = null
) {
    val isEmpty: Boolean get() = sentences.isEmpty()
}

/**
 * ML Kit Text Recognition(한국어 모델: 한글+라틴 문자)으로 사진에서 영어 본문을 자동 추출한다.
 *
 * ML Kit 호출(번들 모델)만 이 클래스가 맡고, 실제 판별은 [OcrPostProcessor]가 한다.
 * 줄(Line) 단위로 위치와 블록 번호까지 받아 다음 순서로 본문만 남긴다.
 *  1. 쓰레기 줄 제거 — 깨진 문자·한글·세로 캡션·너무 짧은 줄(문단 끝의 짧은 줄은 살린다),
 *     그리고 글씨 크기가 본문과 다른 줄(제목 같은 큰 글씨, 사진 설명·출처 같은 작은 글씨) 빼기
 *  2. 넓은 띠·구역(위부터)·단(왼쪽부터)·블록(위부터) 순서로 놓고 문단 묶기(문장이 이어지면 블록을 넘어 잇는다)
 *  3. 문장으로 나눠 실제 영어 산문인지 점수로 확인
 * 줄·문장 길이 기준은 [OcrProfile](신문/책)을 따른다. 첫 사진에서는 큰 글씨 제목을 찾아 제목 후보로 돌려준다([HeadlineFinder]).
 * 통과한 문단이 없으면 빈 결과를 돌려준다(깨진 문장을 억지로 보여주지 않는다).
 */
class OcrTextExtractor(private val context: Context) {

    /**
     * OCR 엔진은 실제로 필요할 때 한 번만 만든다.
     * 예전에는 `by lazy`라 OCR을 한 번도 쓰지 않고 화면만 닫아도 close()가 엔진을
     * 강제로 만들었다가 닫았다. 이제는 만들어진 경우에만 닫는다.
     */
    private val recognizerLock = Any()
    private var recognizerInstance: TextRecognizer? = null

    private val recognizer: TextRecognizer
        get() = synchronized(recognizerLock) {
            recognizerInstance ?: TextRecognition
                // 한글+라틴 문자를 함께 읽는 한국어 모델. 라틴 전용 모델은 한글을 읽지 못해
                // `0l`, `94öCH` 같은 깨진 문자열로 돌려주었다.
                .getClient(KoreanTextRecognizerOptions.Builder().build())
                .also { recognizerInstance = it }
        }

    /**
     * [files]를 차례로 읽는다. 읽지 못한 사진은 건너뛴다. 취소되면(사진이 바뀌었다) 남은 사진은 읽지 않고 취소를 그대로 알린다.
     */
    suspend fun extract(files: List<File>, profile: OcrProfile): ExtractedText = withContext(Dispatchers.IO) {
        if (files.isEmpty()) {
            return@withContext ExtractedText(emptyList(), 0, 0)
        }
        val sentences = mutableListOf<String>()
        var skipped = 0
        var scanned = 0
        var titleCandidate: String? = null
        for ((index, file) in files.withIndex()) {
            ensureActive()
            if (!file.exists()) continue
            scanned++
            val result = recognizeOrNull(file) ?: continue
            // 사진마다 좌표계가 다르므로 한 장씩 따로 처리한다.
            val lines = collectLines(result)
            if (index == 0) titleCandidate = HeadlineFinder.titleOf(lines, profile)
            val body = OcrPostProcessor.process(lines, profile)
            sentences += body.sentences
            skipped += body.droppedLines
        }
        ExtractedText(
            sentences = sentences,
            scannedPhotos = scanned,
            skippedLines = skipped,
            titleCandidate = titleCandidate
        )
    }

    /** ML Kit 결과를 블록 → 줄로 내려가 위치·블록 번호와 함께 [OcrLine]으로 옮긴다. */
    private fun collectLines(result: Text): List<OcrLine> = buildList {
        result.textBlocks.forEachIndexed { blockIndex, block ->
            for (line in block.lines) {
                val box = line.boundingBox ?: continue
                if (line.text.isBlank()) continue
                add(OcrLine(line.text, box.left, box.top, box.right, box.bottom, blockIndex))
            }
        }
    }

    /** 추출된 본문을 문장 단위로 나눈다. */
    fun splitSentences(raw: String): List<String> = OcrPostProcessor.splitSentences(raw)

    /** 실제로 생성된 엔진만 닫는다. 생성 전이면 아무 것도 하지 않는다. */
    fun close() {
        val target = synchronized(recognizerLock) {
            recognizerInstance.also { recognizerInstance = null }
        }
        if (target != null) runCatching { target.close() }
    }

    // -------------------------------------------------------------- internal

    /** 한 장을 읽는다. 읽지 못하면(사진을 열 수 없거나 인식 실패) null이다. 취소는 삼키지 않고 그대로 올려 보낸다. */
    private suspend fun recognizeOrNull(file: File): Text? =
        try {
            recognize(file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            null
        }

    private suspend fun recognize(file: File): Text {
        val image = InputImage.fromFilePath(context, Uri.fromFile(file))
        return suspendCancellableCoroutine { continuation ->
            recognizer.process(image)
                .addOnSuccessListener { text ->
                    if (continuation.isActive) continuation.resume(text)
                }
                .addOnFailureListener { error ->
                    if (continuation.isActive) continuation.resumeWithException(error)
                }
        }
    }

}

/**
 * Android TextToSpeech 래퍼.
 * - 미국식(en-US) / 영국식(en-GB) 선택
 * - 속도 0.7x / 0.85x / 1.0x
 * - 전체 연속 재생 및 문장별 재청취
 */
class TtsNarrator(context: Context) {

    private val appContext = context.applicationContext

    /**
     * tts·ready·initializing·pending은 UI 스레드와 TTS 초기화 콜백 스레드가 함께 만진다.
     * 한 번에 한 스레드만 접근하도록 lock으로 감싼다.
     */
    private val lock = Any()

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var ready = false

    private var initializing = false
    private var voiceLocale: String = LOCALE_US
    private val pending = mutableListOf<() -> Unit>()

    /** 초기화 시도 횟수. shutdown() 뒤에 도착한 옛 콜백을 무시하는 데 쓴다. */
    private var initGeneration = 0

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    /** 현재 읽고 있는 문장 인덱스. 문장 번호 id([ID_PREFIX_SENTENCE] + 번호)로 읽을 때만 채워진다(전체 듣기, 줄 끝 듣기). */
    private val _speakingIndex = MutableStateFlow(-1)
    val speakingIndex: StateFlow<Int> = _speakingIndex.asStateFlow()

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            _isSpeaking.value = true
            _speakingIndex.value = parseIndex(utteranceId)
        }

        override fun onDone(utteranceId: String?) {
            // 큐에 다음 문장이 있으면 onStart가 곧 이어서 상태를 갱신한다.
            if (_speakingIndex.value == parseIndex(utteranceId)) {
                _isSpeaking.value = false
                _speakingIndex.value = -1
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            _isSpeaking.value = false
            _speakingIndex.value = -1
        }
    }

    fun ensureReady(action: (() -> Unit)? = null) {
        var runImmediately = false
        var startInitializing = false
        var generation = 0

        synchronized(lock) {
            when {
                ready -> runImmediately = true
                initializing -> {
                    // 초기화가 끝날 때 실행할 목록에 넣어 둔다.
                    action?.let { pending += it }
                }

                else -> {
                    // 실패한 뒤에는 initializing이 반드시 false로 돌아와 있으므로 다시 시도한다.
                    initializing = true
                    startInitializing = true
                    initGeneration++
                    generation = initGeneration
                    action?.let { pending += it }
                }
            }
        }

        if (runImmediately) {
            invokeSafely(action)
            return
        }
        if (startInitializing) {
            val attempt = generation
            tts = TextToSpeech(appContext) { status -> onInitialized(status, attempt) }
        }
    }

    /**
     * TTS 초기화 콜백. 성공·실패와 관계없이 initializing을 반드시 되돌리고,
     * 실제로 준비된(ready) 경우에만 대기 중이던 요청을 실행한다.
     */
    private fun onInitialized(status: Int, attempt: Int) {
        val actions: List<() -> Unit>
        var stale = false
        synchronized(lock) {
            // shutdown() 뒤에 도착한 옛 시도의 콜백은 상태를 건드리지 않는다.
            if (attempt != initGeneration) {
                stale = true
                actions = emptyList()
            } else {
                ready = status == TextToSpeech.SUCCESS
                initializing = false
                actions = if (ready) pending.toList() else emptyList()
                // 기기 상태 때문에 초기화가 실패하면 대기 요청은 버린다(엉뚱한 문장이 나중에 재생되지 않도록).
                pending.clear()
            }
        }
        if (stale) return

        val engine = synchronized(lock) { tts }
        if (engine == null) {
            // 초기화 도중 shutdown()이 불린 경우: 새 엔진이 없다면 준비 상태로 두지 않는다.
            synchronized(lock) { ready = false }
            return
        }

        if (!ready) {
            // 실패한 엔진은 정리한다. 다음 요청 때 새로 초기화를 시도한다.
            val dead = synchronized(lock) { tts.also { tts = null } }
            runCatching { dead?.shutdown() }
            _isSpeaking.value = false
            _speakingIndex.value = -1
            return
        }

        engine.setOnUtteranceProgressListener(listener)
        applyLanguage(voiceLocale)
        actions.forEach { invokeSafely(it) }
    }

    private fun invokeSafely(action: (() -> Unit)?) {
        if (action == null) return
        runCatching { action() }
    }

    fun setVoice(localeTag: String) {
        voiceLocale = localeTag
        if (ready) applyLanguage(localeTag)
    }

    fun speak(text: String, rate: Float, utteranceId: String = "single") {
        if (text.isBlank()) return
        ensureReady {
            tts?.stop()
            tts?.setSpeechRate(rate)
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        }
    }

    fun speakAll(sentences: List<String>, rate: Float, idPrefix: String = ID_PREFIX_SENTENCE) {
        val items = sentences.filter { it.isNotBlank() }
        if (items.isEmpty()) return
        ensureReady {
            tts?.stop()
            tts?.setSpeechRate(rate)
            items.forEachIndexed { index, sentence ->
                val mode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                tts?.speak(sentence, mode, null, "$idPrefix$index")
            }
        }
    }

    fun stop() {
        tts?.stop()
        _isSpeaking.value = false
        _speakingIndex.value = -1
    }

    fun shutdown() {
        val engine = synchronized(lock) {
            ready = false
            initializing = false
            initGeneration++
            pending.clear()
            tts.also { tts = null }
        }
        runCatching { engine?.stop() }
        runCatching { engine?.shutdown() }
        _isSpeaking.value = false
        _speakingIndex.value = -1
    }

    fun isReady(): Boolean = ready

    private fun applyLanguage(localeTag: String) {
        val engine = tts ?: return
        val locale = Locale.forLanguageTag(localeTag)
        val result = engine.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.US)
        }
    }

    private fun parseIndex(utteranceId: String?): Int {
        if (utteranceId == null || !utteranceId.startsWith(ID_PREFIX_SENTENCE)) return -1
        return utteranceId.removePrefix(ID_PREFIX_SENTENCE).toIntOrNull() ?: -1
    }

    companion object {
        const val LOCALE_US = "en-US"
        const val LOCALE_UK = "en-GB"
        const val ID_PREFIX_SENTENCE = "s"
        const val SAMPLE_SENTENCE =
            "The little rabbit hops across the green field and looks up at the bright blue sky."
    }
}
