package com.syntaxerror.readingstamp.media

/**
 * ML Kit이 돌려준 텍스트 한 줄과 그 위치(픽셀).
 *
 * ML Kit의 `Text.Line`/`Rect`에 직접 기대지 않고 값만 옮겨 담는다.
 * 그래야 필터·문단 묶기 로직을 안드로이드 없이 JVM 유닛 테스트로 검증할 수 있다.
 */
data class OcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top

    /** 두 줄이 가로로 겹치는 길이(픽셀). 겹치지 않으면 0 이하. */
    fun horizontalOverlap(other: OcrLine): Int =
        minOf(right, other.right) - maxOf(left, other.left)
}

/**
 * 한 장의 사진에서 골라낸 본문.
 *
 * @param paragraphs 채택된 문단들(위 → 아래 순서)
 * @param sentences  [paragraphs]를 문장 단위로 나눈 목록(TTS 재청취 단위)
 * @param totalLines 인식된 전체 줄 수
 * @param keptLines  본문 후보로 남은 줄 수
 */
data class OcrBody(
    val paragraphs: List<String>,
    val sentences: List<String>,
    val totalLines: Int,
    val keptLines: Int
) {
    val droppedLines: Int get() = (totalLines - keptLines).coerceAtLeast(0)
    val isEmpty: Boolean get() = sentences.isEmpty()
}

/**
 * OCR 결과에서 "영어 기사 본문"만 골라내는 후처리 파이프라인.
 *
 * 기존에는 `Text.TextBlock` 단위로 "한글이 있으면 제외"만 봤다. 그런데 ML Kit의 라틴 문자
 * 인식기는 한글을 한글로 돌려주지 않고 `0l`, `94öCH` 같은 깨진 라틴 문자열로 바꿔 버린다.
 * 그래서 한글 검사가 하나도 걸리지 않았고, 단어장·표·세로 캡션이 본문과 뒤섞였다.
 *
 * 이제는 줄(Line) 단위로 내려가 위치까지 함께 보고 다음 순서로 처리한다.
 *
 *  1. [filterLines]        — 글자 구성·방향·길이로 쓰레기 줄 제거
 *  2. [groupIntoParagraphs] — 위치(세로 간격 + 가로 겹침)로 문단 묶기
 *  3. [isProseSentence]     — 문장이 실제 영어 산문인지 점수로 판별
 *
 * 모든 함수는 순수 Kotlin이라 `:app:testDebugUnitTest`에서 그대로 검증한다.
 */
object OcrPostProcessor {

    /** 허용 문자(공백 포함) 밖의 문자는 이 비율까지만 봐준다. */
    const val MAX_JUNK_RATIO = 0.03f

    const val MIN_WORDS_PER_LINE = 2
    const val MIN_CHARS_PER_LINE = 8

    /** 문단으로 묶을 세로 간격 한계 = 중앙값 줄 높이 × 이 값. */
    const val PARAGRAPH_GAP_FACTOR = 0.7f

    const val MIN_VOWEL_WORD_RATIO = 0.8f
    const val MIN_FUNCTION_WORDS = 2
    const val MIN_AVG_WORD_LENGTH = 2.0
    const val MAX_AVG_WORD_LENGTH = 12.0
    const val MIN_WORDS_PER_SENTENCE = 8

    /**
     * 사진 한 장의 모든 줄을 받아 본문만 돌려준다.
     * 채택된 문단이 하나도 없으면 빈 [OcrBody]를 돌려준다(억지로 깨진 문장을 만들지 않는다).
     */
    fun process(lines: List<OcrLine>): OcrBody {
        val kept = filterLines(lines)
        val paragraphs = groupIntoParagraphs(kept)

        val acceptedParagraphs = mutableListOf<String>()
        val sentences = mutableListOf<String>()
        for (paragraph in paragraphs) {
            val text = paragraph
                .joinToString(separator = " ") { it.text.trim() }
                .replace(WHITESPACE, " ")
                .trim()
            if (text.isEmpty()) continue
            val split = splitSentences(text)
            val prose = split.filter(::isProseSentence)
            // 산문 문장이 하나도 없거나, 문단의 절반 이상이 산문이 아니면 본문이 아니다.
            // (본문 끝에 "Word Tips" 같은 라벨이 붙어도 기사 문장을 잃지 않게 문장 단위로 거른다)
            if (prose.isEmpty() || prose.size * 2 < split.size) continue
            acceptedParagraphs += prose.joinToString(" ")
            sentences += prose
        }

        return OcrBody(
            paragraphs = acceptedParagraphs,
            sentences = sentences,
            totalLines = lines.size,
            keptLines = kept.size
        )
    }

    // ------------------------------------------------------------ 1. 줄 거르기

    /** 본문 후보가 될 수 있는 줄만 남긴다. */
    fun filterLines(lines: List<OcrLine>): List<OcrLine> = lines.filter(::isBodyCandidateLine)

    /**
     * 한 줄이 본문 후보인지 판단한다.
     *
     * - 세로쓰기(높이 > 너비) 탈락 → 사진 왼쪽 세로 캡션 제거
     * - 한글·한자·일본어 등 다른 문자권 탈락 → 단어장의 한글 뜻
     * - 허용 문자 밖의 문자(/, \, |, °, ~, #, {, }, =, Ä, Ö …)가 3% 초과면 탈락
     *   → `0l / spin (40129) 2\C` 같은 깨진 줄 제거
     * - 단어 2개 미만 또는 8자 미만 탈락 → `Aha!`, `LEVEL`, 표 머리글
     */
    fun isBodyCandidateLine(line: OcrLine): Boolean {
        if (line.width <= 0 || line.height <= 0) return false
        if (line.height > line.width) return false

        val text = normalizeTypography(line.text).replace(WHITESPACE, " ").trim()
        if (text.length < MIN_CHARS_PER_LINE) return false
        if (containsOtherScript(text)) return false

        val junk = text.count { !isAllowedChar(it) }
        if (junk.toFloat() / text.length > MAX_JUNK_RATIO) return false

        // 한 토큰이라도 OCR 잡음(기호·영숫자 뒤섞임·모음 없는 자음 덩어리)이면 줄 전체를 버린다.
        if (text.split(' ').any(::isNoisyToken)) return false

        return countWords(text) >= MIN_WORDS_PER_LINE
    }

    /**
     * 한 토큰이 OCR 잡음인지 판단한다.
     *
     * - 허용되지 않은 기호가 안에 있음: `2\C`, `7|`, `=(GR)`, `94öCH`
     * - 영문과 숫자가 뒤섞임: `40OA`, `9oct` (단 `3D`, `B2`, `2nd` 같은 짧은 표기는 허용)
     * - 모음 없이 자음·대문자만 이어진 4자 이상 조각: `LHHLHCH`
     * 앞뒤 문장부호(`home!`, `(Photo)`)와 하이픈·어깨점이 들어간 단어(`air-filled`, `don't`)는 잡음이 아니다.
     */
    fun isNoisyToken(raw: String): Boolean {
        val token = raw.trim(*TOKEN_EDGE_PUNCT)
        if (token.isEmpty()) return false

        val hasBadChar = token.any { char ->
            // 하이픈·어깨점·마침점·쉼표는 단어 안에 있어도 정상이다(U.S., e.g., 3,000, air-filled).
            (!char.isLetterOrDigit() && char !in TOKEN_INNER_PUNCT) || char.code > 0x7E
        }
        if (hasBadChar) return true

        val letters = token.count { it.isLetter() }
        val digits = token.count { it.isDigit() }
        if (letters > 0 && digits > 0) {
            if (token.length >= 4 || digits > 1) return true
        }
        if (digits == 0 && token.length >= 4 && token.none { it.lowercaseChar() in VOWELS }) {
            return true
        }
        return false
    }

    // ------------------------------------------------------------ 2. 문단 묶기

    /**
     * 남은 줄을 위 → 아래로 훑으며 문단으로 묶는다.
     *
     * 앞 줄과의 세로 간격이 (남은 줄 높이 중앙값 × 0.7) 이내이고 가로로 겹치면 같은 문단이다.
     * 기사 본문이 사진을 감싸며 첫 줄만 오른쪽에서 시작해도, 아래 넓은 줄과 가로로 겹치므로
     * 한 문단으로 이어진다.
     */
    fun groupIntoParagraphs(lines: List<OcrLine>): List<List<OcrLine>> {
        if (lines.isEmpty()) return emptyList()

        val sorted = lines.sortedWith(compareBy({ it.top }, { it.left }))
        val medianHeight = median(sorted.map { it.height }.sorted()).toFloat()
        val maxGap = medianHeight * PARAGRAPH_GAP_FACTOR

        val paragraphs = mutableListOf<MutableList<OcrLine>>()
        for (line in sorted) {
            val current = paragraphs.lastOrNull()
            val previous = current?.lastOrNull()
            val gap = if (previous != null) line.top - previous.bottom else Int.MAX_VALUE
            val sameParagraph =
                previous != null &&
                    gap <= maxGap &&
                    // 위로 거슬러 올라가는 이상한 겹침은 같은 문단으로 보지 않는다.
                    gap >= -medianHeight &&
                    line.horizontalOverlap(previous) > 0

            if (sameParagraph) current!!.add(line) else paragraphs.add(mutableListOf(line))
        }
        return paragraphs.map { it.toList() }
    }

    // ------------------------------------------------------------ 3. 문장 판별

    /** 문단 텍스트를 문장 단위로 나눈다(`! ? .` 뒤 공백 기준). */
    fun splitSentences(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        return text
            .replace("\r", "")
            .split(SENTENCE_BOUNDARY)
            .map { it.replace(WHITESPACE, " ").trim() }
            .filter { it.isNotEmpty() }
    }

    /**
     * 문장 하나가 "영어 산문"인지 판별한다. 아래를 모두 통과해야 한다.
     *
     * - 8단어 이상
     * - 모음(a,e,i,o,u,y)이 있는 단어 비율 80% 이상 → `LHHLHCH` 같은 깨진 문자열 방어
     * - 기능어(the, a, is, to, of, and, in, it, that …) 2종 이상
     * - 평균 단어 길이 2~12자
     * (덧붙여, 4자 이상인데 모음이 하나도 없는 단어가 있으면 탈락 — 기사에 흔한
     *  짧은 약어는 통과시키면서 OCR 잡음만 걸러내기 위한 보조 조건이다.)
     */
    fun isProseSentence(sentence: String): Boolean {
        val text = normalizeTypography(sentence).replace(WHITESPACE, " ").trim()
        val words = splitWords(text)
        if (words.size < MIN_WORDS_PER_SENTENCE) return false

        val vowelWords = words.count { word -> word.any { it in VOWELS } }
        if (vowelWords.toFloat() / words.size < MIN_VOWEL_WORD_RATIO) return false

        if (words.any { it.length >= 4 && it.none { char -> char in VOWELS } }) return false
        if (text.split(' ').any(::isNoisyToken)) return false

        val functionWords = words.asSequence().filter { it in FUNCTION_WORDS }.toSet().size
        if (functionWords < MIN_FUNCTION_WORDS) return false

        val averageLength = words.sumOf { it.length }.toFloat() / words.size
        return averageLength in MIN_AVG_WORD_LENGTH..MAX_AVG_WORD_LENGTH
    }

    // ------------------------------------------------------------ 내부 도우미

    /** 비교용 단어 목록: 소문자로 바꾸고 앞뒤 문장부호를 떼어 낸다. */
    fun splitWords(sentence: String): List<String> = sentence
        .replace(WHITESPACE, " ")
        .trim()
        .split(' ')
        .map { it.lowercase().trim { char -> !char.isLetterOrDigit() } }
        .filter { it.isNotEmpty() }

    /** 인쇄물에서 흔한 활자체 문장부호를 검사용 ASCII로 바꾼다. */
    fun normalizeTypography(text: String): String = buildString(text.length) {
        for (char in text) {
            append(
                when (char) {
                    '\u2018', '\u2019', '\u201B', '\u2032' -> '\''
                    '\u201C', '\u201D', '\u201F', '\u2033' -> '"'
                    '\u2010', '\u2011', '\u2012', '\u2013', '\u2014', '\u2015', '\u2212' -> '-'
                    '\u00A0', '\u2007', '\u202F', '\u2009', '\u200A', '\t' -> ' '
                    else -> char
                }
            )
        }
    }

    /** 허용 문자 집합: 영문·숫자와 일반 문장부호. */
    fun isAllowedChar(char: Char): Boolean = when (char) {
        in 'a'..'z', in 'A'..'Z', in '0'..'9', ' ' -> true
        '.', ',', '!', '?', '\'', '"', '(', ')', '-', ';', ':', '&', '%', '$' -> true
        else -> false
    }

    /** 한글·한자·일본어(가나) 등 다른 문자권이 섞였는지. */
    fun containsOtherScript(text: String): Boolean = text.any { char ->
        val code = char.code
        code in 0x1100..0x11FF ||   // 한글 자모
            code in 0x3130..0x318F || // 한글 호환 자모
            code in 0xAC00..0xD7AF || // 한글 음절
            code in 0x2E80..0x2FFF || // CJK 부수
            code in 0x3000..0x303F || // CJK 문장부호
            code in 0x3040..0x30FF || // 히라가나·가타카나
            code in 0x3400..0x4DBF || // CJK 확장 A
            code in 0x4E00..0x9FFF || // CJK 통합 한자
            code in 0xF900..0xFAFF    // CJK 호환 한자
    }

    private fun countWords(text: String): Int =
        text.split(' ').count { word -> word.any(Char::isLetterOrDigit) }

    private fun median(sorted: List<Int>): Int {
        if (sorted.isEmpty()) return 0
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[middle]
        } else {
            (sorted[middle - 1] + sorted[middle]) / 2
        }
    }

    private val WHITESPACE = Regex("\\s+")

    /** 토큰 앞뒤에 붙는 문장부호. 이것만 떼고 안쪽 기호는 잡음으로 본다. */
    private val TOKEN_EDGE_PUNCT = charArrayOf(
        '.', ',', '!', '?', ';', ':', '\'', '"', '(', ')',
        '\u2018', '\u2019', '\u201C', '\u201D'
    )

    /** 단어 안에 와도 되는 문장부호. */
    private val TOKEN_INNER_PUNCT = setOf('-', '\'', '.', ',')

    /** `! ? .` 뒤의 공백에서 문장을 끊는다(소수점·약어는 그대로 둔다). */
    private val SENTENCE_BOUNDARY = Regex("(?<=[.!?])\\s+")

    private val VOWELS = setOf('a', 'e', 'i', 'o', 'u', 'y')

    private val FUNCTION_WORDS = setOf(
        "the", "a", "an", "is", "are", "was", "were", "be", "been", "to", "of", "and", "in",
        "it", "that", "this", "these", "those", "with", "for", "from", "on", "at", "by", "as",
        "but", "or", "its", "he", "she", "they", "his", "her", "their", "them", "we", "our",
        "you", "have", "has", "had", "can", "could", "will", "would", "do", "does", "did",
        "not", "if", "when", "then", "there", "so", "than", "into", "about", "after", "before",
        "more", "most", "some", "all", "also", "only", "just", "up", "down", "out", "very"
    )
}
