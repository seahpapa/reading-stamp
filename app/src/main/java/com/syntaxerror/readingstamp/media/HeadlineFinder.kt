package com.syntaxerror.readingstamp.media

/**
 * 글씨 크기로 쪽의 제목과 본문이 아닌 줄을 찾는다(추가 설계 5.2·5.3).
 *
 * 기준은 본문 줄 높이 = 그 모드의 줄 걸러내기([OcrPostProcessor.filterLines])를 통과한 가로 줄들의 높이를 글자 수로 무게를 달아
 * 구한 중앙값이다([medianHeight]).
 * - 큰 줄: 가로 줄(폭 ≥ 높이)이고 영어 글자가 있고 높이가 기준의 [LARGE_RATIO]배 이상 — 제목·소제목.
 * - 작은 줄: 높이가 기준의 [SMALL_RATIO]배 미만 — 사진 설명·출처·쪽 머리글. 다만 바로 위 줄이 문장을 끝내지 않았으면 본문이고,
 *   바로 위 줄이 없으면 위로도 아래로도 튀어나온 글자가 있는 줄만 작은 줄로 본다([isShortBox], [isSmall]).
 *
 * 기준이 중앙값이라 글씨 크기가 고른 쪽(그림책)에는 큰 줄도 작은 줄도 없다. [OcrPostProcessor.process]는 큰 줄과 작은 줄을
 * 본문 후보에서 뺀다. 숫자는 아이가 읽는 영어 신문 The Kids Times 한 쪽(OcrPostProcessorTest의 시험 자료)에 맞춘 잠정값이고,
 * 실제 사진으로 작업 15에서 다시 맞춘다.
 */
object HeadlineFinder {

    const val LARGE_RATIO = 1.4
    const val SMALL_RATIO = 0.75

    /**
     * 글씨 크기로 줄을 빼려면 보통 크기 줄([isBodySize])이 이만큼은 있어야 한다(R40). 그보다 적으면(큰 제목 한 줄과 본문 한 줄뿐인
     * 그림책 쪽처럼) 중앙값이 본문 높이를 대표하지 못한다.
     */
    const val MIN_BODY_SIZE_LINES = 3

    /** 제목 둘째 줄부터: 앞 줄과의 세로 간격 한계 = 앞 줄 높이 × 이 값. */
    private const val HEADLINE_GAP_FACTOR = 0.7

    /** 제목 후보는 제목 칸과 같은 60자에서 자른다. */
    private const val MAX_TITLE_LENGTH = 60

    /** 작은 글씨 높이(x-height) 위로 튀어나온 소문자. 대문자와 숫자도 위로 튀어나온다([isSmall]). */
    private const val ASCENDERS = "bdfhklt"

    /** 작은 글씨 높이(x-height) 아래로 튀어나온 소문자([isSmall]). */
    private const val DESCENDERS = "gjpqy"

    /** 신문 이름. 이 이름이 든 큰 줄(1면 맨 위의 신문 이름)은 제목 후보가 아니다([isMasthead]). */
    private const val MASTHEAD_NAME = "kids times"

    private val WHITESPACE = Regex("\\s+")

    /** 그 모드의 줄 걸러내기를 통과한 가로 줄들의 높이 중앙값(글자 수 가중, [medianHeight]). 그런 줄이 없으면 null. */
    fun medianBodyHeight(lines: List<OcrLine>, profile: OcrProfile): Int? =
        medianHeight(OcrPostProcessor.filterLines(lines, profile))

    /**
     * 쪽의 제목 줄: 가장 위(top이 가장 작은) 큰 줄 하나, 그리고 그 바로 아래로 같은 블록에서 이어지는 큰 줄(세로 간격 ≤
     * 앞 줄 높이 × 0.7, 가로로 겹친다)을 차례로 붙인다. 신문 이름 줄([isMasthead])은 건너뛰므로, 1면 맨 위에 큰 신문 이름이
     * 있으면 그 아래의 큰 줄에서 시작한다. 큰 줄이 없으면 빈 목록.
     */
    fun headline(lines: List<OcrLine>, profile: OcrProfile): List<OcrLine> {
        val median = medianBodyHeight(lines, profile) ?: return emptyList()
        val large = lines.filter { isLarge(it, median) && !isMasthead(it) }.sortedWith(compareBy({ it.top }, { it.left }))
        val first = large.firstOrNull() ?: return emptyList()
        val headline = mutableListOf(first)
        while (true) {
            val previous = headline.last()
            headline += large.firstOrNull { it.block == first.block && continuesBelow(previous, it) } ?: break
        }
        return headline
    }

    /**
     * [headline] 줄의 글자를 줄마다 빈칸을 정리해(겹친 빈칸과 줄바꿈은 빈칸 하나로) 공백 하나로 이은 제목 전체. 자르지 않는다. 제목 줄이
     * 없으면 null. 원어민 먼저 듣기가 첫 문장으로 읽어 주는 제목이다([ExtractedText.withTitleSentence]). 제목 칸에 넣는 후보는 이것을
     * 60자에서 자른 [titleOf]다.
     */
    fun fullTitleOf(lines: List<OcrLine>, profile: OcrProfile): String? =
        headline(lines, profile)
            .joinToString(" ") { it.text.replace(WHITESPACE, " ").trim() }
            .takeIf { it.isNotEmpty() }

    /** [fullTitleOf]를 제목 칸과 같은 60자에서 자르고 끝에 남은 빈칸은 뗀 제목 후보. 제목 줄이 없으면 null. */
    fun titleOf(lines: List<OcrLine>, profile: OcrProfile): String? =
        fullTitleOf(lines, profile)
            ?.take(MAX_TITLE_LENGTH)
            ?.trimEnd()
            ?.takeIf { it.isNotEmpty() }

    /** 큰 줄: 가로 줄이고 영어 글자가 있고 높이가 기준([median])의 [LARGE_RATIO]배 이상. */
    internal fun isLarge(line: OcrLine, median: Int): Boolean =
        line.width >= line.height && line.text.any(::isEnglishLetter) && line.height >= LARGE_RATIO * median

    /**
     * 상자가 낮은 줄: 높이가 기준([median])의 [SMALL_RATIO]배 미만. 뺄지는 [OcrPostProcessor.process]가 바로 위 줄을 보고 정한다
     * (R38d·R38e): 바로 위 줄이 문장을 끝내지 않았으면 남기고, 끝냈는데 이 줄이 대문자로 새로 시작하는 산문 아닌 줄이면 빼고,
     * 그 밖에는 [isSmall]로 정한다.
     */
    internal fun isShortBox(line: OcrLine, median: Int): Boolean = line.height < SMALL_RATIO * median

    /**
     * 작은 줄: 상자가 낮고([isShortBox]), 작은 글씨 높이 위로 튀어나온 글자(b d f h k l t, 대문자, 숫자)와 아래로 튀어나온
     * 글자(g j p q y)가 둘 다 있다(R38b). ML Kit은 글자가 차지한 높이만큼만 상자를 잡으므로, 한쪽으로만 튀어나오거나("away.",
     * "home.", "I.") 튀어나온 글자가 없는("ocean.") 짧은 줄은 본문 글씨여도 낮게 나온다. 그런 줄은 작은 줄로 보지 않는다.
     * 바로 위 줄이 정하지 못한 낮은 줄에만 쓴다(R38d·R38e).
     */
    internal fun isSmall(line: OcrLine, median: Int): Boolean =
        isShortBox(line, median) && line.text.any(::reachesAbove) && line.text.any(::reachesBelow)

    /** 보통 크기 줄: 높이가 기준([median])의 [SMALL_RATIO]배 이상 [LARGE_RATIO]배 미만(R40). 글자 모양은 보지 않는다. */
    internal fun isBodySize(line: OcrLine, median: Int): Boolean =
        line.height >= SMALL_RATIO * median && line.height < LARGE_RATIO * median

    /**
     * 줄 높이의 글자 수 가중 중앙값(R41): 줄마다 글자·숫자 수만큼 센 높이를 낮은 것부터 늘어놓은 가운데 값이다. 무게가 꼭
     * 절반에서 나뉘면 그 줄과 다음 줄 높이의 평균이다(무게가 모두 같으면 보통 중앙값과 같다). 제목·라벨은 짧고 본문 줄은 길어,
     * 제목 줄이 많아 위로 끌거나 작은 라벨이 많아 아래로 끌어도 기준은 본문 높이에 머문다. 줄이 없으면 null.
     */
    internal fun medianHeight(lines: List<OcrLine>): Int? {
        if (lines.isEmpty()) return null
        val sorted = lines.map { it.height to weightOf(it) }.sortedBy { it.first }
        val total = sorted.sumOf { it.second }
        var seen = 0
        for ((index, entry) in sorted.withIndex()) {
            seen += entry.second
            if (seen * 2 > total) return entry.first
            if (seen * 2 == total) return (entry.first + sorted[index + 1].first) / 2
        }
        return sorted.last().first
    }

    /** 중앙값에서 줄의 무게: 글자·숫자 수. 본문 후보 줄에는 언제나 하나 이상 있지만, 없더라도 한 번은 센다. */
    private fun weightOf(line: OcrLine): Int = line.text.count(Char::isLetterOrDigit).coerceAtLeast(1)

    /** [line]이 [previous] 바로 아래에서 이어진다: 아래에 있고, 세로 간격이 한계 안이고, 가로로 겹친다. */
    private fun continuesBelow(previous: OcrLine, line: OcrLine): Boolean =
        line.top > previous.top &&
            line.top - previous.bottom <= previous.height * HEADLINE_GAP_FACTOR &&
            line.horizontalOverlap(previous) > 0

    private fun isEnglishLetter(char: Char): Boolean = char in 'a'..'z' || char in 'A'..'Z'

    /** 작은 글씨 높이 위로 튀어나온 글자: b d f h k l t, 대문자, 숫자. */
    private fun reachesAbove(char: Char): Boolean = char.isUpperCase() || char.isDigit() || char in ASCENDERS

    /** 작은 글씨 높이 아래로 튀어나온 글자: g j p q y. */
    private fun reachesBelow(char: Char): Boolean = char in DESCENDERS

    /**
     * 신문 이름 줄(R39): 소문자로 바꾸고 글자와 빈칸만 남긴(빈칸이 이어지면 하나로) 글에 "kids times"가 들었다.
     * 1면 맨 위의 큰 "The KIDS TIMES"가 기사 제목 대신 제목이 되지 않게 한다.
     */
    private fun isMasthead(line: OcrLine): Boolean =
        line.text.lowercase()
            .filter { it.isLetter() || it.isWhitespace() }
            .replace(WHITESPACE, " ")
            .contains(MASTHEAD_NAME)
}
