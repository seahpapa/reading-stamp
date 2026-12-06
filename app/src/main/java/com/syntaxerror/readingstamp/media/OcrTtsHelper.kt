package com.syntaxerror.readingstamp.media

import android.content.Context
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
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
 * [sentences]는 문장별 재청취용으로 나눈 목록이다.
 */
data class ExtractedText(
    val sentences: List<String>,
    val rawText: String,
    val scannedPhotos: Int,
    val skippedBlocks: Int
) {
    val isEmpty: Boolean get() = sentences.isEmpty()
}

/**
 * ML Kit Text Recognition(라틴 문자)으로 사진에서 영어 본문을 자동 추출한다.
 *
 * 자르기(크롭) 없이 동작하며 다음 블록은 걸러 낸다.
 *  1. 한글이 포함된 블록  (단어장, 한국어 광고 등)
 *  2. 세로로 긴 텍스트(사진 출처 표기)
 *  3. 날짜·쪽수·레벨·출판사 같은 짧은 메타 블록
 *  4. 문장부호가 없고 너무 짧은 조각
 * 남은 블록은 위 → 아래, 왼쪽 → 오른쪽 순서로 이어 붙인다.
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
                .getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                .also { recognizerInstance = it }
        }

    suspend fun extract(files: List<File>): ExtractedText = withContext(Dispatchers.IO) {
        if (files.isEmpty()) {
            return@withContext ExtractedText(emptyList(), "", 0, 0)
        }
        val blocks = mutableListOf<String>()
        var skipped = 0
        var scanned = 0
        for (file in files) {
            if (!file.exists()) continue
            scanned++
            val result = runCatching { recognize(file) }.getOrNull() ?: continue
            val sorted = result.textBlocks
                .filter { it.text.isNotBlank() }
                .sortedWith(
                    compareBy(
                        { it.boundingBox?.top ?: Int.MAX_VALUE },
                        { it.boundingBox?.left ?: Int.MAX_VALUE }
                    )
                )
            for (block in sorted) {
                if (shouldKeep(block)) {
                    blocks += block.text.trim()
                } else {
                    skipped++
                }
            }
        }
        val raw = blocks.joinToString(separator = "\n\n")
        ExtractedText(
            sentences = splitSentences(raw),
            rawText = raw,
            scannedPhotos = scanned,
            skippedBlocks = skipped
        )
    }

    /** 추출된 본문을 문장 단위로 나눈다. */
    fun splitSentences(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        val pieces = raw
            .replace("\r", "")
            .split(SENTENCE_BOUNDARY)
            .flatMap { it.split('\n') }
            .map { it.replace(WHITESPACE, " ").trim() }
            .filter { it.length >= 8 && it.any(Char::isLetter) }
        return pieces
    }

    /** 실제로 생성된 엔진만 닫는다. 생성 전이면 아무 것도 하지 않는다. */
    fun close() {
        val target = synchronized(recognizerLock) {
            recognizerInstance.also { recognizerInstance = null }
        }
        if (target != null) runCatching { target.close() }
    }

    // -------------------------------------------------------------- internal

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

    private fun shouldKeep(block: Text.TextBlock): Boolean {
        val compact = block.text.trim().replace(WHITESPACE, " ")
        if (compact.length < 12) return false
        if (HANGUL.containsMatchIn(compact)) return false

        val letters = compact.count { it.isLetter() }
        if (letters < 5) return false
        val latinLetters = compact.count { it.isLetter() && it.code < 0x0250 }
        if (latinLetters.toFloat() / letters < 0.6f) return false

        val box = block.boundingBox
        if (box != null) {
            val width = box.width()
            val height = box.height()
            if (width <= 0 || height <= 0) return false
            // 세로로 긴 표기(책등, 사진 출처) 제외
            if (height > width * 1.6f) return false
            // 사진 속 작은 조각 제외
            if (width < 110 || height < 16) return false
        }

        if (META_PATTERN.containsMatchIn(compact)) return false

        val punctuation = compact.count { it == '.' || it == '?' || it == '!' }
        return when {
            compact.length >= 40 -> true
            punctuation >= 1 && compact.length >= 12 -> true
            else -> false
        }
    }

    private companion object {
        val HANGUL = Regex("[\\uAC00-\\uD7A3\\u3131-\\u318E]")
        val WHITESPACE = Regex("\\s+")
        val SENTENCE_BOUNDARY = Regex("(?<=[.!?])\\s+")
        val META_PATTERN = Regex(
            "^(LEVEL|PAGE|PAGES|VOL|NO\\.?|DATE|PHOTO|SOURCE|ISBN|WWW|HTTPS?|COPYRIGHT|©|ⓒ)\\b.*",
            RegexOption.IGNORE_CASE
        )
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

    /** 현재 읽고 있는 문장 인덱스(전체 듣기에서만 채워진다). */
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
