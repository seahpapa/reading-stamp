package com.syntaxerror.readingstamp.ui.words

/**
 * 문장을 누를 수 있는 단어 토막으로 나누고, 누른 단어를 정리한다(추가 설계 5.4).
 *
 * 토막은 빈칸으로 나눈 글 한 덩이와 그 뒤의 빈칸이다. 토막을 차례로 이으면 원래 문장이 된다(문장 앞의 빈칸만 빠진다).
 * 단어 창, 찾아본 단어, 사전 주소는 모두 정리한 단어([normalize])를 쓴다.
 */
object WordTokens {

    /** [text]는 화면에 그대로 보일 토막(뒤의 빈칸 포함), [word]는 누를 수 있으면 정리한 단어, 없으면 null이다. */
    data class Token(val text: String, val word: String?)

    /** [sentence]를 토막으로 나누고 토막마다 정리한 단어를 붙인다. */
    fun split(sentence: String): List<Token> =
        CHUNK.findAll(sentence).map { Token(it.value, normalize(it.value)) }.toList()

    /**
     * 단어 정리: 앞뒤의 글자·숫자가 아닌 문자(문장부호, 따옴표, 빈칸)를 떼고 소문자로 바꾼다. 안쪽의 아포스트로피와 붙임표는
     * 둔다(it's, well-known). 인쇄체 아포스트로피(’ ‘)는 곧은 아포스트로피로 바꿔, 신문에서 누른 it’s와 단어 찾기에서 친
     * it's가 같은 단어가 되게 한다. 영어 글자가 하나도 없으면(숫자, 기호, 한글) 누를 단어가 아니므로 null이다.
     */
    fun normalize(raw: String): String? {
        val core = raw.trim { !it.isLetterOrDigit() }
        if (core.none { it in 'a'..'z' || it in 'A'..'Z' }) return null
        return core.replace('\u2019', '\'').replace('\u2018', '\'').lowercase()
    }

    private val CHUNK = Regex("""\S+\s*""")
}
