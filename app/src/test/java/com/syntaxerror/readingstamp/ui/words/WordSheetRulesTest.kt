package com.syntaxerror.readingstamp.ui.words

import com.syntaxerror.readingstamp.translate.Failure
import com.syntaxerror.readingstamp.translate.ModelState
import com.syntaxerror.readingstamp.translate.Outcome
import com.syntaxerror.readingstamp.translate.TranslationEngine
import com.syntaxerror.readingstamp.translate.TranslationTexts
import com.syntaxerror.readingstamp.translate.TranslationUnavailableException
import com.syntaxerror.readingstamp.translate.WordTranslator
import java.io.IOException
import java.util.Collections
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 단어 창의 뜻 줄 규칙([WordSheetRules.meaningLine])과, 번역 데이터를 기다렸다가 다시 묻는 차례
 * ([WordSheetRules.translateWhenReady], [WordSheetRules.translateAllWhenReady]) 시험.
 * 뒤의 것은 진짜 [WordTranslator]에 가짜 엔진을 달아 본다(ML Kit는 기기에서만 돈다). 일하는 줄기와 엔진 호출은 시험 시계
 * 위에서 돌고, 줄기를 앞으로 보내려면 `runCurrent()`를 부른다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WordSheetRulesTest {

    private val engine = StubEngine()

    // ---- 뜻 줄 규칙 ----

    private val everyState: List<ModelState> = listOf(
        ModelState.Unknown,
        ModelState.Checking,
        ModelState.Missing,
        ModelState.Downloading,
        ModelState.Ready,
        ModelState.Failed(Failure.OFFLINE_OR_BLOCKED),
        ModelState.Failed(Failure.OTHER),
        ModelState.Unavailable
    )

    @Test
    fun `번역한 글은 어떤 상태여도 글로 보인다`() {
        for (state in everyState) {
            assertEquals(MeaningLine.Text("펭귄"), WordSheetRules.meaningLine(Outcome.Translated("펭귄"), state))
        }
    }

    @Test
    fun `아직 답이 없으면 진행 표시만 보인다`() {
        for (state in everyState) {
            assertEquals(MeaningLine.Loading(null), WordSheetRules.meaningLine(null, state))
        }
    }

    @Test
    fun `준비 중인데 데이터를 받는 중이면 받는다는 안내와 함께 진행 표시를 보인다`() {
        assertEquals(
            MeaningLine.Loading("한국어 번역 데이터를 받고 있어요 (약 40MB, 한 번만)"),
            WordSheetRules.meaningLine(Outcome.Preparing, ModelState.Downloading)
        )
    }

    @Test
    fun `준비 중인데 연결이 없거나 막혀 받지 못했으면 연결 안내와 다시 시도를 보인다`() {
        assertEquals(
            MeaningLine.Notice("인터넷에 연결되면 번역 데이터를 한 번 받아요", canRetry = true),
            WordSheetRules.meaningLine(Outcome.Preparing, ModelState.Failed(Failure.OFFLINE_OR_BLOCKED))
        )
    }

    @Test
    fun `준비 중인데 그 밖의 까닭으로 받지 못했으면 받지 못했다는 안내와 다시 시도를 보인다`() {
        assertEquals(
            MeaningLine.Notice("번역 데이터를 받지 못했어요", canRetry = true),
            WordSheetRules.meaningLine(Outcome.Preparing, ModelState.Failed(Failure.OTHER))
        )
    }

    @Test
    fun `준비 중인데 이 기기에서 쓸 수 없으면 안내만 보이고 다시 시도는 없다`() {
        assertEquals(
            MeaningLine.Notice("이 기기에서는 번역을 쓸 수 없어요", canRetry = false),
            WordSheetRules.meaningLine(Outcome.Preparing, ModelState.Unavailable)
        )
    }

    @Test
    fun `준비 중이고 알릴 것이 없는 상태면 진행 표시만 보인다`() {
        for (state in listOf(ModelState.Missing, ModelState.Checking, ModelState.Unknown, ModelState.Ready)) {
            assertEquals(MeaningLine.Loading(null), WordSheetRules.meaningLine(Outcome.Preparing, state))
        }
    }

    @Test
    fun `번역하지 못했다는 답은 안내로 보이고 다시 해 볼 만한지는 답이 정한다`() {
        for (state in everyState) {
            assertEquals(
                MeaningLine.Notice("번역하지 못했어요", canRetry = true),
                WordSheetRules.meaningLine(Outcome.Problem("번역하지 못했어요", retryable = true), state)
            )
            assertEquals(
                MeaningLine.Notice("번역하지 못했어요", canRetry = false),
                WordSheetRules.meaningLine(Outcome.Problem("번역하지 못했어요", retryable = false), state)
            )
        }
    }

    // ---- 준비되면 다시 묻기: 단어·문장 하나 ----

    @Test
    fun `준비돼 있으면 한 번 묻고 끝난다`() = runTest {
        val translator = readyTranslator()
        val answers = mutableListOf<Outcome>()

        val job = askWord(translator, answers)
        runCurrent()

        assertEquals(listOf<Outcome>(Outcome.Translated("펭귄")), answers)
        assertTrue(job.isCompleted)
        assertEquals(listOf("penguin"), engine.translateCalls)
    }

    @Test
    fun `데이터를 받는 동안은 기다렸다가 준비되면 한 번 더 묻는다`() = runTest {
        val translator = missingTranslator()
        val answers = mutableListOf<Outcome>()

        val job = askWord(translator, answers)
        runCurrent()

        // 첫 답은 준비 중이다. 받기가 시작됐고, 아직 번역하지 않았다.
        assertEquals(listOf<Outcome>(Outcome.Preparing), answers)
        assertEquals(ModelState.Downloading, translator.state.value)
        assertTrue(job.isActive)
        assertEquals(emptyList<String>(), engine.translateCalls)

        engine.finishDownload()
        runCurrent()

        assertEquals(listOf(Outcome.Preparing, Outcome.Translated("펭귄")), answers)
        assertTrue(job.isCompleted)
        assertEquals(1, engine.downloadCount)
        assertEquals(listOf("penguin"), engine.translateCalls)
    }

    @Test
    fun `받기에 실패해도 저절로 다시 묻거나 다시 받지 않는다`() = runTest {
        val translator = missingTranslator()
        val answers = mutableListOf<Outcome>()
        val job = askWord(translator, answers)
        runCurrent()

        engine.finishDownload(IOException("연결 없음"))
        runCurrent()

        // 실패는 그대로 남는다: 다시 묻지 않았고(받기도 한 번뿐), 안내와 다시 시도가 보인다.
        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
        assertEquals(listOf<Outcome>(Outcome.Preparing), answers)
        assertEquals(1, engine.downloadCount)
        assertEquals(
            MeaningLine.Notice("인터넷에 연결되면 번역 데이터를 한 번 받아요", canRetry = true),
            WordSheetRules.meaningLine(answers.last(), translator.state.value)
        )
        // 아직 기다리고 있다(누가 다시 받아 준비되면 이어 간다).
        assertTrue(job.isActive)
    }

    @Test
    fun `다시 시도를 누르면 새로 묻고 다시 받아서 준비되면 번역한다`() = runTest {
        val translator = missingTranslator()
        val answers = mutableListOf<Outcome>()
        val first = askWord(translator, answers)
        runCurrent()
        engine.finishDownload(IOException("연결 없음"))
        runCurrent()

        // [다시 시도]: 창의 효과가 새로 시작된다(옛 기다림은 취소되고, 새로 묻는다).
        first.cancel()
        answers.clear()
        val retry = askWord(translator, answers)
        runCurrent()

        assertEquals(listOf<Outcome>(Outcome.Preparing), answers)
        assertEquals(ModelState.Downloading, translator.state.value)
        assertEquals(2, engine.downloadCount)

        engine.finishDownload()
        runCurrent()

        assertEquals(listOf(Outcome.Preparing, Outcome.Translated("펭귄")), answers)
        assertTrue(retry.isCompleted)
    }

    @Test
    fun `다른 줄이 다시 받기를 걸어 준비되면 기다리던 줄도 이어서 번역한다`() = runTest {
        val translator = missingTranslator()
        val answers = mutableListOf<Outcome>()
        val job = askWord(translator, answers)
        runCurrent()
        engine.finishDownload(IOException("연결 없음"))
        runCurrent()
        assertEquals(listOf<Outcome>(Outcome.Preparing), answers)

        // 같은 창의 다른 줄(문장 번역 등)이나 설정이 다시 받기를 걸었다.
        translator.ensureModel()
        runCurrent()
        engine.finishDownload()
        runCurrent()

        assertEquals(listOf(Outcome.Preparing, Outcome.Translated("펭귄")), answers)
        assertTrue(job.isCompleted)
    }

    @Test
    fun `연결이 없으면 받지 않고 바로 안내가 보이며 다시 묻지 않는다`() = runTest {
        val translator = missingTranslator(isOnline = { false })
        val answers = mutableListOf<Outcome>()

        val job = askWord(translator, answers)
        runCurrent()

        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
        assertEquals(listOf<Outcome>(Outcome.Preparing), answers)
        assertEquals(0, engine.downloadCount)
        assertEquals(
            MeaningLine.Notice("인터넷에 연결되면 번역 데이터를 한 번 받아요", canRetry = true),
            WordSheetRules.meaningLine(answers.last(), translator.state.value)
        )
        assertTrue(job.isActive)
    }

    @Test
    fun `받는 중에 이 기기에서 쓸 수 없다고 나오면 다시 묻지 않고 안내만 남는다`() = runTest {
        val translator = missingTranslator()
        val answers = mutableListOf<Outcome>()
        val job = askWord(translator, answers)
        runCurrent()

        engine.finishDownload(TranslationUnavailableException("native 없음"))
        runCurrent()

        assertEquals(ModelState.Unavailable, translator.state.value)
        assertEquals(listOf<Outcome>(Outcome.Preparing), answers)
        assertEquals(
            MeaningLine.Notice("이 기기에서는 번역을 쓸 수 없어요", canRetry = false),
            WordSheetRules.meaningLine(answers.last(), translator.state.value)
        )
        assertTrue(job.isActive)
    }

    @Test
    fun `이미 쓸 수 없는 기기면 답을 한 번 받고 끝난다`() = runTest {
        engine.readyError = TranslationUnavailableException("native 없음")
        val translator = newTranslator()
        translator.refresh()
        runCurrent()
        assertEquals(ModelState.Unavailable, translator.state.value)
        val answers = mutableListOf<Outcome>()

        val job = askWord(translator, answers)
        runCurrent()

        assertEquals(listOf<Outcome>(Outcome.Problem(TranslationTexts.UNAVAILABLE, retryable = false)), answers)
        assertTrue(job.isCompleted)
    }

    @Test
    fun `번역하다 난 오류는 그대로 보이고 저절로 다시 묻지 않는다`() = runTest {
        val translator = readyTranslator()
        engine.translation = { throw IllegalStateException("boom") }
        val answers = mutableListOf<Outcome>()

        val job = askWord(translator, answers)
        runCurrent()

        assertEquals(listOf<Outcome>(Outcome.Problem(TranslationTexts.TRANSLATE_FAILED, retryable = true)), answers)
        assertTrue(job.isCompleted)
        assertEquals(1, engine.translateCalls.size)
        assertEquals(
            MeaningLine.Notice("번역하지 못했어요", canRetry = true),
            WordSheetRules.meaningLine(answers.last(), translator.state.value)
        )
    }

    @Test
    fun `기다리는 동안 창을 닫으면 멈추고 받기는 계속된다`() = runTest {
        val translator = missingTranslator()
        val answers = mutableListOf<Outcome>()
        val job = askWord(translator, answers)
        runCurrent()
        assertTrue(job.isActive)

        job.cancel()
        runCurrent()
        engine.finishDownload()
        runCurrent()

        // 창이 닫혀도 받기는 끝까지 간다. 닫힌 창은 더 묻지 않는다.
        assertEquals(ModelState.Ready, translator.state.value)
        assertEquals(listOf<Outcome>(Outcome.Preparing), answers)
        assertEquals(emptyList<String>(), engine.translateCalls)
    }

    @Test
    fun `문장도 같은 차례로 묻는다`() = runTest {
        val translator = missingTranslator()
        val answers = mutableListOf<Outcome>()
        val job = askWhenReady(translator, answers) { translator.translateSentence("I like cats.") }
        runCurrent()
        assertEquals(listOf<Outcome>(Outcome.Preparing), answers)

        engine.finishDownload()
        runCurrent()

        assertEquals(listOf(Outcome.Preparing, Outcome.Translated("번역:I like cats.")), answers)
        assertTrue(job.isCompleted)
    }

    // ---- 준비되면 다시 묻기: 전체 번역 ----

    @Test
    fun `전체 번역은 준비돼 있으면 문장마다 차례로 알린다`() = runTest {
        val translator = readyTranslator()
        val events = mutableListOf<Pair<String, Outcome>>()

        val job = askAll(translator, listOf("I like cats.", "Dogs bark."), events)
        runCurrent()

        assertEquals(
            listOf(
                "I like cats." to Outcome.Translated("번역:I like cats."),
                "Dogs bark." to Outcome.Translated("번역:Dogs bark.")
            ),
            events
        )
        assertTrue(job.isCompleted)
    }

    @Test
    fun `전체 번역은 데이터를 받는 동안 기다렸다가 준비되면 못 한 문장을 번역한다`() = runTest {
        val translator = missingTranslator()
        val events = mutableListOf<Pair<String, Outcome>>()
        val job = askAll(translator, listOf("I like cats.", "Dogs bark."), events)
        runCurrent()

        // 첫 차례는 모두 준비 중이고, 받기는 하나만 걸렸다.
        assertEquals(
            listOf("I like cats." to Outcome.Preparing, "Dogs bark." to Outcome.Preparing),
            events
        )
        assertEquals(1, engine.downloadCount)
        assertTrue(job.isActive)

        engine.finishDownload()
        runCurrent()

        assertEquals(
            listOf(
                "I like cats." to Outcome.Preparing,
                "Dogs bark." to Outcome.Preparing,
                "I like cats." to Outcome.Translated("번역:I like cats."),
                "Dogs bark." to Outcome.Translated("번역:Dogs bark.")
            ),
            events
        )
        assertTrue(job.isCompleted)
        assertEquals(1, engine.downloadCount)
    }

    @Test
    fun `전체 번역은 이미 번역한 문장은 다시 하지 않고 못 한 문장만 다시 번역한다`() = runTest {
        val translator = readyTranslator()
        // 한 문장을 미리 번역해 캐시에 둔 뒤 번역 데이터를 지운다(캐시는 지워도 남는다).
        assertEquals(Outcome.Translated("번역:I like cats."), translator.translateSentence("I like cats."))
        translator.deleteModel()
        runCurrent()
        assertEquals(ModelState.Missing, translator.state.value)
        engine.translateCalls.clear()
        val events = mutableListOf<Pair<String, Outcome>>()

        val job = askAll(translator, listOf("I like cats.", "Dogs bark."), events)
        runCurrent()

        // 캐시에 있는 문장은 바로 번역돼 나오고, 없는 문장은 데이터를 받는 동안 기다린다.
        assertEquals(
            listOf("I like cats." to Outcome.Translated("번역:I like cats."), "Dogs bark." to Outcome.Preparing),
            events
        )

        engine.finishDownload()
        runCurrent()

        // 기다리던 문장만 다시 번역한다(앞서 번역한 문장은 다시 알리지도, 엔진에 보내지도 않는다).
        assertEquals(3, events.size)
        assertEquals("Dogs bark." to Outcome.Translated("번역:Dogs bark."), events.last())
        assertEquals(listOf("Dogs bark."), engine.translateCalls)
        assertTrue(job.isCompleted)
    }

    @Test
    fun `전체 번역은 받기에 실패해도 저절로 다시 묻지 않고 다시 받아 준비되면 이어 간다`() = runTest {
        val translator = missingTranslator()
        val events = mutableListOf<Pair<String, Outcome>>()
        val job = askAll(translator, listOf("I like cats.", "Dogs bark."), events)
        runCurrent()

        engine.finishDownload(IOException("연결 없음"))
        runCurrent()

        assertEquals(2, events.size)
        assertEquals(1, engine.downloadCount)
        assertTrue(job.isActive)

        translator.ensureModel()
        runCurrent()
        engine.finishDownload()
        runCurrent()

        assertEquals(4, events.size)
        assertEquals(Outcome.Translated("번역:I like cats."), events[2].second)
        assertEquals(Outcome.Translated("번역:Dogs bark."), events[3].second)
        assertTrue(job.isCompleted)
    }

    @Test
    fun `전체 번역은 한 문장이 실패해도 다음 문장으로 가고 실패는 기다리지 않는다`() = runTest {
        val translator = readyTranslator()
        engine.translation = { text -> if (text.startsWith("Bad")) throw IllegalStateException("boom") else "번역:$text" }
        val events = mutableListOf<Pair<String, Outcome>>()

        val job = askAll(translator, listOf("Good one.", "Bad one.", "Good two."), events)
        runCurrent()

        assertEquals(
            listOf(
                "Good one." to Outcome.Translated("번역:Good one."),
                "Bad one." to Outcome.Problem(TranslationTexts.TRANSLATE_FAILED, retryable = true),
                "Good two." to Outcome.Translated("번역:Good two.")
            ),
            events
        )
        assertTrue(job.isCompleted)
    }

    @Test
    fun `전체 번역은 기다리는 동안 창을 닫으면 멈춘다`() = runTest {
        val translator = missingTranslator()
        val events = mutableListOf<Pair<String, Outcome>>()
        val job = askAll(translator, listOf("I like cats."), events)
        runCurrent()
        assertEquals(1, events.size)

        job.cancel()
        runCurrent()
        engine.finishDownload()
        runCurrent()

        assertEquals(1, events.size)
        assertFalse(job.isActive)
        assertEquals(emptyList<String>(), engine.translateCalls)
    }

    // ---- 도우미 ----

    private fun TestScope.newTranslator(isOnline: () -> Boolean = { true }): WordTranslator =
        WordTranslator(engine, io = StandardTestDispatcher(testScheduler), scope = backgroundScope, isOnline = isOnline)

    /** 데이터가 있는 기기에서 확인을 마쳐 Ready인 번역기. */
    private fun TestScope.readyTranslator(): WordTranslator {
        engine.modelReady = true
        val translator = newTranslator()
        translator.refresh()
        runCurrent()
        assertEquals(ModelState.Ready, translator.state.value)
        return translator
    }

    /** 데이터가 없는 기기에서 확인을 마쳐 Missing인 번역기. */
    private fun TestScope.missingTranslator(isOnline: () -> Boolean = { true }): WordTranslator {
        val translator = newTranslator(isOnline)
        translator.refresh()
        runCurrent()
        assertEquals(ModelState.Missing, translator.state.value)
        return translator
    }

    /** 단어 창이 하는 대로 "penguin"을 묻는다. 답은 오는 대로 [answers]에 쌓인다. 시험이 끝나면 저절로 정리된다. */
    private fun TestScope.askWord(translator: WordTranslator, answers: MutableList<Outcome>): Job =
        askWhenReady(translator, answers) { translator.translateWord("penguin") }

    /** 단어 창이 하는 대로 [ask]를 묻는다. 답은 오는 대로 [answers]에 쌓이고, 너무 여러 번 오면(제자리 돌기) 실패한다. */
    private fun TestScope.askWhenReady(
        translator: WordTranslator,
        answers: MutableList<Outcome>,
        ask: suspend () -> Outcome
    ): Job = backgroundScope.launch {
        WordSheetRules.translateWhenReady(translator, ask) { answer ->
            answers += answer
            check(answers.size <= MAX_CALLBACKS) { "답이 ${answers.size}번 왔다: 제자리에서 돌며 계속 다시 묻는다" }
        }
    }

    /** 원어민 듣기 시트가 하는 대로 [sentences]를 전체 번역한다. 너무 여러 번 알리면(제자리 돌기) 실패한다. */
    private fun TestScope.askAll(
        translator: WordTranslator,
        sentences: List<String>,
        events: MutableList<Pair<String, Outcome>>
    ): Job = backgroundScope.launch {
        WordSheetRules.translateAllWhenReady(translator, sentences) { sentence, outcome ->
            events += sentence to outcome
            check(events.size <= MAX_CALLBACKS) { "${events.size}번 알렸다: 제자리에서 돌며 계속 다시 번역한다" }
        }
    }
}

/**
 * 한 시험에서 답·알림이 올 수 있는 가장 큰 횟수. 정상이면 많아야 몇 번이다. 이것을 넘기면 번역 차례가 제자리에서 돌고 있다는 뜻이라,
 * 시험이 끝나지 않고 멈추는 대신 바로 실패하게 한다.
 */
private const val MAX_CALLBACKS = 20

/** 가짜 번역 엔진. 데이터가 있는지, 받기가 언제 어떻게 끝나는지, 번역 규칙을 시험이 정한다. */
private class StubEngine : TranslationEngine {

    /** [isModelReady]가 돌려줄 값. 받기가 성공하면 true, 지우면 false가 된다. */
    @Volatile
    var modelReady = false

    /** 있으면 [isModelReady]가 이것을 던진다. */
    @Volatile
    var readyError: Throwable? = null

    /** 번역 규칙. 던지면 그 예외가 번역 오류다. */
    @Volatile
    var translation: (String) -> String = { text -> if (text == "penguin") "펭귄" else "번역:$text" }

    /** 번역을 부탁받은 글(엔진에 실제로 간 글). */
    val translateCalls: MutableList<String> = Collections.synchronizedList(mutableListOf())

    @Volatile
    var downloadCount = 0
        private set

    private val waiting = ConcurrentLinkedQueue<(Throwable?) -> Unit>()

    override fun isModelReady(): Boolean {
        readyError?.let { throw it }
        return modelReady
    }

    override fun downloadModel(done: (Throwable?) -> Unit) {
        downloadCount++
        waiting += done
    }

    /** 받던 것을 끝낸다. 오류가 없으면 데이터가 생긴다. */
    fun finishDownload(error: Throwable? = null) {
        val done = waiting.remove()
        if (error == null) modelReady = true
        done(error)
    }

    override fun deleteModel(done: (Throwable?) -> Unit) {
        modelReady = false
        done(null)
    }

    override fun translate(text: String): String {
        translateCalls += text
        return translation(text)
    }

    override fun close() = Unit
}
