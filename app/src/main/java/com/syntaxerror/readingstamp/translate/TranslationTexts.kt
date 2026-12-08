package com.syntaxerror.readingstamp.translate

/**
 * 번역에 쓰는 글 다듬기(단어 정리, 문장 나누기·자르기)와 화면에 보일 안내 글. 모두 순수 규칙이라 JVM에서 시험한다.
 * 안내 글은 아이가 읽으므로 짧고 쉬운 한국어로 쓴다.
 */
object TranslationTexts {

    /** 한 번에 번역하는 문장의 최대 길이(글자 수). 더 길면 [clip]이 앞부분만 남긴다. */
    const val MAX_SENTENCE_CHARS = 1000

    /** 번역하다 오류가 났을 때의 안내. */
    const val TRANSLATE_FAILED = "번역하지 못했어요"

    /** 이 기기에서는 번역을 쓸 수 없을 때의 안내. */
    const val UNAVAILABLE = "이 기기에서는 번역을 쓸 수 없어요"

    /** 번역할 글(영어 글자)이 하나도 없을 때의 안내. */
    const val NOTHING_TO_TRANSLATE = "번역할 글이 없어요"

    private const val DOWNLOADING = "한국어 번역 데이터를 받고 있어요 (약 40MB, 한 번만)"
    private const val OFFLINE_OR_BLOCKED = "인터넷에 연결되면 번역 데이터를 한 번 받아요"
    private const val DOWNLOAD_FAILED = "번역 데이터를 받지 못했어요"

    /**
     * 문장 끝: `. ! ?`(이어진 것도)와 바로 뒤의 닫는 따옴표·괄호. 뒤에 빈칸이 와야 한다(3.5, U.S.A 안의 점은 문장 끝이 아니다).
     * 글 맨 끝의 문장 끝은 뒤에 빈칸이 없어도 마지막 문장을 닫을 뿐이라 나눌 곳이 아니다.
     */
    private val SENTENCE_END = Regex("""[.!?]+["'”’)\]]*(?=\s)""")

    /**
     * 번역할 단어 정리: 앞뒤의 글자·숫자가 아닌 문자(빈칸, 따옴표, 문장부호)를 떼고 안쪽의 아포스트로피와 붙임표는 둔다(don't,
     * well-known). 소문자로 바꾸지 않는다. 번역기가 고유명사(Paris)와 보통 단어를 구분하게 하려는 것이다. 인쇄체 아포스트로피(’ ‘)는
     * 곧은 것으로 바꿔, 신문에서 누른 It’s와 단어 찾기에서 친 It's가 같은 글이 되게 한다.
     * 영어 글자가 하나도 없으면(숫자, 기호, 한글) 번역할 단어가 아니라서 빈 문자열이다(누를 수 있는 단어를 정하는 WordTokens와 같은 기준).
     */
    fun cleanWord(raw: String): String {
        val core = raw.trim { !it.isLetterOrDigit() }
        if (core.none { it in 'a'..'z' || it in 'A'..'Z' }) return ""
        return core.replace('’', '\'').replace('‘', '\'')
    }

    /**
     * [text]를 문장으로 나눈다. 문장 끝(`. ! ?`와 바로 뒤의 닫는 따옴표·괄호) 다음 빈칸에서 나눈다. `3.5`, `U.S.A`처럼 점 뒤에 빈칸이
     * 없으면 나누지 않는다. 각 문장은 앞뒤 빈칸을 뗀다. 빈 글이면 빈 목록이다.
     */
    fun splitSentences(text: String): List<String> {
        val sentences = mutableListOf<String>()
        var start = 0
        for (end in sentenceEnds(text)) {
            sentences += text.substring(start, end)
            start = end
        }
        sentences += text.substring(start)
        return sentences.map { it.trim() }.filter { it.isNotEmpty() }
    }

    /**
     * 한 번에 번역할 문장으로 자른다. 앞뒤 빈칸을 떼고, [MAX_SENTENCE_CHARS]자를 넘으면 그 안의 마지막 문장 끝까지만 남긴다.
     * 그 안에 문장 끝이 없으면(첫 문장부터 넘는다) 글자 수로 자른다.
     */
    fun clip(sentence: String): String {
        val text = sentence.trim()
        if (text.length <= MAX_SENTENCE_CHARS) return text
        val end = sentenceEnds(text).takeWhile { it <= MAX_SENTENCE_CHARS }.lastOrNull()
        return if (end != null) text.substring(0, end) else text.take(MAX_SENTENCE_CHARS)
    }

    /** 번역 데이터 [state]를 화면에 알릴 안내 글. 알릴 것이 없는 상태(Unknown, Checking, Missing, Ready)는 null이다. */
    fun message(state: ModelState): String? = when (state) {
        ModelState.Downloading -> DOWNLOADING
        is ModelState.Failed -> when (state.reason) {
            Failure.OFFLINE_OR_BLOCKED -> OFFLINE_OR_BLOCKED
            Failure.OTHER -> DOWNLOAD_FAILED
        }
        ModelState.Unavailable -> UNAVAILABLE
        ModelState.Unknown, ModelState.Checking, ModelState.Missing, ModelState.Ready -> null
    }

    /** [text] 안의 문장 끝 자리: 문장 끝 글자들의 바로 다음 위치(나누는 자리)를 앞에서부터. */
    private fun sentenceEnds(text: String): Sequence<Int> = SENTENCE_END.findAll(text).map { it.range.last + 1 }
}
