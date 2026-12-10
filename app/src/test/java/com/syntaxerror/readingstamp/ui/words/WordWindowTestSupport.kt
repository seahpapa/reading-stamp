package com.syntaxerror.readingstamp.ui.words

import com.syntaxerror.readingstamp.media.recording.RecorderHub
import com.syntaxerror.readingstamp.media.recording.RecorderTestApp
import com.syntaxerror.readingstamp.media.recording.TakeStore
import com.syntaxerror.readingstamp.translate.ModelState
import com.syntaxerror.readingstamp.translate.TranslationEngine
import com.syntaxerror.readingstamp.translate.WordTranslator
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/*
 * 단어 창을 그리는 화면 시험(화면을 다시 만들어도 창이 남는지, 1.3.4)이 함께 쓰는 도구. ML Kit는 기기에서만 돌아서 번역은 가짜
 * 엔진이 하고, 원어민 읽기 전에 녹음을 멈추는 도우미가 찾는 녹음 허브는 녹음 없이 달기만 한다.
 */

/** 번역 데이터가 늘 있는 가짜 엔진. "spider"는 "거미"로, 그 밖의 글은 "번역:글"로 번역한다. 번역을 부탁받은 글을 [translateCalls]에 적는다. */
internal class FakeTranslationEngine : TranslationEngine {

    val translateCalls: MutableList<String> = mutableListOf()

    override fun isModelReady(): Boolean = true

    override fun downloadModel(done: (Throwable?) -> Unit) = done(null)

    override fun deleteModel(done: (Throwable?) -> Unit) = done(null)

    override fun translate(text: String): String {
        translateCalls += text
        return if (text == "spider") "거미" else "번역:$text"
    }

    override fun close() = Unit
}

/**
 * 번역 데이터 확인까지 끝나 있는(Ready) 번역기. 일하는 줄기와 엔진 호출을 시험 스레드에서 바로 돌려서, 창이 열리면 뜻이 곧바로 나온다.
 */
internal fun readyTranslator(engine: TranslationEngine = FakeTranslationEngine()): WordTranslator {
    val translator = WordTranslator(engine, io = Dispatchers.Unconfined, scope = CoroutineScope(Dispatchers.Unconfined))
    translator.refresh()
    check(translator.state.value == ModelState.Ready) { "번역 데이터 확인이 끝나지 않았다: ${translator.state.value}" }
    return translator
}

/**
 * [RecorderTestApp]을 앱으로 쓰는 시험에서 녹음 허브를 단다. 원어민 읽기 전에 녹음을 멈추는 도우미
 * ([com.syntaxerror.readingstamp.ui.components.rememberPauseRecordingForSpeech])가 앱에서 허브를 찾는다. 녹음은 하지 않는다.
 */
internal fun RecorderTestApp.installRecorderHub() {
    recorder = RecorderHub(this, TakeStore(File(filesDir, "takes")), liveAudioNames = { emptySet() })
}
