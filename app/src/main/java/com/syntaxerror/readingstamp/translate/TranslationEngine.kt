package com.syntaxerror.readingstamp.translate

/**
 * 기기 안 번역기와의 이음매(영어 → 한국어 하나뿐). 판단(차례·캐시·상태·안내 글)은 모두 [WordTranslator]가 하고, 이 뒤의 것(ML Kit)은
 * 부르는 대로 하기만 한다. 그래서 규칙은 가짜 엔진으로 JVM에서 시험하고, 진짜 엔진은 기기에서만 본다.
 *
 * - [isModelReady]·[translate]는 스레드를 막으므로 백그라운드(IO) 스레드에서만 부른다([WordTranslator]가 그렇게 부른다).
 * - [downloadModel]·[deleteModel]은 막지 않고, 끝나면 [done]으로 알린다(성공은 null, 실패는 그 오류). [done]은 어느 스레드에서
 *   불려도 되고 꼭 한 번 부른다.
 * - [downloadModel]은 이미 도는 받기가 있으면 새로 받지 않고 거기에 붙어서 끝나면 알린다(이미 끝났으면 바로 알린다). 시스템이 쥔
 *   받기는 연결이 끊겨도 살아 있어서, [WordTranslator]는 연결이 오래 끊기거나 너무 오래 걸리면 기다리기를 그만두고 나중에 다시 걸
 *   수 있다. 그만두기 전에 건 받기의 [done]이 그 뒤에 와도 받는다(받았다는 알림은 상태를 Ready로 바꾼다).
 * - 인터넷 문제로 받지 못한 것은 [java.io.IOException] 계열로 알린다. [WordTranslator.classify]가 그것으로 '연결이 없거나 막힘'을
 *   알아본다.
 * - 이 기기에서 번역을 쓸 수 없으면(네이티브 라이브러리가 없는 기기 등) [isModelReady]가 [TranslationUnavailableException]을 던지고,
 *   [downloadModel]은 던지거나 [done]으로 알린다.
 */
interface TranslationEngine {

    /** 한국어 번역 데이터가 기기에 있는지. 막는다. */
    fun isModelReady(): Boolean

    /** 한국어 번역 데이터를 받는다(약 40MB, 어느 망에서나). 이미 있으면 바로 끝나고, 이미 받는 중이면 그 받기에 붙는다. */
    fun downloadModel(done: (Throwable?) -> Unit)

    /** 받은 번역 데이터를 지운다. */
    fun deleteModel(done: (Throwable?) -> Unit)

    /** [text]를 영어에서 한국어로 번역한다. 막는다. 데이터가 없거나 번역하지 못하면 던진다. */
    fun translate(text: String): String

    /** 쥐고 있는 번역기를 닫아 메모리를 돌려준다. 다음 [translate]가 다시 연다. */
    fun close()
}

/** 이 기기에서는 번역을 쓸 수 없다(번역 라이브러리의 네이티브 부분이 없는 기기 등). 다시 해 봐도 같다. */
class TranslationUnavailableException(message: String) : Exception(message)
