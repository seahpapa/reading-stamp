package com.syntaxerror.readingstamp.translate

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Collections
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 번역 상태·캐시·차례 시험. 엔진은 가짜다(ML Kit는 기기에서만 돈다).
 * 일하는 줄기와 엔진 호출은 시험 시계(가상 시간) 위에서 돌고, 줄기를 앞으로 보내려면 `runCurrent()`를 부른다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WordTranslatorTest {

    private val engine = FakeEngine()

    /** [isOnline]은 기본이 늘 연결됨이다. 연결 없는 때를 시험하는 곳만 바꾼다. */
    private fun TestScope.newTranslator(isOnline: () -> Boolean = { true }): WordTranslator =
        WordTranslator(engine, io = StandardTestDispatcher(testScheduler), scope = backgroundScope, isOnline = isOnline)

    /** 데이터가 있는 기기에서 확인을 마쳐 Ready인 번역기. */
    private fun TestScope.readyTranslator(isOnline: () -> Boolean = { true }): WordTranslator {
        engine.modelReady = true
        val translator = newTranslator(isOnline)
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

    // ---- 번역하기 ----

    @Test
    fun `데이터가 있으면 번역한 글을 돌려준다`() = runTest {
        engine.modelReady = true
        val translator = newTranslator()

        translator.refresh()
        assertEquals(ModelState.Checking, translator.state.value)
        runCurrent()

        assertEquals(ModelState.Ready, translator.state.value)
        assertEquals(Outcome.Translated("펭귄"), translator.translateWord("penguin"))
    }

    @Test
    fun `처음 부르면 먼저 데이터가 있는지 보고 있으면 받지 않는다`() = runTest {
        engine.modelReady = true
        val translator = newTranslator()
        assertEquals(ModelState.Unknown, translator.state.value)

        assertEquals(Outcome.Preparing, translator.translateWord("penguin"))
        assertEquals(ModelState.Checking, translator.state.value)
        runCurrent()

        assertEquals(ModelState.Ready, translator.state.value)
        assertEquals(0, engine.downloadCount)
        assertEquals(Outcome.Translated("펭귄"), translator.translateWord("penguin"))
    }

    @Test
    fun `번역 중 예외는 문제로 바꾼다`() = runTest {
        val translator = readyTranslator()
        engine.translation = { throw IllegalStateException("boom") }

        val outcome = translator.translateWord("penguin")

        assertEquals(Outcome.Problem(TranslationTexts.TRANSLATE_FAILED, retryable = true), outcome)
        // 실패는 캐시에 남지 않고, 그 뒤에도 번역기는 멀쩡하다.
        engine.translation = { "펭귄" }
        assertEquals(Outcome.Translated("펭귄"), translator.translateWord("penguin"))
        assertEquals(listOf("penguin", "penguin"), engine.translateCalls)
    }

    @Test
    fun `번역기가 빈 글을 돌려주면 문제로 보고 캐시하지 않는다`() = runTest {
        val translator = readyTranslator()
        engine.translation = { "  " }

        assertEquals(
            Outcome.Problem(TranslationTexts.TRANSLATE_FAILED, retryable = true),
            translator.translateWord("penguin")
        )

        engine.translation = { "펭귄" }
        assertEquals(Outcome.Translated("펭귄"), translator.translateWord("penguin"))
        assertEquals(2, engine.translateCalls.size)
    }

    @Test
    fun `번역 중에 이 기기에서 쓸 수 없다고 알리면 Unavailable이 된다`() = runTest {
        val translator = readyTranslator()
        engine.translation = { throw TranslationUnavailableException("번역 라이브러리를 읽을 수 없다") }

        assertEquals(
            Outcome.Problem(TranslationTexts.UNAVAILABLE, retryable = false),
            translator.translateWord("penguin")
        )
        assertEquals(ModelState.Unavailable, translator.state.value)
    }

    @Test
    fun `번역할 글이 없으면 엔진에 가지 않고 문제로 돌려준다`() = runTest {
        val translator = readyTranslator()
        val nothing = Outcome.Problem(TranslationTexts.NOTHING_TO_TRANSLATE, retryable = false)

        assertEquals(nothing, translator.translateWord("123"))
        assertEquals(nothing, translator.translateWord("  "))
        assertEquals(nothing, translator.translateSentence("   "))

        assertTrue(engine.translateCalls.isEmpty())
    }

    @Test
    fun `문장도 같은 방식으로 번역하고 같은 문장은 캐시에서 돌려준다`() = runTest {
        val translator = readyTranslator()

        assertEquals(Outcome.Translated("번역:I like cats."), translator.translateSentence("  I like cats.  "))
        assertEquals(Outcome.Translated("번역:I like cats."), translator.translateSentence("I like cats."))

        assertEquals(listOf("I like cats."), engine.translateCalls)
    }

    @Test
    fun `긴 문장은 문장 끝 기준 앞부분만 엔진에 보낸다`() = runTest {
        val translator = readyTranslator()
        val long = "This is sentence number one. ".repeat(100)

        translator.translateSentence(long)

        val sent = engine.translateCalls.single()
        assertEquals(TranslationTexts.clip(long), sent)
        assertTrue("${sent.length}자", sent.length <= TranslationTexts.MAX_SENTENCE_CHARS)
        assertTrue(sent.endsWith("."))
    }

    // ---- 캐시 ----

    @Test
    fun `같은 단어는 캐시에서 돌려준다`() = runTest {
        val translator = readyTranslator()

        val results = listOf("penguin", "penguin", "Penguin", "“penguin,”", " PENGUIN. ")
            .map { translator.translateWord(it) }

        assertEquals(List(5) { Outcome.Translated("펭귄") }, results)
        // 대소문자와 따옴표·문장부호만 다른 단어는 같은 단어다. 엔진에는 처음 본 모양(정리한 글)이 한 번 간다.
        assertEquals(listOf("penguin"), engine.translateCalls)
    }

    @Test
    fun `같은 글을 동시에 부르면 엔진은 한 번만 번역한다`() = runTest {
        val translator = readyTranslator()

        val first = async { translator.translateWord("penguin") }
        val second = async { translator.translateWord("Penguin") }

        assertEquals(listOf(Outcome.Translated("펭귄"), Outcome.Translated("펭귄")), awaitAll(first, second))
        assertEquals(listOf("penguin"), engine.translateCalls)
    }

    @Test
    fun `캐시는 300개를 넘으면 오래된 것부터 버린다`() = runTest {
        val translator = readyTranslator()
        val limit = WordTranslator.CACHE_LIMIT
        assertEquals(300, limit)

        repeat(limit + 1) { translator.translateWord("w$it") } // w0 ~ w300: 301개
        assertEquals(limit + 1, engine.translateCalls.size)

        translator.translateWord("w300") // 가장 새것은 남아 있다
        translator.translateWord("w1") // 두 번째로 오래된 것도 남아 있다
        assertEquals(limit + 1, engine.translateCalls.size)

        translator.translateWord("w0") // 가장 오래된 것은 버려져 엔진에 다시 간다
        assertEquals(limit + 2, engine.translateCalls.size)
        assertEquals("w0", engine.translateCalls.last())
    }

    @Test
    fun `최근에 쓴 것은 버리지 않는다`() = runTest {
        val translator = readyTranslator()
        val limit = WordTranslator.CACHE_LIMIT
        repeat(limit) { translator.translateWord("w$it") } // 가득 찼다
        translator.translateWord("w0") // w0를 다시 써서 가장 새것으로 만든다
        translator.translateWord("w$limit") // 하나 더 넣으면 가장 오래 안 쓴 w1이 밀려난다
        val before = engine.translateCalls.size

        translator.translateWord("w0")
        assertEquals("w0는 남아 있다", before, engine.translateCalls.size)

        translator.translateWord("w1")
        assertEquals("w1은 밀려났다", before + 1, engine.translateCalls.size)
    }

    // ---- 번역 데이터 준비 ----

    @Test
    fun `데이터가 없으면 받기를 시작하고 준비 중이라고 알린다`() = runTest {
        val translator = missingTranslator()
        assertEquals("확인만으로는 받지 않는다", 0, engine.downloadCount)

        val outcome = translator.translateWord("penguin")
        runCurrent()

        assertEquals(Outcome.Preparing, outcome)
        assertEquals(ModelState.Downloading, translator.state.value)
        assertEquals(1, engine.downloadCount)
        assertTrue(engine.translateCalls.isEmpty())
    }

    @Test
    fun `받는 중에 또 눌러도 받기는 하나만 돈다`() = runTest {
        val translator = missingTranslator()

        repeat(3) { translator.ensureModel() }
        runCurrent()
        assertEquals(1, engine.downloadCount)
        assertEquals(ModelState.Downloading, translator.state.value)

        // 받는 중에 단어를 눌러도 새 받기는 없고, 모두 준비 중이라고 답한다.
        assertEquals(Outcome.Preparing, translator.translateWord("penguin"))
        assertEquals(Outcome.Preparing, translator.translateWord("cat"))
        runCurrent()
        assertEquals(1, engine.downloadCount)
    }

    @Test
    fun `확인하는 중에 받아 달라고 하면 없다고 나올 때 이어서 받는다`() = runTest {
        val translator = newTranslator()

        translator.refresh()
        translator.ensureModel() // 확인이 끝나기 전에 받아 달라고 한다
        assertEquals(ModelState.Checking, translator.state.value)
        runCurrent()

        assertEquals(ModelState.Downloading, translator.state.value)
        assertEquals(1, engine.downloadCount)
    }

    @Test
    fun `받기가 끝나면 준비됨이 되고 다시 번역할 수 있다`() = runTest {
        val translator = missingTranslator()
        assertEquals(Outcome.Preparing, translator.translateWord("penguin"))
        runCurrent()

        engine.finishDownload()
        runCurrent()

        assertEquals(ModelState.Ready, translator.state.value)
        assertEquals(Outcome.Translated("펭귄"), translator.translateWord("penguin"))
    }

    @Test
    fun `받기에 실패하면 실패 이유가 나뉜다`() = runTest {
        val translator = missingTranslator()
        val cases = listOf(
            UnknownHostException("dl.google.com") to Failure.OFFLINE_OR_BLOCKED,
            SSLHandshakeException("Trust anchor for certification path not found.") to Failure.OFFLINE_OR_BLOCKED,
            TimeoutException("받기 시간 초과") to Failure.OFFLINE_OR_BLOCKED,
            IllegalStateException("저장 공간이 모자라요") to Failure.OTHER
        )

        for ((error, expected) in cases) {
            translator.ensureModel() // 실패한 뒤에 다시 부르면 새로 받기를 시작한다
            runCurrent()
            assertEquals(error.toString(), ModelState.Downloading, translator.state.value)

            engine.finishDownload(error)
            runCurrent()

            assertEquals(error.toString(), ModelState.Failed(expected), translator.state.value)
        }
        assertEquals(cases.size, engine.downloadCount)
    }

    @Test
    fun `받기에 실패한 뒤 번역을 부르면 새로 받기를 시작한다`() = runTest {
        val translator = missingTranslator()
        translator.ensureModel()
        runCurrent()
        engine.finishDownload(IllegalStateException("저장 공간이 모자라요"))
        runCurrent()
        assertEquals(ModelState.Failed(Failure.OTHER), translator.state.value)

        assertEquals(Outcome.Preparing, translator.translateWord("penguin"))
        runCurrent()

        assertEquals(ModelState.Downloading, translator.state.value)
        assertEquals(2, engine.downloadCount)
    }

    @Test
    fun `받기를 시작하다 바로 던져도 실패로 바뀐다`() = runTest {
        val translator = missingTranslator()
        engine.downloadThrows = UnknownHostException("dl.google.com")

        translator.ensureModel()
        runCurrent()

        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
    }

    @Test
    fun `실패한 뒤 refresh는 다시 확인한다`() = runTest {
        val translator = missingTranslator()
        translator.ensureModel()
        runCurrent()
        engine.finishDownload(UnknownHostException("dl.google.com"))
        runCurrent()
        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)

        engine.modelReady = true // 그 사이 데이터가 생겼다
        translator.refresh()
        assertEquals(ModelState.Checking, translator.state.value)
        runCurrent()

        assertEquals(ModelState.Ready, translator.state.value)
    }

    @Test
    fun `이미 알고 있으면 refresh는 아무것도 하지 않는다`() = runTest {
        val translator = readyTranslator()
        val before = engine.calls.toList()

        translator.refresh()
        runCurrent()

        assertEquals(ModelState.Ready, translator.state.value)
        assertEquals(before, engine.calls)
    }

    @Test
    fun `데이터가 있는지 보다 실패하면 없는 것으로 보고 받아 본다`() = runTest {
        engine.readyError = IllegalStateException("확인 시간 초과")
        val translator = newTranslator()

        translator.ensureModel()
        runCurrent()

        assertEquals(ModelState.Downloading, translator.state.value)
        assertEquals(1, engine.downloadCount)
    }

    @Test
    fun `이 기기에서 쓸 수 없으면 Unavailable이고 번역은 문제로 돌려준다`() = runTest {
        engine.readyError = TranslationUnavailableException("번역 라이브러리가 없는 기기")
        val translator = newTranslator()

        translator.refresh()
        runCurrent()

        assertEquals(ModelState.Unavailable, translator.state.value)
        assertEquals(
            Outcome.Problem(TranslationTexts.UNAVAILABLE, retryable = false),
            translator.translateWord("penguin")
        )
        assertTrue(engine.translateCalls.isEmpty())
        // 다시 불러도 받지 않는다(받아도 소용없다).
        translator.ensureModel()
        runCurrent()
        assertEquals(0, engine.downloadCount)
    }

    @Test
    fun `받기가 이 기기에서 쓸 수 없다고 알려도 Unavailable이다`() = runTest {
        val translator = missingTranslator()
        translator.ensureModel()
        runCurrent()

        engine.finishDownload(TranslationUnavailableException("번역 라이브러리가 없는 기기"))
        runCurrent()

        assertEquals(ModelState.Unavailable, translator.state.value)
    }

    @Test
    fun `네이티브를 읽지 못하는 오류도 앱을 죽이지 않고 Unavailable이 된다`() = runTest {
        // UnsatisfiedLinkError 같은 LinkageError는 Exception이 아니라서 따로 받아야 한다.
        engine.readyError = UnsatisfiedLinkError("libtranslate_jni.so")
        val translator = newTranslator()

        translator.refresh()
        runCurrent()

        assertEquals(ModelState.Unavailable, translator.state.value)
    }

    // ---- 연결이 없을 때 ----

    @Test
    fun `연결이 없으면 받기를 시작하지 않고 바로 연결 없음 실패가 된다`() = runTest {
        var online = true
        val translator = missingTranslator { online }
        online = false

        translator.ensureModel()

        // 불린 그 자리에서 실패로 바뀐다. 기다릴 줄기가 없다.
        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
        runCurrent()
        assertEquals("연결이 없는데 받기를 걸었다", 0, engine.downloadCount)

        // 연결이 돌아온 뒤 다시 부르면 받기를 새로 시작한다.
        online = true
        translator.ensureModel()
        assertEquals(ModelState.Downloading, translator.state.value)
        runCurrent()
        assertEquals(1, engine.downloadCount)
    }

    @Test
    fun `연결이 없을 때 데이터가 없으면 번역은 준비 중으로 돌려주고 실패 상태를 보인다`() = runTest {
        val translator = missingTranslator { false }

        assertEquals(Outcome.Preparing, translator.translateWord("penguin"))
        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
        assertEquals(Outcome.Preparing, translator.translateSentence("I like cats."))
        runCurrent()

        assertEquals(0, engine.downloadCount)
        assertTrue(engine.translateCalls.isEmpty())
        // 화면이 보일 안내는 연결 없음 문구다.
        assertEquals(
            "인터넷에 연결되면 번역 데이터를 한 번 받아요",
            TranslationTexts.message(translator.state.value)
        )
    }

    @Test
    fun `연결이 없어도 데이터가 있으면 번역한다`() = runTest {
        val translator = readyTranslator { false }

        assertEquals(Outcome.Translated("펭귄"), translator.translateWord("penguin"))
        assertEquals(0, engine.downloadCount)
    }

    @Test
    fun `처음 부를 때 데이터가 있으면 연결이 없어도 준비됨이 된다`() = runTest {
        engine.modelReady = true
        val translator = newTranslator { false }

        assertEquals(Outcome.Preparing, translator.translateWord("penguin"))
        runCurrent()

        assertEquals(ModelState.Ready, translator.state.value)
        assertEquals(0, engine.downloadCount)
    }

    @Test
    fun `처음 부를 때 데이터가 없고 연결도 없으면 확인한 뒤 받지 않고 연결 없음 실패가 된다`() = runTest {
        val translator = newTranslator { false }

        assertEquals(Outcome.Preparing, translator.translateWord("penguin"))
        runCurrent()

        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
        assertEquals(0, engine.downloadCount)
    }

    @Test
    fun `지우는 중에 받아 달라고 했는데 연결이 없으면 지운 뒤 받지 않는다`() = runTest {
        var online = true
        val translator = readyTranslator { online }
        online = false

        translator.deleteModel()
        translator.ensureModel() // 지우기가 끝나기 전
        runCurrent()

        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
        assertEquals(0, engine.downloadCount)
    }

    @Test
    fun `이미 받는 중이면 연결이 막 끊긴 때는 받던 것을 바로 건드리지 않는다`() = runTest {
        var online = true
        val translator = missingTranslator { online }
        translator.ensureModel()
        runCurrent()
        assertEquals(ModelState.Downloading, translator.state.value)

        online = false
        translator.ensureModel()
        assertEquals(Outcome.Preparing, translator.translateWord("penguin"))
        runCurrent()

        // 받던 것은 그대로 이어 간다(연결이 돌아오면 끝난다).
        assertEquals(ModelState.Downloading, translator.state.value)
        assertEquals(1, engine.downloadCount)
    }

    @Test
    fun `연결을 알아보다 던지면 연결이 있는 것으로 보고 받는다`() = runTest {
        val translator = missingTranslator { throw IllegalStateException("연결을 알 수 없다") }

        translator.ensureModel()
        runCurrent()

        assertEquals(ModelState.Downloading, translator.state.value)
        assertEquals(1, engine.downloadCount)
    }

    // ---- 받는 도중에 끊기거나 멈출 때 ----
    // 받기를 시작한 뒤에는 시스템이 받는 일을 쥐고 있어서, 연결이 끊기거나 막혀도 엔진은 실패를 알리지 않고 기다린다.
    // 번역기가 2초마다 연결을 보아 8초 내내 없으면, 또는 받기를 시작하고 4분이 지나도 끝나지 않으면 기다리기를 그만두고
    // Failed(OFFLINE_OR_BLOCKED)로 한다. 시스템의 받기는 살아 있다(가짜 엔진의 알림 하나가 아직 안 온 것으로 흉내 낸다).

    /** 가상 시간을 [ms]만큼 보내고, 그 시각에 걸린 일까지 돌린다. */
    private fun TestScope.advance(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    /** 받기를 걸고 첫 점검까지 마쳐서 받는 중(Downloading)인 번역기. 시간은 0이다. */
    private fun TestScope.downloadingTranslator(isOnline: () -> Boolean = { true }): WordTranslator {
        val translator = missingTranslator(isOnline)
        translator.ensureModel()
        runCurrent()
        assertEquals(ModelState.Downloading, translator.state.value)
        assertEquals(1, engine.downloadCount)
        return translator
    }

    /** 받기를 걸고 4분이 지나 기다리기를 그만둔 뒤, 설정이 열려 다시 확인해서 없음(Missing)이 된 번역기. */
    private fun TestScope.givenUpAndMissingTranslator(): WordTranslator {
        val translator = downloadingTranslator()
        advance(240_000)
        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
        translator.refresh()
        runCurrent()
        assertEquals(ModelState.Missing, translator.state.value)
        return translator
    }

    @Test
    fun `받는 중에 연결이 8초 내내 없으면 연결 없음 실패가 되고 그 전에는 아니다`() = runTest {
        var online = true
        val translator = missingTranslator { online }
        translator.ensureModel()
        online = false // 받기를 걸자마자 끊겼다
        runCurrent()
        assertEquals(ModelState.Downloading, translator.state.value)

        advance(7_999)
        assertEquals("8초가 되기 전에는 기다린다", ModelState.Downloading, translator.state.value)

        advance(1)
        assertEquals(8_000L, currentTime)
        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
        assertEquals("받기를 새로 걸지 않았다", 1, engine.downloadCount)
        // 화면이 보일 안내는 연결 없음 문구이고 다시 시도로 이어진다.
        assertEquals("인터넷에 연결되면 번역 데이터를 한 번 받아요", TranslationTexts.message(translator.state.value))
    }

    @Test
    fun `연결이 끊긴 때가 점검 사이여도 8초가 되기 전에는 실패하지 않고 점검 간격 하나 안에 실패가 된다`() = runTest {
        var online = true
        val translator = downloadingTranslator { online }
        advance(3_000)
        online = false // 2초마다 보는 점검과 점검 사이에 끊겼다

        advance(7_999) // 끊긴 지 8초가 되기 전
        assertEquals(ModelState.Downloading, translator.state.value)

        advance(2_001) // 끊긴 지 10초(8초에 점검 간격 하나)
        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
    }

    @Test
    fun `받는 중에 연결이 5초 끊겼다 돌아오면 실패하지 않고 그대로 끝난다`() = runTest {
        var online = true
        val translator = downloadingTranslator { online }
        advance(1_000)
        online = false
        advance(5_000) // 5초 끊겼다
        assertEquals(ModelState.Downloading, translator.state.value)
        online = true
        advance(60_000) // 돌아온 뒤로는 한참 지나도 그대로다
        assertEquals(ModelState.Downloading, translator.state.value)

        engine.finishDownload()
        runCurrent()

        assertEquals(ModelState.Ready, translator.state.value)
        assertEquals(1, engine.downloadCount)
    }

    @Test
    fun `끊겼다 붙기를 되풀이해도 한 번에 8초를 채우지 못하면 실패하지 않는다`() = runTest {
        var online = true
        val translator = downloadingTranslator { online }

        repeat(6) {
            online = false
            advance(5_000) // 5초 끊겼다가
            online = true
            advance(2_000) // 2초 붙는다(그동안 점검이 한 번 걸린다)
            assertEquals(ModelState.Downloading, translator.state.value)
        }

        // 끊긴 시간을 다 합치면 30초가 넘지만 이어진 것은 5초뿐이다.
        engine.finishDownload()
        runCurrent()
        assertEquals(ModelState.Ready, translator.state.value)
    }

    @Test
    fun `받기가 4분이 지나도 끝나지 않으면 연결 없음 실패가 되고 그 전에는 아니다`() = runTest {
        val translator = downloadingTranslator() // 연결은 있는데 받기만 끝나지 않는다(연결 있는 와이파이에서 인터넷만 막힌 때)

        advance(239_999)
        assertEquals("4분이 되기 전에는 기다린다", ModelState.Downloading, translator.state.value)

        advance(1)
        assertEquals(240_000L, currentTime)
        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
        assertEquals("받기를 새로 걸지 않았다", 1, engine.downloadCount)
        assertEquals("인터넷에 연결되면 번역 데이터를 한 번 받아요", TranslationTexts.message(translator.state.value))
    }

    @Test
    fun `점검 간격이 받기 제한으로 나누어떨어지지 않아도 제한은 정확히 그 시각에 걸린다`() = runTest {
        val translator = WordTranslator(
            engine,
            io = StandardTestDispatcher(testScheduler),
            scope = backgroundScope,
            pollMs = 300,
            downloadTimeoutMs = 1_000
        )
        translator.refresh()
        runCurrent()
        translator.ensureModel()
        runCurrent()
        assertEquals(ModelState.Downloading, translator.state.value)

        // 점검은 300, 600, 900에 있고 마지막 조각은 300이 아니라 100이다(1,200이 아니라 1,000에 걸린다).
        advance(999)
        assertEquals("제한 바로 앞에서는 기다린다", ModelState.Downloading, translator.state.value)
        advance(1)
        assertEquals(1_000L, currentTime)
        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
        assertEquals(1, engine.downloadCount)
    }

    @Test
    fun `4분이 되기 전에 받기가 끝나면 준비됨이 되고 그 뒤로는 연결을 보지 않는다`() = runTest {
        var online = true
        var looks = 0
        val translator = downloadingTranslator { looks++; online }
        advance(239_000)
        assertEquals(ModelState.Downloading, translator.state.value)

        engine.finishDownload()
        runCurrent()
        assertEquals(ModelState.Ready, translator.state.value)

        val seen = looks
        online = false
        advance(600_000) // 한참 지나도 지켜보는 일은 이미 끝났다
        assertEquals(ModelState.Ready, translator.state.value)
        assertEquals("끝난 뒤에는 연결을 보지 않는다", seen, looks)
    }

    @Test
    fun `받기가 끝났다는 알림이 4분 제한과 같은 때 오면 알림이 이긴다`() = runTest {
        val translator = downloadingTranslator()

        advanceTimeBy(240_000) // 4분이 되는 때까지 가되, 그 때에 걸린 일(제한)은 아직 돌리지 않는다
        engine.finishDownload()
        runCurrent()

        assertEquals(ModelState.Ready, translator.state.value)
    }

    @Test
    fun `기다리기를 그만둔 뒤에 받기가 끝났다고 알려 오면 저절로 준비됨이 된다`() = runTest {
        val translator = downloadingTranslator()
        val sheet = backgroundScope.launch { translator.state.first { it == ModelState.Ready } } // 열려 있는 창
        advance(240_000)
        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
        assertTrue(sheet.isActive)

        engine.finishDownload() // 시스템이 받기를 끝냈다
        runCurrent()

        assertEquals(ModelState.Ready, translator.state.value)
        assertTrue("열려 있던 창이 준비됨을 알아챘다", sheet.isCompleted)
        assertEquals("받기를 다시 걸지 않았다", 1, engine.downloadCount)
        assertEquals(Outcome.Translated("펭귄"), translator.translateWord("penguin"))
    }

    @Test
    fun `연결이 끊겨 기다리기를 그만둔 뒤 연결이 돌아와 시스템이 받기를 끝내면 저절로 준비됨이 된다`() = runTest {
        var online = true
        val translator = downloadingTranslator { online }
        advance(6_000) // 일부를 받았다
        online = false // 비행기 모드를 켰다
        advance(12_000)
        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)

        // 연결이 아직 없을 때 다시 시도를 눌러도 받기를 새로 걸지 않고 같은 안내다.
        translator.ensureModel()
        runCurrent()
        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
        assertEquals(1, engine.downloadCount)

        // 비행기 모드를 끄자 시스템에 남아 있던 받기가 이어서 끝났다.
        online = true
        engine.finishDownload()
        runCurrent()

        assertEquals(ModelState.Ready, translator.state.value)
        assertEquals(1, engine.downloadCount)
    }

    @Test
    fun `기다리기를 그만둔 뒤 다시 부르면 새 받기를 하나만 걸고 옛 받기의 알림도 받아 넘긴다`() = runTest {
        val translator = downloadingTranslator()
        advance(240_000)
        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)

        translator.ensureModel() // 사용자가 다시 시도를 눌렀다
        translator.ensureModel() // 또 눌러도
        runCurrent()
        assertEquals(ModelState.Downloading, translator.state.value)
        assertEquals("새 받기는 하나만 건다", 2, engine.downloadCount)

        // 시스템의 받기가 끝나면 옛 알림과 새 알림이 모두 온다. 새 받기를 기다리는 동안 옛 알림은 상태를 바꾸지 않는다.
        engine.finishDownload()
        runCurrent()
        assertEquals(ModelState.Downloading, translator.state.value)

        engine.finishDownload()
        runCurrent()
        assertEquals(ModelState.Ready, translator.state.value)
        assertEquals(2, engine.downloadCount)
    }

    @Test
    fun `다시 건 받기도 처음부터 4분을 센다`() = runTest {
        val translator = downloadingTranslator()
        advance(240_000)
        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)

        translator.ensureModel()
        runCurrent()
        assertEquals(ModelState.Downloading, translator.state.value)

        advance(239_999)
        assertEquals(ModelState.Downloading, translator.state.value)
        advance(1)
        assertEquals(480_000L, currentTime)
        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
        assertEquals(2, engine.downloadCount)
    }

    @Test
    fun `기다리기를 그만둔 뒤에 받기가 실패했다고 알려 와도 상태를 바꾸지 않는다`() = runTest {
        val translator = downloadingTranslator()
        advance(240_000)
        val gaveUp = ModelState.Failed(Failure.OFFLINE_OR_BLOCKED)
        assertEquals(gaveUp, translator.state.value)

        engine.finishDownload(IllegalStateException("저장 공간이 모자라요")) // 받아들였다면 OTHER가 됐을 오류
        runCurrent()

        assertEquals(gaveUp, translator.state.value)
        assertEquals(1, engine.downloadCount)

        // 그 뒤에도 다시 부르면 평소처럼 새로 받는다.
        translator.ensureModel()
        runCurrent()
        assertEquals(ModelState.Downloading, translator.state.value)
        assertEquals(2, engine.downloadCount)
    }

    @Test
    fun `설정이 다시 확인해 없음이 된 뒤에 온 늦은 성공은 준비됨으로 바꾼다`() = runTest {
        val translator = givenUpAndMissingTranslator()

        engine.finishDownload()
        runCurrent()

        assertEquals(ModelState.Ready, translator.state.value)
        assertEquals(1, engine.downloadCount)
    }

    @Test
    fun `설정이 다시 확인해 없음이 된 뒤에 온 늦은 실패는 없음을 그대로 둔다`() = runTest {
        val translator = givenUpAndMissingTranslator()

        engine.finishDownload(IOException("reset by peer"))
        runCurrent()

        assertEquals(ModelState.Missing, translator.state.value)
        assertEquals(1, engine.downloadCount)
    }

    @Test
    fun `지우는 중에 온 늦은 성공은 상태를 바꾸지 않는다`() = runTest {
        val translator = downloadingTranslator()
        advance(240_000)
        translator.deleteModel() // 지우기가 시작됐다(아직 돌지는 않았다)

        engine.finishDownload() // 이때 옛 받기가 끝났다고 알려 온다

        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
        runCurrent()
        assertEquals("지우기가 끝난 대로", ModelState.Missing, translator.state.value)
    }

    @Test
    fun `기다리는 동안 다시 불러도 받기는 하나만 돌고 기다림은 이어진다`() = runTest {
        var online = true
        val translator = downloadingTranslator { online }
        advance(100_000)
        translator.ensureModel()
        assertEquals(Outcome.Preparing, translator.translateWord("penguin"))
        online = false
        advance(4_000)
        translator.ensureModel() // 끊겼지만 아직 8초가 안 됐다
        runCurrent()
        assertEquals(ModelState.Downloading, translator.state.value)
        assertEquals(1, engine.downloadCount)

        // 기다림은 처음 것 하나가 이어 가서 끊긴 지 8초가 되면 끝난다.
        advance(6_000)
        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
        assertEquals(1, engine.downloadCount)
    }

    @Test
    fun `받기를 부탁한 쪽이 취소돼도 받기는 계속되고 끝나면 준비됨이 된다`() = runTest {
        val translator = missingTranslator()
        val caller = launch {
            translator.translateWord("penguin") // 받기를 시작한다
            translator.state.first { it == ModelState.Ready } // 창처럼 준비되기를 기다린다
        }
        runCurrent()
        assertEquals(ModelState.Downloading, translator.state.value)

        caller.cancel() // 창이 닫혔다
        runCurrent()
        assertTrue(caller.isCancelled)

        advance(100_000)
        assertEquals(ModelState.Downloading, translator.state.value)
        engine.finishDownload()
        runCurrent()

        assertEquals(ModelState.Ready, translator.state.value)
        assertEquals(1, engine.downloadCount)
    }

    @Test
    fun `받기를 부탁한 쪽이 취소돼도 4분 제한은 그대로 걸린다`() = runTest {
        val translator = missingTranslator()
        val caller = launch {
            translator.translateWord("penguin")
            translator.state.first { it == ModelState.Ready }
        }
        runCurrent()
        caller.cancel()
        runCurrent()
        assertTrue(caller.isCancelled)

        advance(239_999)
        assertEquals(ModelState.Downloading, translator.state.value)
        advance(1)

        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
    }

    @Test
    fun `점검 간격과 끊김 유예와 받기 제한은 만들 때 정한 값을 따른다`() = runTest {
        var online = true
        val translator = WordTranslator(
            engine,
            io = StandardTestDispatcher(testScheduler),
            scope = backgroundScope,
            isOnline = { online },
            pollMs = 100,
            offlineGraceMs = 300,
            downloadTimeoutMs = 1_000
        )
        translator.refresh()
        runCurrent()
        assertEquals(ModelState.Missing, translator.state.value)

        // 끊김 유예: 연결이 300밀리초 내내 없으면 그만둔다.
        translator.ensureModel()
        online = false
        runCurrent()
        advance(299)
        assertEquals(ModelState.Downloading, translator.state.value)
        advance(1)
        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)

        // 받기 제한: 연결이 있는데 1,000밀리초가 지나도 끝나지 않으면 그만둔다.
        online = true
        val retryAt = currentTime
        translator.ensureModel()
        runCurrent()
        assertEquals(ModelState.Downloading, translator.state.value)
        advance(999)
        assertEquals(ModelState.Downloading, translator.state.value)
        advance(1)
        assertEquals(retryAt + 1_000, currentTime)
        assertEquals(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED), translator.state.value)
        assertEquals(2, engine.downloadCount)
    }

    @Test
    fun `받는 동안 연결을 알아보다 던지면 연결된 것으로 보고 기다린다`() = runTest {
        var throwing = false
        val translator = downloadingTranslator { if (throwing) throw IllegalStateException("연결을 알 수 없다") else true }
        throwing = true

        advance(60_000)
        assertEquals(ModelState.Downloading, translator.state.value)

        engine.finishDownload()
        runCurrent()
        assertEquals(ModelState.Ready, translator.state.value)
    }

    @Test
    fun `점검 간격이 0 이하이거나 유예가 음수이거나 받기 제한이 0 이하면 만들 수 없다`() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        assertThrows(IllegalArgumentException::class.java) { WordTranslator(engine, io, backgroundScope, pollMs = 0) }
        assertThrows(IllegalArgumentException::class.java) { WordTranslator(engine, io, backgroundScope, offlineGraceMs = -1) }
        assertThrows(IllegalArgumentException::class.java) { WordTranslator(engine, io, backgroundScope, downloadTimeoutMs = 0) }
    }

    // ---- 지우기 ----

    @Test
    fun `deleteModel은 지우고 없음으로 돌아간다`() = runTest {
        val translator = readyTranslator()
        translator.translateWord("penguin") // 번역기를 한 번 쓴 뒤

        translator.deleteModel()
        runCurrent()

        assertEquals(ModelState.Missing, translator.state.value)
        assertFalse(engine.modelReady)
        // 모델을 쥐고 있는 번역기를 먼저 닫고 지운다.
        assertEquals(listOf("isModelReady", "close", "deleteModel"), engine.calls)
        // 지운 뒤 번역하려 하면 다시 받기를 시작한다.
        assertEquals(Outcome.Preparing, translator.translateWord("cat"))
        runCurrent()
        assertEquals(ModelState.Downloading, translator.state.value)
    }

    @Test
    fun `지우지 못하면 다시 확인해 있는 대로 돌아간다`() = runTest {
        val translator = readyTranslator()
        engine.deleteError = IOException("지울 수 없음")

        translator.deleteModel()
        runCurrent()

        assertEquals(ModelState.Ready, translator.state.value)
    }

    @Test
    fun `받는 중에는 지우지 않는다`() = runTest {
        val translator = missingTranslator()
        translator.ensureModel()
        runCurrent()

        translator.deleteModel()
        runCurrent()

        assertEquals(ModelState.Downloading, translator.state.value)
        assertEquals(0, engine.calls.count { it == "deleteModel" })
    }

    @Test
    fun `지우는 중에 받아 달라고 하면 지운 뒤 이어서 받는다`() = runTest {
        val translator = readyTranslator()

        translator.deleteModel()
        translator.ensureModel() // 지우기가 끝나기 전
        runCurrent()

        assertEquals(ModelState.Downloading, translator.state.value)
        assertEquals(1, engine.downloadCount)
        assertEquals(listOf("isModelReady", "close", "deleteModel", "downloadModel"), engine.calls)
    }

    // ---- 전체 번역 ----

    @Test
    fun `전체 번역은 문장마다 차례로 알리고 한 문장이 실패해도 이어 간다`() = runTest {
        val translator = readyTranslator()
        engine.translation = { text -> if (text == "Two.") throw IllegalStateException("boom") else "번역:$text" }
        val reported = mutableListOf<Pair<Int, Outcome>>()

        translator.translateAll(listOf("One.", "Two.", "Three.")) { index, outcome -> reported += index to outcome }

        assertEquals(
            listOf(
                0 to Outcome.Translated("번역:One."),
                1 to Outcome.Problem(TranslationTexts.TRANSLATE_FAILED, retryable = true),
                2 to Outcome.Translated("번역:Three.")
            ),
            reported
        )
        assertEquals(listOf("One.", "Two.", "Three."), engine.translateCalls)
    }

    @Test
    fun `전체 번역은 취소하면 멈춘다`() = runTest {
        val translator = readyTranslator()
        val reported = mutableListOf<Int>()
        lateinit var job: Job
        job = launch {
            translator.translateAll(listOf("One.", "Two.", "Three.")) { index, _ ->
                reported += index
                if (index == 0) job.cancel() // 첫 문장을 알린 뒤에 취소한다
            }
        }
        job.join()

        assertTrue(job.isCancelled)
        assertEquals(listOf(0), reported)
        assertEquals("둘째 문장은 엔진에 가지 않는다", listOf("One."), engine.translateCalls)
        // 취소가 자물쇠를 쥔 채 끝나지 않아서 다음 번역이 된다.
        assertEquals(Outcome.Translated("펭귄"), translator.translateWord("penguin"))
    }

    @Test
    fun `데이터가 없을 때 전체 번역은 문장마다 준비 중이라고 알리고 받기는 하나다`() = runTest {
        val translator = missingTranslator()
        val reported = mutableListOf<Outcome>()

        translator.translateAll(listOf("One.", "Two.")) { _, outcome -> reported += outcome }
        runCurrent()

        assertEquals(listOf(Outcome.Preparing, Outcome.Preparing), reported)
        assertEquals(1, engine.downloadCount)
    }

    // ---- 실패 이유 나누기와 스레드 ----

    @Test
    fun `연결과 인증서와 시간 초과로 보이는 오류는 연결이 없거나 막힘으로 나눈다`() {
        val offline = listOf<Throwable>(
            UnknownHostException("dl.google.com"),
            SSLHandshakeException("Trust anchor for certification path not found."),
            SSLException("handshake"),
            SocketTimeoutException("Read timed out"),
            ConnectException("Connection refused"),
            IOException("reset by peer"),
            TimeoutException(),
            ExecutionException(UnknownHostException("dl.google.com")), // 원인 속에 있어도
            RuntimeException("감싼 오류", SocketTimeoutException()),
            RuntimeException("Network is unreachable"),
            IllegalStateException("Download TimeOut")
        )
        for (error in offline) {
            assertEquals(error.toString(), Failure.OFFLINE_OR_BLOCKED, WordTranslator.classify(error))
        }
    }

    @Test
    fun `그 밖의 오류는 OTHER로 나눈다`() {
        val other = listOf<Throwable>(
            IllegalStateException("저장 공간이 모자라요"),
            RuntimeException(),
            RuntimeException("감싼 오류", IllegalArgumentException("모델 해시가 다름")),
            java.util.concurrent.CancellationException("모델 받기가 취소됨")
        )
        for (error in other) {
            assertEquals(error.toString(), Failure.OTHER, WordTranslator.classify(error))
        }
    }

    @Test
    fun `엔진은 io 디스패처에서 한 번에 하나씩만 불린다`() {
        // 가상 시간이 아니라 진짜 스레드로 돌린다: 자물쇠가 없으면 여러 번역이 겹쳐 돈다.
        val ioName = "translator-io-test"
        val pool = Executors.newFixedThreadPool(4) { task -> Thread(task, ioName) }
        val io = pool.asCoroutineDispatcher()
        val inside = AtomicInteger()
        val mostInside = AtomicInteger()
        engine.modelReady = true
        engine.translation = { text ->
            mostInside.accumulateAndGet(inside.incrementAndGet()) { a, b -> maxOf(a, b) }
            Thread.sleep(20)
            inside.decrementAndGet()
            "번역:$text"
        }
        val workers = CoroutineScope(SupervisorJob() + io)
        try {
            runBlocking {
                val translator = WordTranslator(engine, io, workers)
                translator.refresh()
                withTimeout(10_000) { translator.state.first { it == ModelState.Ready } }

                val words = (1..8).map { "word$it" }
                val results = withTimeout(10_000) {
                    words.map { word -> async(Dispatchers.Default) { translator.translateWord(word) } }.awaitAll()
                }

                assertEquals(words.map { Outcome.Translated("번역:$it") }, results)
            }
        } finally {
            workers.coroutineContext[Job]?.cancel()
            pool.shutdownNow()
        }

        assertEquals("번역이 겹쳐 돌았다", 1, mostInside.get())
        assertEquals("확인 1번과 번역 8번", 9, engine.threads.size)
        // 코루틴 디버그 모드는 스레드 이름 뒤에 ` @coroutine#N`을 붙이므로 앞부분으로 본다. 부른 쪽(Default)·시험 스레드의 이름과는 다르다.
        assertTrue("엔진을 io 밖에서 불렀다: ${engine.threads}", engine.threads.all { it.startsWith(ioName) })
    }
}

/** 시험용 가짜 엔진. 부른 것을 기록하고, 준비 여부·받기 결과·번역 결과는 시험이 정한다. */
private class FakeEngine : TranslationEngine {

    /** [isModelReady]가 돌려줄 값. 받기가 성공하면 true, 지우면 false가 된다. */
    @Volatile
    var modelReady = false

    /** 있으면 [isModelReady]가 이것을 던진다. */
    @Volatile
    var readyError: Throwable? = null

    /** 있으면 [downloadModel]이 알리지 않고 바로 이것을 던진다. */
    @Volatile
    var downloadThrows: Throwable? = null

    /** 있으면 [deleteModel]이 이 오류로 끝난다(데이터는 그대로다). */
    @Volatile
    var deleteError: Throwable? = null

    /** 번역 규칙. 던지면 그 예외가 번역 오류다. */
    @Volatile
    var translation: (String) -> String = { text -> if (text == "penguin") "펭귄" else "번역:$text" }

    /** 막지 않는 호출을 부른 순서대로 적은 이름: isModelReady, downloadModel, deleteModel, close. */
    val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())

    /** 번역을 부탁받은 글(엔진에 실제로 간 글). */
    val translateCalls: MutableList<String> = Collections.synchronizedList(mutableListOf())

    /** 막는 호출(isModelReady, translate)을 부른 스레드 이름. */
    val threads: MutableList<String> = Collections.synchronizedList(mutableListOf())

    val downloadCount: Int get() = calls.count { it == "downloadModel" }

    private val waiting = ConcurrentLinkedQueue<(Throwable?) -> Unit>()

    override fun isModelReady(): Boolean {
        calls += "isModelReady"
        threads += Thread.currentThread().name
        readyError?.let { throw it }
        return modelReady
    }

    override fun downloadModel(done: (Throwable?) -> Unit) {
        calls += "downloadModel"
        downloadThrows?.let { throw it }
        waiting += done
    }

    /** 받던 것을 끝낸다. 오류가 없으면 데이터가 생긴다. */
    fun finishDownload(error: Throwable? = null) {
        val done = waiting.remove()
        if (error == null) modelReady = true
        done(error)
    }

    override fun deleteModel(done: (Throwable?) -> Unit) {
        calls += "deleteModel"
        val error = deleteError
        if (error == null) modelReady = false
        done(error)
    }

    override fun translate(text: String): String {
        translateCalls += text
        threads += Thread.currentThread().name
        return translation(text)
    }

    override fun close() {
        calls += "close"
    }
}
