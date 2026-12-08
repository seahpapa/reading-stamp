package com.syntaxerror.readingstamp.data.model

import java.text.Normalizer
import java.util.Locale

/**
 * 같은 책을 찾는 열쇠. 대소문자·띄어쓰기·문장부호를 없애 "The Little Fox"와 "the  little fox!"가
 * 같은 책이 되게 한다. 숫자는 남겨서 시리즈의 다른 권은 다른 책으로 둔다.
 * 먼저 NFKC로 맞춰 전각 글자와 자모로 풀어 쓴 한글도 같게 본다.
 */
object TitleKey {

    fun normalize(title: String): String =
        Normalizer.normalize(title, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .filter { it.isLetterOrDigit() }
}
