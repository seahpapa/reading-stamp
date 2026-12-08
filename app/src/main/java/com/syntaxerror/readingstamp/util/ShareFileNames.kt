package com.syntaxerror.readingstamp.util

/**
 * 공유하는 녹음의 파일 이름(추가 설계 5.1). 받는 쪽에서 무슨 녹음인지 알 수 있게 `또박리딩_<날짜>_<제목 앞부분>.m4a`로 짓는다.
 *
 * - 제목에서 파일 이름에 못 쓰는 글자(`\ / : * ? " < > |`)와 제어 문자를 빼고, 앞뒤 공백과 점을 뗀다.
 * - 제목 앞부분은 20자를 넘지 않는 데까지 낱말 단위로 붙인 것이다. 첫 낱말이 20자를 넘으면 그 낱말을 20자에서 자른다.
 *   글자 수는 유니코드 글자(코드 포인트)로 세서, 이모지처럼 두 칸인 글자를 반으로 가르지 않는다.
 * - 자른 뒤에도 끝의 점과 공백을 다시 뗀다. 그래서 이름이 `..m4a`로 끝나지 않는다. 약어의 점처럼 가운데 있는 점은 남는다.
 * - 남은 제목이 비면 `또박리딩_<날짜>.m4a`다.
 * - 날짜에서도 못 쓰는 글자와 제어 문자를 뺀다. 백업에서 온 기록의 날짜가 이상해도 이름이 폴더 경로가 되지 않게 한다.
 *
 * 요약 그림 카드([SummaryCard])도 같은 규칙으로 `또박리딩_<날짜>_<제목 앞부분>_요약.png`(제목이 비면 `또박리딩_<날짜>_요약.png`)로 짓는다.
 */
object ShareFileNames {

    private const val PREFIX = "또박리딩"
    private const val AUDIO_EXTENSION = "m4a"
    private const val CARD_SUFFIX = "_요약"
    private const val CARD_EXTENSION = "png"
    private const val TITLE_MAX_CHARS = 20

    /** 파일 이름에 못 쓰는 글자. 제어 문자는 [clean]이 따로 뺀다. */
    private const val FORBIDDEN = "\\/:*?\"<>|"

    /** 낱말 사이. 줄 바꿈 없는 칸(U+00A0)과 한중일 칸(U+3000) 같은 유니코드 공백도 든다. */
    private val WORD_GAP = Regex("[\\s\\p{Z}]+")

    /** [date](YYYY-MM-DD) 기록의 제목이 [title]인 녹음의 공유 파일 이름. */
    fun audioName(date: String, title: String): String =
        fileName(date, title, suffix = "", extension = AUDIO_EXTENSION)

    /** [date](YYYY-MM-DD) 기록의 제목이 [title]인 요약 그림 카드의 공유 파일 이름. 제목 앞부분은 [audioName]과 같은 규칙으로 짓는다. */
    fun cardName(date: String, title: String): String =
        fileName(date, title, suffix = CARD_SUFFIX, extension = CARD_EXTENSION)

    private fun fileName(date: String, title: String, suffix: String, extension: String): String {
        val head = titleHead(title)
        val day = clean(date)
        return if (head.isEmpty()) "${PREFIX}_$day$suffix.$extension" else "${PREFIX}_${day}_$head$suffix.$extension"
    }

    private fun titleHead(title: String): String {
        val words = clean(title)
            .trim { it.isWhitespace() || it == '.' }
            .split(WORD_GAP)
            .filter { it.isNotEmpty() }
        val first = words.firstOrNull() ?: return ""
        val head = if (first.charCount() > TITLE_MAX_CHARS) {
            first.takeChars(TITLE_MAX_CHARS)
        } else {
            var joined = first
            for (word in words.drop(1)) {
                val longer = "$joined $word"
                if (longer.charCount() > TITLE_MAX_CHARS) break
                joined = longer
            }
            joined
        }
        // 자른 끝이 점이면("Goodnight Moon." 뒤에서 자름) 확장자 앞에 점이 겹친다. 자른 뒤에도 끝의 점과 공백을 뗀다.
        return head.trimEnd { it.isWhitespace() || it == '.' }
    }

    private fun clean(text: String): String = text.filterNot { it in FORBIDDEN || it.isISOControl() }

    /** 글자(코드 포인트) 수. */
    private fun String.charCount(): Int = codePointCount(0, length)

    /** 앞에서부터 글자(코드 포인트) [count]개. */
    private fun String.takeChars(count: Int): String = substring(0, offsetByCodePoints(0, count))
}
