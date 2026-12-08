package com.syntaxerror.readingstamp.translate

import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.MlKitException
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit

/**
 * ML Kit 기기 번역(`com.google.mlkit:translate`)을 [TranslationEngine]에 맞춘 얇은 어댑터. 영어 → 한국어 하나뿐이다.
 * 판단(차례·캐시·상태·안내)은 하지 않고 [WordTranslator]가 한다. 기기에서만 돌아서 JVM 시험이 없고 에뮬레이터 확인으로 본다.
 *
 * - 모델: 영어는 ML Kit에 들어 있어서 받지 않고, 한국어 모델(약 40MB)만 [RemoteModelManager]로 확인·받기·지운다. 어느 망에서나
 *   받는다(안내 글에 크기를 적는다). 받기는 ML Kit가 구글 서버에서 하고 번역할 글은 기기 밖으로 나가지 않는다.
 *   받기는 안드로이드 다운로드 관리자가 쥔다. 연결이 끊기면 요청을 멈춰 두었다가 연결이 돌아오면 저절로 끝내고, 그동안 [done]은
 *   오지 않는다. [downloadModel]을 다시 걸면 같은 받기에 붙고 이미 끝났으면 바로 끝난다(에뮬레이터에서 본 대로).
 * - 막는 호출(`Tasks.await`)은 메인 스레드에서 부르면 던진다. [WordTranslator]가 IO 스레드에서만 부른다.
 * - 번역기는 하나만 쥐고([close]에서 닫는다) 처음 번역할 때 만든다. 첫 번역은 모델을 읽어서 오래 걸릴 수 있어 60초까지, 그 뒤는
 *   10초까지 기다린다.
 * - 네이티브 라이브러리(libtranslate_jni)가 없는 기기(x86 에뮬레이터 등)는 [isModelReady]·[downloadModel]에서
 *   [TranslationUnavailableException]이 된다. ML Kit는 첫 번역 때에야 라이브러리를 읽어서, 모델을 받기 전에 미리 읽어 본다.
 */
class MlKitTranslationEngine : TranslationEngine {

    /** 쥐고 있는 영어 → 한국어 번역기. 처음 번역할 때 만들고 [close]에서 닫는다. 번역·닫기는 [WordTranslator]가 한 번에 하나씩 부른다. */
    private var translator: Translator? = null

    /** 지금 번역기가 한 번이라도 번역했는지(모델을 읽었는지). */
    private var warm = false

    @Volatile
    private var nativeLoaded = false

    override fun isModelReady(): Boolean {
        loadNative()
        return Tasks.await(RemoteModelManager.getInstance().isModelDownloaded(koreanModel()), CHECK_TIMEOUT_S, TimeUnit.SECONDS)
    }

    override fun downloadModel(done: (Throwable?) -> Unit) {
        loadNative()
        RemoteModelManager.getInstance()
            .download(koreanModel(), DownloadConditions.Builder().build())
            .addOnCompleteListener { done(report(it)) }
    }

    override fun deleteModel(done: (Throwable?) -> Unit) {
        RemoteModelManager.getInstance()
            .deleteDownloadedModel(koreanModel())
            .addOnCompleteListener { done(report(it)) }
    }

    override fun translate(text: String): String {
        val current = translator ?: newTranslator().also {
            translator = it
            warm = false
        }
        val timeoutS = if (warm) TRANSLATE_TIMEOUT_S else FIRST_TRANSLATE_TIMEOUT_S
        val korean = Tasks.await(current.translate(text), timeoutS, TimeUnit.SECONDS)
        warm = true
        return korean
    }

    override fun close() {
        translator?.close()
        translator = null
        warm = false
    }

    private fun newTranslator(): Translator = Translation.getClient(
        TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.KOREAN)
            .build()
    )

    private fun koreanModel(): TranslateRemoteModel = TranslateRemoteModel.Builder(TranslateLanguage.KOREAN).build()

    /**
     * 끝난 작업을 [TranslationEngine]이 받는 오류로 바꾼다(성공이면 null). 인터넷 문제(ML Kit의 NETWORK_ISSUE)는 [IOException]으로 바꿔
     * [WordTranslator.classify]가 '연결이 없거나 막힘'으로 알아보게 한다.
     */
    private fun report(task: Task<Void>): Throwable? {
        if (task.isSuccessful) return null
        val error = task.exception ?: return CancellationException("번역 데이터 작업이 취소됨")
        return if (error is MlKitException && error.errorCode == MlKitException.NETWORK_ISSUE) IOException(error.message, error) else error
    }

    /** ML Kit와 같은 네이티브 라이브러리를 먼저 읽어 본다(두 번 읽어도 한 번이다). 없는 기기는 [TranslationUnavailableException]. */
    private fun loadNative() {
        if (nativeLoaded) return
        try {
            System.loadLibrary("translate_jni")
        } catch (e: UnsatisfiedLinkError) {
            throw TranslationUnavailableException("번역 라이브러리(translate_jni)를 읽을 수 없다").also { it.initCause(e) }
        }
        nativeLoaded = true
    }

    private companion object {
        /** 모델이 있는지 보는 시간(초). */
        const val CHECK_TIMEOUT_S = 10L

        /** 번역 한 번을 기다리는 시간(초). */
        const val TRANSLATE_TIMEOUT_S = 10L

        /** 새 번역기의 첫 번역(모델 읽기 포함)을 기다리는 시간(초). */
        const val FIRST_TRANSLATE_TIMEOUT_S = 60L
    }
}
