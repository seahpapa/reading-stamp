package com.syntaxerror.readingstamp.translate

import java.io.IOException
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 번역 데이터(한국어 번역 모델)가 기기에서 어떤 모습인지. */
sealed interface ModelState {
    /** 아직 확인하지 않았다. */
    data object Unknown : ModelState

    /** 기기에 있는지 보는 중. */
    data object Checking : ModelState

    /** 기기에 없다(받지 않았거나 지웠다). */
    data object Missing : ModelState

    /** 받는 중(약 40MB). 받기는 하나만 돈다. */
    data object Downloading : ModelState

    /** 쓸 수 있다. */
    data object Ready : ModelState

    /** 받지 못했다. [WordTranslator.ensureModel]을 다시 부르면 새로 받는다. */
    data class Failed(val reason: Failure) : ModelState

    /** 이 기기에서는 번역을 쓸 수 없다(네이티브 라이브러리가 없는 기기 등). 다시 해 봐도 같다. */
    data object Unavailable : ModelState
}

/** 번역 데이터를 받지 못한 까닭. 화면이 다른 안내를 보이게 나눈다. */
enum class Failure {
    /** 인터넷이 없거나 연결·인증서·시간 초과로 막힌 것으로 보인다(받는 도중 연결이 오래 끊기거나 받기가 너무 오래 걸려 기다리기를 그만둔 때도). */
    OFFLINE_OR_BLOCKED,

    /** 그 밖의 까닭. */
    OTHER
}

/** 번역 한 번의 결과. */
sealed interface Outcome {
    /** 번역했다([text]는 한국어). */
    data class Translated(val text: String) : Outcome

    /** 번역 데이터를 준비하는 중이라 아직 번역하지 못했다. 화면은 [WordTranslator.state]가 Ready가 될 때 다시 부른다. */
    data object Preparing : Outcome

    /** 번역하지 못했다. [message]는 화면에 보일 짧은 한국어, [retryable]이면 다시 해 볼 만하다. */
    data class Problem(val message: String, val retryable: Boolean) : Outcome
}

/**
 * 단어·문장을 기기 안에서 영어에서 한국어로 번역하고, 번역 데이터(한국어 모델)의 상태를 지킨다. 엔진은 [TranslationEngine] 하나이고
 * 판단은 모두 여기서 한다.
 *
 * - 상태([state]): [refresh]로 데이터가 있는지 보고, [ensureModel]로 없으면 받는다. 확인·받기·지우기는 한 번에 하나만 돈다.
 *   이미 도는 중에 또 부르면 새로 시작하지 않는다(받기가 둘 도는 일이 없다).
 * - 번역([translateWord]·[translateSentence]·[translateAll]): 같은 글은 메모리 캐시에서 바로 돌려주고, 아니면 엔진을 부른다.
 *   엔진은 [io]에서 한 번에 하나씩만 부른다(번역기가 하나라서). 데이터가 준비돼 있지 않으면 받기를 시작하고 [Outcome.Preparing]을
 *   돌려준다.
 * - 오류는 밖으로 새지 않고 [Outcome.Problem]이나 [ModelState]로 바뀐다(앱이 죽지 않는다). 코루틴 취소만 그대로 던져서, 부른 쪽이
 *   취소하면 멈춘다.
 *
 * 어느 스레드에서 불러도 된다. 일하는 줄기(확인·받기·지우기)는 [scope]에서 돈다.
 *
 * [isOnline]은 지금 인터넷에 연결돼 있는지 가볍게 알려 준다. ML Kit는 연결이 없을 때 실패하지 않고 연결될 때까지 기다릴 수 있다
 * (받기는 안드로이드의 다운로드 관리자가 쥐고, 연결이 끊기면 멈춘 채 있다가 돌아오면 저절로 이어 간다). 그래서 연결을 두 곳에서 본다.
 * - 받으러 나서기 전: 연결이 없으면 받기를 걸지 않고 바로 Failed(OFFLINE_OR_BLOCKED)로 해 화면이 다시 시도 안내를 보이게 한다.
 * - 받는 동안: [pollMs]마다 보아 연결이 [offlineGraceMs] 내내 없거나, 받기를 시작하고 [downloadTimeoutMs]가 지나도 끝나지 않으면
 *   기다리기를 그만두고 Failed(OFFLINE_OR_BLOCKED)로 한다. 앞의 것은 비행기 모드처럼 연결이 없어진 때를, 뒤의 것은 연결은 있는데
 *   인터넷이 막힌 때를 잡는다(연결이 '확인됨'인지까지는 따지지 않는다). 몇 초 끊겼다 돌아오는 것은 실패로 보지 않는다.
 *
 * 기다리기를 그만둬도 시스템의 받기는 살아 있다. 그래서 그만둔 뒤에 [ensureModel]을 다시 부르면 받기를 새로 거는데, 엔진은 이미 도는
 * 받기에 붙는다(이미 끝났으면 바로 끝난다). 그만둔 받기가 뒤늦게 끝났다고 알려 오면(늦은 성공) 도는 줄기가 없고 상태가
 * Failed·Missing일 때 Ready로 바꿔 열려 있는 창과 설정 줄이 저절로 따라오게 한다. 늦은 실패는 이미 받지 못한 것으로 정했으니 무시한다.
 *
 * 이미 있는 데이터로 번역하는 것은 연결과 상관없다. [isOnline]의 기본은 늘 연결됨이고, 알아보다 던지면 연결된 것으로 본다.
 */
class WordTranslator(
    private val engine: TranslationEngine,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val scope: CoroutineScope,
    private val isOnline: () -> Boolean = { true },
    private val pollMs: Long = DEFAULT_POLL_MS,
    private val offlineGraceMs: Long = DEFAULT_OFFLINE_GRACE_MS,
    private val downloadTimeoutMs: Long = DEFAULT_DOWNLOAD_TIMEOUT_MS
) {
    init {
        require(pollMs > 0) { "연결을 보는 간격은 0보다 커야 한다: $pollMs" }
        require(offlineGraceMs >= 0) { "끊김을 참는 시간은 음수일 수 없다: $offlineGraceMs" }
        require(downloadTimeoutMs > 0) { "받기를 기다리는 시간은 0보다 커야 한다: $downloadTimeoutMs" }
    }

    private val mutableState = MutableStateFlow<ModelState>(ModelState.Unknown)

    /** 번역 데이터의 지금 상태. 화면은 이것을 지켜보다가 Ready가 되면 번역을 다시 부른다. */
    val state: StateFlow<ModelState> = mutableState.asStateFlow()

    /** 상태를 바꾸는 줄기의 종류. 줄기는 한 번에 하나만 돈다. */
    private enum class Work { CHECK, DOWNLOAD, DELETE }

    /** 받기 하나를 기다린 끝. */
    private sealed interface DownloadEnd {
        /** 엔진이 알려 왔다. [error]가 null이면 받았다. */
        data class Reported(val error: Throwable?) : DownloadEnd

        /** 기다리기를 그만뒀다(연결이 오래 끊겼거나 시간이 다 됐다). 시스템의 받기는 그대로 살아 있다. */
        data object GaveUp : DownloadEnd
    }

    /** [working]·[downloadWanted]와 그에 맞물린 [mutableState] 쓰기를 지킨다. 짧게만 잡고 그 안에서 멈추지 않는다. */
    private val lock = Any()

    /** 지금 도는 줄기. 없으면 null. */
    private var working: Work? = null

    /** 확인·지우기가 도는 사이에 받아 달라는 부탁이 있었다: 끝나고 데이터가 없으면 이어서 받는다. */
    private var downloadWanted = false

    /** 엔진의 번역·지우기를 한 번에 하나씩 돌리는 자물쇠. 엔진은 번역기를 하나만 쥐고 있다. */
    private val engineLock = Mutex()

    /** 번역한 글(최근에 쓴 순서). 최대 [CACHE_LIMIT]개이고 넘으면 가장 오래 안 쓴 것부터 버린다. [cache] 자체를 잠가서 쓴다. */
    private val cache = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > CACHE_LIMIT
    }

    /**
     * 번역 데이터가 있는지 본다: Unknown·Failed → Checking → Ready 또는 Missing(이 기기에서 쓸 수 없으면 Unavailable).
     * 이미 알고 있거나 무언가 도는 중이면 아무것도 하지 않는다.
     */
    fun refresh() {
        val start = synchronized(lock) {
            val current = mutableState.value
            if (working == null && (current == ModelState.Unknown || current is ModelState.Failed)) {
                working = Work.CHECK
                mutableState.value = ModelState.Checking
                true
            } else {
                false
            }
        }
        if (start) scope.launch { runCheck() }
    }

    /**
     * 번역 데이터가 없으면 받기를 **하나만** 시작한다(Downloading). 이미 받는 중이거나 이미 있거나 이 기기에서 쓸 수 없으면 아무것도
     * 하지 않는다. 아직 모르면(Unknown) 먼저 보고, 있으면 받지 않는다. 확인·지우기가 도는 중이면 그것이 끝난 뒤 없을 때 이어서 받는다.
     * 끝나면 Ready, 실패하면 Failed([classify]로 까닭을 나눈다). Failed에서 다시 부르면 새로 받는다.
     * 받으러 나서기 전에 [isOnline]로 연결을 본다. 연결이 없으면 받기를 걸지 않고 바로 Failed(OFFLINE_OR_BLOCKED)로 하고, 연결이
     * 돌아온 뒤 다시 부르면 새로 받는다. 받는 중에는 연결이 끊겨도 바로 건드리지 않는다. [pollMs]마다 연결을 보아 [offlineGraceMs]
     * 내내 없거나 [downloadTimeoutMs]가 지나도 끝나지 않으면 그제야 기다리기를 그만두고 Failed(OFFLINE_OR_BLOCKED)로 한다
     * (그만둔 뒤에 다시 부르면 받기를 새로 걸고, 받기가 끝났다고 늦게 알려 오면 Ready로 바꾼다).
     */
    fun ensureModel() {
        val online = connected()
        val start: Work? = synchronized(lock) {
            when (working) {
                Work.DOWNLOAD -> null
                Work.CHECK, Work.DELETE -> {
                    downloadWanted = true
                    null
                }
                null -> when (mutableState.value) {
                    ModelState.Unknown -> {
                        working = Work.CHECK
                        downloadWanted = true
                        mutableState.value = ModelState.Checking
                        Work.CHECK
                    }
                    ModelState.Missing, is ModelState.Failed -> if (online) {
                        working = Work.DOWNLOAD
                        mutableState.value = ModelState.Downloading
                        Work.DOWNLOAD
                    } else {
                        mutableState.value = ModelState.Failed(Failure.OFFLINE_OR_BLOCKED)
                        null
                    }
                    ModelState.Ready, ModelState.Unavailable -> null
                    // 줄기 없이 이런 상태일 수는 없다.
                    ModelState.Checking, ModelState.Downloading -> null
                }
            }
        }
        when (start) {
            Work.CHECK -> scope.launch { runCheck() }
            Work.DOWNLOAD -> scope.launch { runDownload() }
            Work.DELETE, null -> Unit
        }
    }

    /**
     * 받은 번역 데이터를 지우고 Missing으로 돌아간다. 지우기 전에 번역기를 닫고(모델을 쥐고 있어서), 번역 중이면 끝나기를 기다린다.
     * 지우지 못하면 다시 확인해 있는 대로 돌아간다. 확인·받기·지우기가 도는 중이거나 이 기기에서 쓸 수 없으면 아무것도 하지 않는다.
     */
    fun deleteModel() {
        val start = synchronized(lock) {
            if (working == null && mutableState.value != ModelState.Unavailable) {
                working = Work.DELETE
                true
            } else {
                false
            }
        }
        if (start) scope.launch { runDelete() }
    }

    /**
     * 영어 단어 [word]를 한국어로 번역한다. [TranslationTexts.cleanWord]로 정리해서(대소문자는 둔다) 캐시를 찾고, 없으면 번역한다.
     * 대소문자·따옴표만 다른 단어는 같은 단어로 보고 캐시를 같이 쓴다(처음 번역한 모양이 남는다).
     * 데이터가 준비돼 있지 않으면 [ensureModel]을 부르고 [Outcome.Preparing]을 돌려준다.
     */
    suspend fun translateWord(word: String): Outcome {
        val clean = TranslationTexts.cleanWord(word)
        if (clean.isEmpty()) return NOTHING_TO_TRANSLATE_PROBLEM
        return translateCached(text = clean, key = WORD_KEY + clean.lowercase())
    }

    /**
     * 문장 하나 [sentence]를 번역한다. [TranslationTexts.MAX_SENTENCE_CHARS]자를 넘으면 [TranslationTexts.clip]으로 앞부분만 번역한다.
     * 나머지는 [translateWord]와 같다.
     */
    suspend fun translateSentence(sentence: String): Outcome {
        val text = TranslationTexts.clip(sentence)
        if (text.isEmpty()) return NOTHING_TO_TRANSLATE_PROBLEM
        return translateCached(text = text, key = SENTENCE_KEY + text)
    }

    /**
     * [sentences]를 문장마다 차례로 번역해 [onEach]로 알린다([index]는 목록 안의 자리). 한 문장이 실패해도 다음으로 간다.
     * 부른 코루틴이 취소되면 다음 문장부터 멈추고 취소를 던진다. [onEach]에서 난 예외는 막지 않는다(부른 쪽의 잘못이라서).
     */
    suspend fun translateAll(sentences: List<String>, onEach: (index: Int, outcome: Outcome) -> Unit) {
        for ((index, sentence) in sentences.withIndex()) {
            currentCoroutineContext().ensureActive()
            onEach(index, translateSentence(sentence))
        }
    }

    // ---- 번역 ----

    /** 캐시를 찾고, 없고 준비가 됐으면 엔진으로 번역해 캐시에 남긴다. 실패는 캐시에 남기지 않는다. */
    private suspend fun translateCached(text: String, key: String): Outcome {
        cached(key)?.let { return Outcome.Translated(it) }
        notReady()?.let { return it }
        return engineLock.withLock {
            // 자물쇠를 기다리는 사이에 같은 글이 번역됐거나 데이터가 지워졌을 수 있다.
            cached(key)?.let { return@withLock Outcome.Translated(it) }
            notReady()?.let { return@withLock it }
            translateNow(text, key)
        }
    }

    /** 번역할 수 있는 상태가 아니면 그 답이다. 받기를 시작해야 하면 시작한다. */
    private fun notReady(): Outcome? = when (mutableState.value) {
        ModelState.Ready -> null
        ModelState.Unavailable -> UNAVAILABLE_PROBLEM
        else -> {
            ensureModel()
            Outcome.Preparing
        }
    }

    private suspend fun translateNow(text: String, key: String): Outcome {
        val result = call { engine.translate(text) }
        val error = result.exceptionOrNull()
        if (error != null) {
            if (!isUnavailable(error)) return TRANSLATE_FAILED_PROBLEM
            mutableState.compareAndSet(ModelState.Ready, ModelState.Unavailable)
            return UNAVAILABLE_PROBLEM
        }
        val korean = result.getOrThrow()
        if (korean.isBlank()) return TRANSLATE_FAILED_PROBLEM
        synchronized(cache) { cache[key] = korean }
        return Outcome.Translated(korean)
    }

    private fun cached(key: String): String? = synchronized(cache) { cache[key] }

    // ---- 확인·받기·지우기 줄기 ----

    /** 데이터가 있는지 보고, 없는데 받아 달라는 부탁이 있었으면 이어서 받는다. */
    private suspend fun runCheck() {
        if (settle(probe())) runDownload()
    }

    /**
     * 엔진에 받기를 걸고, 끝났다고 알려 올 때까지 기다리며 연결과 시간을 지켜본 뒤 상태를 정한다([awaitDownload]).
     * 기다리기를 그만두면(연결이 오래 끊김, 시간 초과) 그 자리에서 Failed(OFFLINE_OR_BLOCKED)로 하고 줄기를 끝낸다. 받기 자체는
     * 멈추지 않으며 그 알림은 뒤늦게 올 수 있다([lateDownloadEnd]).
     */
    private suspend fun runDownload() {
        val end = CompletableDeferred<DownloadEnd>()
        val reported = AtomicBoolean(false)

        // 엔진의 알림이든 걸다가 바로 던진 오류든 첫 하나만 받는다. 기다리기를 그만둔 뒤에 오는 첫 알림은 늦은 알림이다.
        fun report(error: Throwable?) {
            if (reported.compareAndSet(false, true) && !end.complete(DownloadEnd.Reported(error))) lateDownloadEnd(error)
        }

        val thrown = guarded { withContext(io) { engine.downloadModel(::report) } }.exceptionOrNull()
        if (thrown != null) report(thrown)

        when (val finished = awaitDownload(end)) {
            DownloadEnd.GaveUp -> Unit // 그만두면서 이미 Failed로 했다
            is DownloadEnd.Reported -> {
                val error = finished.error
                settle(
                    when {
                        error == null -> ModelState.Ready
                        isUnavailable(error) -> ModelState.Unavailable
                        else -> ModelState.Failed(classify(error))
                    }
                )
            }
        }
    }

    /**
     * 엔진이 받기를 알릴 때까지 기다린다. 연결은 처음에 한 번 보고 그 뒤로 [pollMs]마다 본다. 연결이 안 보인 때부터 [offlineGraceMs]가
     * 지나도록 계속 안 보이거나(그 사이 한 번이라도 보이면 다시 센다), 기다린 지 [downloadTimeoutMs]가 되면 기다리기를 그만두고
     * [DownloadEnd.GaveUp]을 돌려준다([giveUp]이 상태도 Failed로 바꾼다). 시간은 기다린 시간을 더해서 센다(가상 시간 시험에서도 같다).
     * 그만두는 것과 엔진의 알림이 겹치면 먼저 닿은 쪽이 이기고, 알림이 이기면 그 결과를 돌려준다.
     */
    private suspend fun awaitDownload(end: CompletableDeferred<DownloadEnd>): DownloadEnd {
        var elapsed = 0L
        var offlineSince: Long? = null
        while (true) {
            if (connected()) offlineSince = null else if (offlineSince == null) offlineSince = elapsed
            val since = offlineSince
            val offlineTooLong = since != null && elapsed - since >= offlineGraceMs
            if (offlineTooLong || elapsed >= downloadTimeoutMs) {
                return if (giveUp(end)) DownloadEnd.GaveUp else end.await()
            }
            val step = minOf(pollMs, downloadTimeoutMs - elapsed)
            withTimeoutOrNull(step) { end.await() }?.let { return it }
            elapsed += step
        }
    }

    /**
     * 기다리기를 그만두고 Failed(OFFLINE_OR_BLOCKED)로 끝낸다. 엔진의 알림이 먼저 닿았으면 아무것도 하지 않고 false를 돌려준다.
     * 알림과 겨루는 일과 상태를 바꾸는 일을 [lock] 안에서 한 번에 해서, 알림이 그 사이에 끼어 사라지지 않는다(뒤에 오는 알림은
     * [lateDownloadEnd]가 바뀐 상태를 보고 받는다).
     */
    private fun giveUp(end: CompletableDeferred<DownloadEnd>): Boolean = synchronized(lock) {
        if (!end.complete(DownloadEnd.GaveUp)) return@synchronized false
        downloadWanted = false
        working = null
        mutableState.value = ModelState.Failed(Failure.OFFLINE_OR_BLOCKED)
        true
    }

    /**
     * 기다리기를 그만둔 받기가 뒤늦게 끝났다고 알려 왔다. 받았다는 알림만 받아들여서, 도는 줄기가 없고 상태가 Failed나 Missing이면
     * Ready로 바꾼다(열려 있는 창과 설정 줄이 저절로 따라온다). 실패 알림은 이미 받지 못한 것으로 정했으니 무시한다. 다른 줄기(확인,
     * 지우기, 다시 건 받기)가 도는 중이면 그 줄기가 상태를 정하게 둔다. 엔진의 알림이 오는 스레드에서 불리고 [lock] 안에서 짧게만 일한다.
     */
    private fun lateDownloadEnd(error: Throwable?) {
        if (error != null) return
        synchronized(lock) {
            val current = mutableState.value
            if (working == null && (current == ModelState.Missing || current is ModelState.Failed)) {
                mutableState.value = ModelState.Ready
            }
        }
    }

    private suspend fun runDelete() {
        val next = engineLock.withLock {
            call { engine.close() }
            val error = awaitDone { engine.deleteModel(it) }
            if (error == null) ModelState.Missing else probe()
        }
        if (settle(next)) runDownload()
    }

    /** 엔진에 데이터가 있는지 묻는다: Ready, Missing, 이 기기에서 쓸 수 없으면 Unavailable. 묻지 못하면 없는 것으로 본다(받아 보면 안다). */
    private suspend fun probe(): ModelState {
        val result = call { engine.isModelReady() }
        val error = result.exceptionOrNull()
        return when {
            error != null -> if (isUnavailable(error)) ModelState.Unavailable else ModelState.Missing
            result.getOrThrow() -> ModelState.Ready
            else -> ModelState.Missing
        }
    }

    /**
     * 줄기를 [next]로 끝낸다. 데이터가 없다고 나왔는데 받아 달라는 부탁이 있었으면 끝내지 않고 받기로 이어 가며 true를 돌려준다
     * (그 사이에 다른 줄기가 끼어들지 못하게 한 번에 바꾼다). 그때 연결이 없으면 받지 않고 Failed(OFFLINE_OR_BLOCKED)로 끝낸다.
     */
    private fun settle(next: ModelState): Boolean {
        // 받으러 나설 수 있는 때(없다고 나왔을 때)만 연결을 본다. 자물쇠 밖에서 본다.
        val online = next != ModelState.Missing || connected()
        return synchronized(lock) {
            if (next == ModelState.Missing && downloadWanted) {
                downloadWanted = false
                if (online) {
                    working = Work.DOWNLOAD
                    mutableState.value = ModelState.Downloading
                    true
                } else {
                    working = null
                    mutableState.value = ModelState.Failed(Failure.OFFLINE_OR_BLOCKED)
                    false
                }
            } else {
                downloadWanted = false
                working = null
                mutableState.value = next
                false
            }
        }
    }

    /** 지금 인터넷에 연결돼 있는지. 알아보다 던지면 연결된 것으로 본다(알아보지 못했다고 받기를 막지는 않는다). */
    private fun connected(): Boolean = try {
        isOnline()
    } catch (e: Exception) {
        true
    }

    // ---- 엔진 부르기 ----

    /** 막는 엔진 호출 하나를 [io]에서 돌려 결과로 돌려준다. */
    private suspend fun <T> call(block: () -> T): Result<T> = guarded { withContext(io) { block() } }

    /**
     * 끝나면 [start]에 준 `done`으로 알리는 엔진 호출(지우기) 하나를 [io]에서 걸고 끝날 때까지 기다린다.
     * 알린 오류를 돌려주고(성공이면 null), 걸다가 바로 던진 오류도 같은 오류로 본다. 받기는 연결과 시간을 지켜보며
     * 기다리기를 그만둘 수 있어서 [runDownload]가 따로 기다린다.
     */
    private suspend fun awaitDone(start: (done: (Throwable?) -> Unit) -> Unit): Throwable? =
        guarded {
            withContext(io) {
                suspendCancellableCoroutine<Throwable?> { continuation ->
                    val answered = AtomicBoolean(false)
                    start { error -> if (answered.compareAndSet(false, true)) continuation.resume(error) }
                }
            }
        }.fold(onSuccess = { it }, onFailure = { it })

    /**
     * [block]의 예외를 값으로 바꾼다(밖으로 새면 앱이 죽는다). 이 코루틴이 취소된 것만 그대로 던진다. 엔진이 던진 취소(받기·번역
     * 작업이 취소됨)는 이 코루틴이 살아 있으니 실패로 본다. Error 가운데 LinkageError(네이티브·클래스를 읽지 못함)만 받는다.
     */
    private suspend fun <T> guarded(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(e)
        } catch (e: LinkageError) {
            Result.failure(e)
        }

    /** 이 기기에서 번역을 쓸 수 없다는 오류인지(원인 속에 있어도). */
    private fun isUnavailable(error: Throwable): Boolean =
        causes(error).any { it is TranslationUnavailableException || it is LinkageError }

    companion object {
        /** 메모리 캐시에 두는 번역의 최대 개수. */
        const val CACHE_LIMIT = 300

        /** 받는 동안 연결을 보는 간격(밀리초). */
        const val DEFAULT_POLL_MS = 2_000L

        /** 받는 동안 연결이 이만큼 계속 없으면 기다리기를 그만둔다(밀리초). */
        const val DEFAULT_OFFLINE_GRACE_MS = 8_000L

        /** 받기를 시작하고 이만큼 지나도 끝나지 않으면 기다리기를 그만둔다(밀리초, 4분). */
        const val DEFAULT_DOWNLOAD_TIMEOUT_MS = 240_000L

        /** 원인을 따라 내려가는 깊이의 한도(원인이 서로를 가리켜도 끝나게). */
        private const val MAX_CAUSE_DEPTH = 8

        private const val WORD_KEY = "w:"
        private const val SENTENCE_KEY = "s:"

        private val TRANSLATE_FAILED_PROBLEM = Outcome.Problem(TranslationTexts.TRANSLATE_FAILED, retryable = true)
        private val UNAVAILABLE_PROBLEM = Outcome.Problem(TranslationTexts.UNAVAILABLE, retryable = false)
        private val NOTHING_TO_TRANSLATE_PROBLEM = Outcome.Problem(TranslationTexts.NOTHING_TO_TRANSLATE, retryable = false)

        /** 연결·인증서·시간 초과를 말하는 오류 글(소문자). 형이 아니라 글로만 오는 오류를 알아본다. */
        private val OFFLINE_WORDS = listOf("network", "timeout", "timed out")

        /**
         * 받기 실패를 나눈다(순수 함수). 연결·인증서·시간 초과로 보이면 [Failure.OFFLINE_OR_BLOCKED], 그 밖은 [Failure.OTHER].
         * 오류와 그 원인 가운데 하나라도 [IOException](UnknownHostException·SSLException·SocketTimeoutException·ConnectException이
         * 모두 여기 든다)이나 [TimeoutException]이거나, 글에 network·timeout이 들어 있으면 앞의 것이다.
         */
        fun classify(error: Throwable): Failure =
            if (causes(error).any { it.looksOffline() }) Failure.OFFLINE_OR_BLOCKED else Failure.OTHER

        private fun Throwable.looksOffline(): Boolean {
            if (this is IOException || this is TimeoutException) return true
            val text = message?.lowercase() ?: return false
            return OFFLINE_WORDS.any { it in text }
        }

        /** [error]와 그 원인들(깊이 한도까지). */
        private fun causes(error: Throwable): Sequence<Throwable> =
            generateSequence(error) { it.cause }.take(MAX_CAUSE_DEPTH)
    }
}
