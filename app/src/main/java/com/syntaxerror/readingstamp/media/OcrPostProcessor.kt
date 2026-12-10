package com.syntaxerror.readingstamp.media

import com.syntaxerror.readingstamp.data.model.ReadingCategory
import java.text.Normalizer

/**
 * ML Kit이 돌려준 텍스트 한 줄과 그 위치(픽셀).
 *
 * ML Kit의 `Text.Line`/`Rect`에 직접 기대지 않고 값만 옮겨 담는다.
 * 그래야 필터·문단 묶기 로직을 안드로이드 없이 JVM 유닛 테스트로 검증할 수 있다.
 * [block]은 그 줄이 든 ML Kit `TextBlock`의 번호다(한 사진 안에서 같은 번호면 같은 블록).
 */
data class OcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val block: Int = 0
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top

    /** 두 줄이 가로로 겹치는 길이(픽셀). 겹치지 않으면 0 이하. */
    fun horizontalOverlap(other: OcrLine): Int =
        minOf(right, other.right) - maxOf(left, other.left)
}

/**
 * 무엇을 읽는지에 따라 달라지는 줄·문장 기준.
 *
 * - [NEWS] 영어 신문(The Kids Times): 긴 기사 문장만 본문으로 본다(지금까지의 기준).
 * - [BOOK] 그림책·교재·기타: `Tom is happy.` 같은 짧은 문장도 본문이다.
 */
enum class OcrProfile(
    val minWordsPerLine: Int,
    val minCharsPerLine: Int,
    val minWordsPerSentence: Int,
    /** 문장에 있어야 할 기능어(the, a, is …)의 종류 수. */
    val minFunctionWords: Int
) {
    NEWS(minWordsPerLine = 2, minCharsPerLine = 8, minWordsPerSentence = 8, minFunctionWords = 2),
    BOOK(minWordsPerLine = 1, minCharsPerLine = 3, minWordsPerSentence = 3, minFunctionWords = 1);

    companion object {
        /** 키즈영어신문은 신문 모드, 영어책·교재·기타는 책 모드. */
        fun forCategory(category: ReadingCategory): OcrProfile =
            if (category == ReadingCategory.NEWS) NEWS else BOOK
    }
}

/**
 * 한 장의 사진에서 골라낸 본문.
 *
 * @param paragraphs 채택된 문단들(읽는 순서: 넓은 띠와 구역은 위부터, 구역 안의 단은 왼쪽부터, 단 안에서는 위부터)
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
 * OCR 결과에서 읽을 영어 본문만 골라내는 후처리 파이프라인.
 *
 * 기존에는 `Text.TextBlock` 단위로 "한글이 있으면 제외"만 봤다. 그런데 ML Kit의 라틴 문자
 * 인식기는 한글을 한글로 돌려주지 않고 `0l`, `94öCH` 같은 깨진 라틴 문자열로 바꿔 버린다.
 * 그래서 한글 검사가 하나도 걸리지 않았고, 단어장·표·세로 캡션이 본문과 뒤섞였다.
 *
 * 이제는 줄(Line) 단위로 내려가 위치까지 함께 보고 다음 순서로 처리한다.
 *
 *  1. [filterLines]         — 글자 구성·방향·길이로 쓰레기 줄 제거(문단 끝의 짧은 줄은 살린다)
 *     그다음 [process]가 글씨 크기가 본문과 다른 줄(제목 같은 큰 줄, 사진 설명·출처 같은 작은 줄)을 뺀다([HeadlineFinder])
 *  2. [groupIntoParagraphs] — 띠·구역(위부터) → 단(왼쪽부터) → 블록(위부터) 순서로 놓고 위치로 문단 묶기
 *                             (블록이 바뀌는 곳은 문장이 끝나지 않았을 때만 잇는다)
 *  3. [splitSentences]      — 약어·말줄임표를 보고 문장 나누기
 *  4. [isProseSentence]     — 문장이 실제 영어 산문인지 점수로 판별
 *
 * 줄·문장 길이 기준은 [OcrProfile]마다 다르다. 모든 함수는 순수 Kotlin이라 `:app:testDebugUnitTest`에서 그대로 검증한다.
 */
object OcrPostProcessor {

    /** 허용 문자(공백 포함) 밖의 문자는 이 비율까지만 봐준다. */
    const val MAX_JUNK_RATIO = 0.03f

    /** 문단으로 묶을 세로 간격 한계 = 중앙값 줄 높이 × 이 값. */
    const val PARAGRAPH_GAP_FACTOR = 0.7f

    /**
     * 같은 블록의 앞 줄이 줄이 차서 다음 줄로 넘어갔는지 볼 때(R51), 앞 줄 오른쪽 끝이 다음 줄보다 (줄 높이 중앙값 × 이 값)만큼
     * 짧아도 봐준다. OCR 상자 오른쪽 끝의 1~2px 흔들림이다(줄 높이 25px면 2.5px). 사진이 크면 줄 높이와 함께 커진다.
     */
    const val WRAP_RIGHT_TOLERANCE = 0.1f

    /** 두 블록이 가로로 좁은 쪽 폭의 이 비율 이상 겹치면 같은 단이다. */
    const val SAME_COLUMN_OVERLAP = 0.5f

    /**
     * 지면 글자 폭의 이 비율보다 넓은 블록은 단을 가로지르는 띠다(단 묶기에 끼지 않는다).
     * 옆 상자 곁의 넓은 본문 단(지면의 62% 안팎)은 띠가 아니라 단으로 남아야 한다.
     */
    const val FULL_WIDTH_RATIO = 0.75f

    const val MIN_VOWEL_WORD_RATIO = 0.8f
    const val MIN_AVG_WORD_LENGTH = 2.0
    const val MAX_AVG_WORD_LENGTH = 12.0

    /**
     * 사진 한 장의 모든 줄을 받아 본문만 돌려준다.
     * 채택된 문단이 하나도 없으면 빈 [OcrBody]를 돌려준다(억지로 깨진 문장을 만들지 않는다).
     */
    fun process(lines: List<OcrLine>, profile: OcrProfile = OcrProfile.NEWS): OcrBody {
        val kept = bodyCandidates(lines, profile)

        val acceptedParagraphs = mutableListOf<String>()
        val sentences = mutableListOf<String>()
        for (run in paragraphRuns(kept)) {
            val split = run.map { paragraph ->
                splitSentences(paragraph.joinToString(separator = " ") { it.text.trim() })
            }
            val prose = split.map { candidates -> candidates.filter { isProseSentence(it, profile) } }
            // 문단은 위치로 이어진 문단 묶음의 절반 이상이 산문이거나, 그 문단만 보아 절반 이상이 산문이면 본문이다(R42).
            // 받은 문단에서도 산문 문장만 남긴다(본문 끝에 "Word Tips" 같은 라벨이 붙어도 기사 문장을 잃지 않게 문장 단위로 거른다).
            // 묶음으로 보므로 짧은 문장이 많은 블록이 같은 단에 이어져 있어도 그 블록의 긴 문장을 잃지 않고, 문단으로도 보므로
            // 본문과 한 묶음이 된 다른 블록의 출처·사진 설명 줄이 본문 문단까지 끌어내리지 않는다.
            val runIsProse = hasProseMajority(prose.sumOf { it.size }, split.sumOf { it.size })
            for ((index, paragraphProse) in prose.withIndex()) {
                if (paragraphProse.isEmpty()) continue
                if (!runIsProse && !hasProseMajority(paragraphProse.size, split[index].size)) continue
                acceptedParagraphs += paragraphProse.joinToString(" ")
                sentences += paragraphProse
            }
        }

        return OcrBody(
            paragraphs = acceptedParagraphs,
            sentences = sentences,
            totalLines = lines.size,
            keptLines = kept.size
        )
    }

    /**
     * 한 장의 줄 가운데 본문 후보로 남는 줄: 줄 거르기([filterLines])를 통과하고 글씨 크기가 본문과 다르다고 빠지지 않은 줄이다
     * ([withoutOffSizeLines]). [process]가 문단을 묶기 전에 쓰고, 이 밖의 줄이 건너뛴 줄이다([OcrBody.droppedLines]).
     */
    internal fun bodyCandidates(lines: List<OcrLine>, profile: OcrProfile): List<OcrLine> =
        withoutOffSizeLines(filterLines(lines, profile), profile)

    /** 산문 문장이 하나 이상이고 문장의 절반 이상이 산문이다. */
    private fun hasProseMajority(proseCount: Int, sentenceCount: Int): Boolean =
        proseCount > 0 && proseCount * 2 >= sentenceCount

    // ------------------------------------------------------------ 1. 줄 거르기

    /**
     * 본문 후보가 될 수 있는 줄만 남긴다(받은 순서 그대로).
     *
     * 짧다는 이유(단어·글자 수)만으로 떨어진 줄도, 같은 블록에서 남은 줄 바로 아래에 있으면(세로 간격이 문단 간격 한계
     * 안이고 가로로 겹치면) 남긴다. 문단 끝의 `underwater.` 같은 한 단어 줄이 앞 문장에 붙게 하려는 것이다.
     */
    fun filterLines(lines: List<OcrLine>, profile: OcrProfile = OcrProfile.NEWS): List<OcrLine> {
        val verdicts = lines.map { judgeLine(it, profile) }
        val body = lines.filterIndexed { index, _ -> verdicts[index] == LineVerdict.BODY }
        val bodyByBlock = body.groupBy { it.block }
        val spacing = LineSpacing.of(body)
        return lines.filterIndexed { index, line ->
            when (verdicts[index]) {
                LineVerdict.BODY -> true
                LineVerdict.SHORT -> bodyByBlock[line.block].orEmpty().any { above -> spacing.continues(above, line) }
                LineVerdict.REJECT -> false
            }
        }
    }

    /**
     * 본문 후보에서 글씨 크기가 본문과 다른 줄을 뺀다([HeadlineFinder]): 제목·소제목 같은 큰 줄(제목 후보 줄도 모두 큰 줄이다)과
     * 사진 설명·출처 같은 작은 줄. 기준은 후보 줄 높이의 글자 수 가중 중앙값이라([HeadlineFinder.medianHeight]), 후보가 없으면
     * 아무것도 빼지 않고 글씨 크기가 고른 쪽(그림책)에서는 빠지는 줄이 없다. 문단을 묶기 전에 빼므로, 본문 바로 아래 붙은 작은
     * 출처 줄이 본문과 한 묶음이 되어 산문 비율을 끌어내리지 않는다.
     *
     * 보통 크기 줄([HeadlineFinder.isBodySize])이 [HeadlineFinder.MIN_BODY_SIZE_LINES]줄보다 적으면 중앙값이 본문 높이가 아닐 수
     * 있으므로 크기로는 아무 줄도 빼지 않는다(R40).
     *
     * 상자가 낮은 줄([HeadlineFinder.isShortBox])은 위에서부터 보며 같은 블록의 바로 위 줄로 정한다(R38d·R38e).
     * - 바로 위 줄이 문장을 끝내지 않았으면 그 문장을 잇는 본문이라 남긴다(R38b).
     * - 바로 위 줄이 문장을 끝냈고 이 줄이 새 문장처럼 시작하는데 그 자체로는 산문이 아니면([startsNewNonProseSentence]) 글자와
     *   상관없이 뺀다. 문장이 끝난 본문 바로 아래 붙은 출처·사진 설명 줄이다.
     * - 그 밖에는(바로 위 줄이 없거나, 이 줄이 소문자로 잇거나 그 자체로 문장이면) 위아래로 다 튀어나온 글자가 있는 줄만
     *   뺀다([HeadlineFinder.isSmall]).
     * 남긴 낮은 줄은 그 아래 낮은 줄의 바로 위 줄이 된다(R38c).
     */
    private fun withoutOffSizeLines(candidates: List<OcrLine>, profile: OcrProfile): List<OcrLine> {
        val median = HeadlineFinder.medianHeight(candidates) ?: return candidates
        if (candidates.count { HeadlineFinder.isBodySize(it, median) } < HeadlineFinder.MIN_BODY_SIZE_LINES) return candidates
        val kept = candidates
            .filterNot { HeadlineFinder.isLarge(it, median) || HeadlineFinder.isShortBox(it, median) }
            .toMutableList()
        val spacing = LineSpacing.of(candidates)
        val keepShort = BooleanArray(candidates.size)
        candidates.indices
            .filter { HeadlineFinder.isShortBox(candidates[it], median) }
            .sortedWith(compareBy({ candidates[it].top }, { candidates[it].left }))
            .forEach { index ->
                val line = candidates[index]
                val above = lineDirectlyAbove(line, kept, spacing)
                val keep = when {
                    above != null && !closesSentence(above, line) -> true
                    above != null && startsNewNonProseSentence(line, profile) -> false
                    else -> !HeadlineFinder.isSmall(line, median)
                }
                if (keep) {
                    keepShort[index] = true
                    kept += line
                }
            }
        return candidates.filterIndexed { index, line ->
            when {
                HeadlineFinder.isLarge(line, median) -> false
                HeadlineFinder.isShortBox(line, median) -> keepShort[index]
                else -> true
            }
        }
    }

    /**
     * [line] 바로 위의 줄: [kept](본문에 남는 줄) 가운데 같은 블록에서 [line]이 바로 아래로 이어지는(문단 간격 안, 가로로 겹침)
     * 가장 가까운 줄. 없으면 null. 그 줄이 문장을 끝냈는지는 문단을 이을 때와 같이 본다([closesSentence]: 닫는 따옴표·괄호를
     * 떼고 본 마지막 낱말이 . ! ?로 끝나는지, 약어·말줄임표는 문장 나누기 규칙대로).
     */
    private fun lineDirectlyAbove(line: OcrLine, kept: List<OcrLine>, spacing: LineSpacing): OcrLine? =
        kept.filter { it.block == line.block && spacing.continues(it, line) }.maxByOrNull { it.bottom }

    /**
     * [line]이 새 문장처럼 시작하는데(첫 글자가 대문자이거나, 여는 따옴표·괄호 바로 뒤가 대문자) 그 글 자체는 그 모드의 산문
     * 문장이 아니다([isProseSentence]). 문장이 끝난 줄 바로 아래의 이런 낮은 줄은 출처·사진 설명이다(R38e). "said Tom."처럼
     * 소문자로 앞 말을 잇는 줄이나 "It is fun."처럼 그 자체로 문장인 줄은 아니다.
     */
    private fun startsNewNonProseSentence(line: OcrLine, profile: OcrProfile): Boolean {
        val first = line.text.trim().trimStart(*OPENING_PUNCT).firstOrNull() ?: return false
        return first.isUpperCase() && !isProseSentence(line.text, profile)
    }

    /** 한 줄이 그 자체로 본문 후보인지(짧은 줄 살리기는 [filterLines]가 따로 한다). */
    fun isBodyCandidateLine(line: OcrLine, profile: OcrProfile = OcrProfile.NEWS): Boolean =
        judgeLine(line, profile) == LineVerdict.BODY

    private enum class LineVerdict { BODY, SHORT, REJECT }

    /**
     * 한 줄을 판정한다.
     *
     * - 세로쓰기(높이 > 너비) 탈락 → 사진 왼쪽 세로 캡션 제거
     * - 한글·한자·일본어 등 다른 문자권 탈락 → 단어장의 한글 뜻
     * - 허용 문자 밖의 문자(/, \, |, °, ~, #, {, }, = …)가 3% 초과면 탈락
     *   → `0l / spin (40129) 2\C` 같은 깨진 줄 제거
     * - 한 토큰이라도 OCR 잡음이면 탈락
     * - 여기까지 통과했는데 단어·글자 수가 모드 기준보다 적으면 짧은 줄 → `Aha!`, `LEVEL`, 표 머리글
     */
    private fun judgeLine(line: OcrLine, profile: OcrProfile): LineVerdict {
        if (line.width <= 0 || line.height <= 0) return LineVerdict.REJECT
        if (line.height > line.width) return LineVerdict.REJECT

        val text = normalizeTypography(line.text).replace(WHITESPACE, " ").trim()
        if (text.isEmpty() || containsOtherScript(text)) return LineVerdict.REJECT

        val junk = text.count { !isAllowedChar(it) }
        if (junk.toFloat() / text.length > MAX_JUNK_RATIO) return LineVerdict.REJECT

        // 한 토큰이라도 OCR 잡음(기호·영숫자 뒤섞임·모음 없는 자음 덩어리)이면 줄 전체를 버린다.
        if (text.split(' ').any(::isNoisyToken)) return LineVerdict.REJECT

        val words = countWords(text)
        if (words == 0) return LineVerdict.REJECT
        return if (words < profile.minWordsPerLine || text.length < profile.minCharsPerLine) {
            LineVerdict.SHORT
        } else {
            LineVerdict.BODY
        }
    }

    /**
     * 한 토큰이 OCR 잡음인지 판단한다.
     *
     * - 허용되지 않은 기호가 안에 있음: `2\C`, `7|`, `=(GR)`
     * - 영문과 숫자가 뒤섞임: `40OA`, `9oct`, `94öCH` (단 `3D`, `B2` 같은 짧은 표기는 허용)
     * - 모음 없이 자음·대문자만 이어진 4자 이상 조각: `LHHLHCH` (모음은 악센트를 뗀 뒤 본다)
     * 앞뒤 문장부호(`home!`, `(Photo)`), 하이픈·어깨점이 들어간 단어(`air-filled`, `don't`),
     * 악센트 라틴 글자(`café`)는 잡음이 아니다. 숫자 표기 [ALLOWED_TOKENS], 점을 찍은 머리글자 약어(`U.N.`, `C.D.C.`),
     * 조각마다 낱말·수·허용 낱말인 하이픈 낱말(`3-year-old`, `21st-century`)도 잡음이 아니다.
     */
    fun isNoisyToken(raw: String): Boolean {
        val token = raw.trim(*TOKEN_EDGE_PUNCT)
        if (token.isEmpty()) return false
        if (isAllowedToken(token)) return false
        if (DOTTED_INITIALISM.matches(raw.trim(*NON_PERIOD_EDGE_PUNCT))) return false
        if ('-' in token && token.split('-').let { parts -> parts.size > 1 && parts.all(::isPlainPart) }) return false

        val hasBadChar = token.any { char ->
            if (char.code > 0x7E) {
                !isAccentedLatinLetter(char)
            } else {
                // 하이픈·어깨점·마침점·쉼표는 단어 안에 있어도 정상이다(U.S., e.g., 3,000, air-filled).
                !char.isLetterOrDigit() && char !in TOKEN_INNER_PUNCT
            }
        }
        if (hasBadChar) return true

        val letters = token.count { it.isLetter() }
        val digits = token.count { it.isDigit() }
        if (letters > 0 && digits > 0) {
            if (token.length >= 4 || digits > 1) return true
        }
        if (digits == 0 && token.length >= 4 && stripAccents(token).none { it.lowercaseChar() in VOWELS }) {
            return true
        }
        return false
    }

    private fun isAllowedToken(token: String): Boolean = ALLOWED_TOKENS.any { it.matches(token) }

    /** 하이픈 낱말의 한 조각이 멀쩡한지: 글자만 있는 낱말(잡음이 아닌), 수(10, 1,000, 2.5), 허용 낱말(21st, 1990s). */
    private fun isPlainPart(part: String): Boolean = when {
        part.isEmpty() -> false
        part.all(Char::isLetter) -> !isNoisyToken(part)
        else -> NUMBER.matches(part) || isAllowedToken(part)
    }

    // ------------------------------------------------------------ 2. 문단 묶기

    /**
     * 남은 줄을 읽는 순서로 놓고 문단으로 묶는다.
     *
     * 순서: ML Kit 블록마다 상자를 만든다. 지면 글자 폭(블록들의 가장 오른쪽 − 가장 왼쪽)의 75%보다 넓은 블록은 단을
     * 가로지르는 띠라서 지면을 위아래 구역으로 나눈다. 구역과 띠는 위부터 읽는다. 구역 안에서는 가로로 좁은 쪽 폭의 절반
     * 이상 겹치는 블록끼리 한 단으로 묶어, 단은 왼쪽부터, 단 안의 블록은 위부터 읽는다. 블록 안의 줄은 (top, left)
     * 순서다. 그래서 두 단 지면도 왼쪽 단을 끝까지 읽은 뒤 오른쪽 단을 읽고, 두 단 위의 넓은 제목·첫 문단이 두 단을
     * 한 단으로 묶어 버리지 않는다.
     *
     * 앞 줄과의 세로 간격이 (남은 줄 높이 중앙값 × 0.7) 이내이고 가로로 겹치면 같은 문단이다. 그보다 넓어도 같은 블록 안에서 앞 줄이
     * 줄이 차서 넘어갔고(다음 줄만큼 오른쪽까지 간다) 문장이 끝나지 않았으면, 같은 크기의 줄을 빈칸이 줄 높이만큼일 때까지 잇는다
     * ([continuesWrappedSentence], 블록 안에서만). 기사 본문이 사진을 감싸며
     * 첫 줄만 오른쪽에서 시작해도, 아래 넓은 줄과 가로로 겹치므로 한 문단으로 이어진다.
     * 문단은 블록 안에서 묶는다. 블록이 바뀌는 곳에서는 앞 블록의 마지막 줄이 문장을 끝내지 않았을 때만 앞 문단을 잇는다.
     * 사진을 감싸느라 ML Kit이 한 문단을 두 블록으로 나눠도 문장이 끊기지 않게 하려는 것이다. 단에서 단으로 넘어가는 곳은
     * 다음 줄이 앞 줄 바로 아래에서 겹치지 않으므로 이어지지 않는다.
     */
    fun groupIntoParagraphs(lines: List<OcrLine>): List<List<OcrLine>> = paragraphRuns(lines).flatten()

    /**
     * [groupIntoParagraphs]의 문단을 위치로 이어진 묶음(run)으로 모은다. 앞 줄 바로 아래에서 이어지는데 블록이 바뀌고
     * 앞 문장이 끝나 문단만 나뉜 곳은 같은 묶음이다. [process]는 산문 비율을 이 묶음 전체로 본다.
     */
    private fun paragraphRuns(lines: List<OcrLine>): List<List<List<OcrLine>>> {
        if (lines.isEmpty()) return emptyList()

        val spacing = LineSpacing.of(lines)
        val runs = mutableListOf<MutableList<MutableList<OcrLine>>>()
        for (block in orderBlocks(lines)) {
            block.forEachIndexed { index, line ->
                val run = runs.lastOrNull()
                val paragraph = run?.lastOrNull()
                val previous = paragraph?.lastOrNull()
                // 넓은 줄 간격을 넘어 문장을 잇는 것은 블록 안 둘째 줄부터만(R51).
                if (run == null || paragraph == null || previous == null ||
                    !(spacing.continues(previous, line) || (index > 0 && continuesWrappedSentence(previous, line, spacing)))
                ) {
                    runs.add(mutableListOf(mutableListOf(line)))
                } else if (index > 0 || !closesSentence(previous, line)) {
                    paragraph.add(line)
                } else {
                    run.add(mutableListOf(line))
                }
            }
        }
        return runs
    }

    /**
     * 같은 블록 안에서 줄이 차서 넘어간 문장을 잇는다(R51). 줄 사이가 문단 간격 한계([LineSpacing.continues])보다 넓어도 아래를 모두
     * 만족하면 [line]은 [previous]의 문장을 잇는다. [paragraphRuns]는 블록의 둘째 줄부터만 부른다(블록 첫 줄에는 쓰지 않는다).
     * - [previous]가 문장을 끝내지 않았다([closesSentence]).
     * - [previous]가 [line]만큼 오른쪽까지 간다(줄이 차서 넘어갔다). 오른쪽 끝의 OCR 흔들림은 [WRAP_RIGHT_TOLERANCE]만큼 봐준다.
     * - [line]이 바로 아래에서 가로로 겹치고, 사이 빈칸이 높은 줄의 높이 이하다(빈 줄 하나가 들어갈 만큼 떨어지지 않았다).
     * - 두 줄의 글씨 크기가 같다(높은 줄이 낮은 줄의 [HeadlineFinder.LARGE_RATIO]배 미만).
     *
     * 줄 간격이 넓은 쪽(글씨 크기의 1.5배쯤)에서는 같은 문단 안의 줄 사이가 줄 높이의 0.7배 안팎이라, 아래로 튀어나온 글자가 없는 줄이
     * 섞여 줄 높이 중앙값이 낮아지면 한계를 넘는다. 그러면 문단 끝 줄이 따로 떨어져 "…Teachers say the" / "students are reading …"
     * 문장을 잃었다(작업 15 기기 확인 F3). 블록 첫 줄이나 오른쪽 끝이 짧은 줄 아래까지 이으면 마침표 없는 바이라인·사진 설명·출처·부제
     * 줄이 본문 문장 앞뒤에 붙으므로 줄이 찬 곳에서만 잇는다. 블록이 바뀌는 곳은 지금처럼 문단 간격 한계로만 잇는다(R35a).
     */
    private fun continuesWrappedSentence(previous: OcrLine, line: OcrLine, spacing: LineSpacing): Boolean {
        val gap = line.top - previous.bottom
        val taller = maxOf(previous.height, line.height)
        val shorter = minOf(previous.height, line.height)
        return gap in 0..taller &&
            taller < HeadlineFinder.LARGE_RATIO * shorter &&
            line.horizontalOverlap(previous) > 0 &&
            previous.right >= line.right - spacing.wrapTolerance &&
            !closesSentence(previous, line)
    }

    /** 줄을 블록으로 모아 읽는 순서(띠·구역은 위부터, 구역 안의 단은 왼쪽부터)로 놓는다. 블록 안의 줄은 (top, left) 순서. */
    private fun orderBlocks(lines: List<OcrLine>): List<List<OcrLine>> {
        val blocks = lines.groupBy { it.block }.values.map { block ->
            Block(block.sortedWith(compareBy({ it.top }, { it.left })))
        }

        val pageWidth = blocks.maxOf { it.right } - blocks.minOf { it.left }
        val (bands, others) = blocks.partition { it.width > pageWidth * FULL_WIDTH_RATIO }
        val sortedBands = bands.sortedWith(compareBy({ it.top }, { it.left }))
        // 블록보다 위에서 시작하는 띠의 수가 그 블록이 든 구역의 번호다.
        val regions = others.groupBy { block -> sortedBands.count { it.top < block.top } }

        val ordered = mutableListOf<Block>()
        for (index in 0..sortedBands.size) {
            ordered += orderColumns(regions[index].orEmpty())
            sortedBands.getOrNull(index)?.let { ordered += it }
        }
        return ordered.map { it.lines }
    }

    /** 한 구역의 블록을 단으로 묶어 단은 왼쪽부터, 단 안의 블록은 위부터 놓는다. 겹침이 이어지는 블록은 모두 한 단이다. */
    private fun orderColumns(blocks: List<Block>): List<Block> {
        val columns = mutableListOf<List<Block>>()
        for (block in blocks) {
            val touching = columns.filter { column -> column.any { it.sameColumnAs(block) } }
            columns.removeAll(touching)
            columns.add(touching.flatten() + block)
        }

        return columns
            .sortedWith(compareBy<List<Block>>({ column -> column.minOf { it.left } }, { column -> column.minOf { it.top } }))
            .flatMap { column -> column.sortedWith(compareBy<Block>({ it.top }, { it.left })) }
    }

    /** 한 블록의 줄들과 그 줄들을 감싸는 상자. */
    private class Block(val lines: List<OcrLine>) {
        val left = lines.minOf { it.left }
        val top = lines.minOf { it.top }
        val right = lines.maxOf { it.right }
        val width = right - left

        /** 가로로 좁은 쪽 폭의 [SAME_COLUMN_OVERLAP] 이상 겹친다. */
        fun sameColumnAs(other: Block): Boolean {
            val overlap = minOf(right, other.right) - maxOf(left, other.left)
            val narrower = minOf(width, other.width)
            return narrower > 0 && overlap >= narrower * SAME_COLUMN_OVERLAP
        }
    }

    /** 줄 높이 중앙값으로 정한 문단 간격. */
    private class LineSpacing(private val medianHeight: Float) {
        private val maxGap = medianHeight * PARAGRAPH_GAP_FACTOR

        /** 줄이 차서 넘어간 줄인지 볼 때 오른쪽 끝에서 봐주는 OCR 흔들림(px). 줄 높이 중앙값 × [WRAP_RIGHT_TOLERANCE]. */
        val wrapTolerance = medianHeight * WRAP_RIGHT_TOLERANCE

        /** [line]이 [previous] 바로 아래에서 이어진다: 세로 간격이 한계 안이고 가로로 겹친다. */
        fun continues(previous: OcrLine, line: OcrLine): Boolean {
            val gap = line.top - previous.bottom
            return gap <= maxGap &&
                // 위로 거슬러 올라가는 이상한 겹침은 이어진 것으로 보지 않는다.
                gap >= -medianHeight &&
                line.horizontalOverlap(previous) > 0
        }

        companion object {
            fun of(lines: List<OcrLine>) = LineSpacing(median(lines.map { it.height }.sorted()).toFloat())
        }
    }

    // ------------------------------------------------------------ 3. 문장 나누기

    /**
     * 문단 텍스트를 문장 단위로 나눈다. `. ! ?`로 끝나는 낱말 뒤의 공백에서 끊는다.
     *
     * - [ABBREVIATIONS]의 약어(대소문자 무시), 한 글자 대문자 + 점(`J.`), 점을 찍은 머리글자 약어(`U.N.`) 뒤에서는
     *   끊지 않는다.
     * - 말줄임표(`…`는 `...`로 바꾼다) 뒤는 다음 낱말이 대문자로 시작할 때만 끊는다.
     */
    fun splitSentences(text: String): List<String> {
        val tokens = text.replace(ELLIPSIS.toString(), "...").split(WHITESPACE).filter { it.isNotEmpty() }
        val sentences = mutableListOf<String>()
        var start = 0
        for (index in tokens.indices) {
            val next = tokens.getOrNull(index + 1)
            if (next == null || breaksAfter(tokens[index], next)) {
                sentences += tokens.subList(start, index + 1).joinToString(" ")
                start = index + 1
            }
        }
        return sentences
    }

    /** [line]이 문장을 끝내는지: 끝의 닫는 따옴표·괄호를 떼고 본 마지막 낱말 뒤에서 문장을 자르는가([next]는 다음 줄). */
    private fun closesSentence(line: OcrLine, next: OcrLine): Boolean {
        val last = wordsOf(line.text).last().trimEnd(*CLOSING_PUNCT)
        return last.isNotEmpty() && breaksAfter(last, wordsOf(next.text).first())
    }

    private fun wordsOf(text: String): List<String> = normalizeTypography(text).trim().split(WHITESPACE)

    /** [token] 뒤에서 문장을 자르는지([next]는 바로 다음 낱말). */
    private fun breaksAfter(token: String, next: String): Boolean = when {
        token.endsWith("...") -> next.trimStart(*OPENING_PUNCT).firstOrNull()?.isUpperCase() == true
        token.endsWith('!') || token.endsWith('?') -> true
        token.endsWith('.') -> !isAbbreviation(token)
        else -> false
    }

    /**
     * 문장 끝으로 보지 않는 약어인지: [ABBREVIATIONS](대소문자 무시), 한 글자 대문자 + 점(`J.`),
     * 점을 찍은 머리글자 약어(`U.N.`, `D.C.`, `U.S.A.`).
     */
    private fun isAbbreviation(token: String): Boolean {
        // 앞의 여는 문장부호와 뒤의 쉼표·닫는 따옴표 같은 것은 떼고 본다(`(Mr.`, `C.D.C.,`). 마침점은 남긴다.
        val word = token.trimStart(*OPENING_PUNCT).trimEnd(*AFTER_ABBREVIATION_PUNCT)
        return word.lowercase() in ABBREVIATIONS || INITIAL.matches(word) || DOTTED_INITIALISM.matches(word)
    }

    // ------------------------------------------------------------ 4. 문장 판별

    /**
     * 문장 하나가 "영어 산문"인지 판별한다. 아래를 모두 통과해야 한다.
     *
     * - 단어 수가 모드 기준 이상(신문 8, 책 3)
     * - 모음(a,e,i,o,u,y)이 있는 단어 비율 80% 이상 → `LHHLHCH` 같은 깨진 문자열 방어
     * - 기능어(the, a, is, to, of, and, in, it, that …)가 모드 기준 종류 이상(신문 2, 책 1)
     * - 평균 단어 길이 2~12자
     * (덧붙여, 4자 이상인데 모음이 하나도 없는 단어가 있으면 탈락 — 기사에 흔한
     *  짧은 약어는 통과시키면서 OCR 잡음만 걸러내기 위한 보조 조건이다.)
     *
     * 모음 검사는 악센트를 뗀 글자로 한다(café → cafe). 숫자가 든 낱말(21st, 1990s, 2026)과 약어(Mr., U.S., J.)는
     * 모음 검사에서 뺀다. 숫자가 든 낱말은 [isNoisyToken]이 따로 본다.
     */
    fun isProseSentence(sentence: String, profile: OcrProfile = OcrProfile.NEWS): Boolean {
        val text = normalizeTypography(sentence).replace(WHITESPACE, " ").trim()
        val words = splitWords(text)
        if (words.size < profile.minWordsPerSentence) return false

        val vowelChecked = vowelCheckWords(text)
        if (vowelChecked.isNotEmpty()) {
            val vowelWords = vowelChecked.count { word -> word.any { it in VOWELS } }
            if (vowelWords.toFloat() / vowelChecked.size < MIN_VOWEL_WORD_RATIO) return false
        }
        if (vowelChecked.any { it.length >= 4 && it.none { char -> char in VOWELS } }) return false
        if (text.split(' ').any(::isNoisyToken)) return false

        val functionWords = words.asSequence().filter { it in FUNCTION_WORDS }.toSet().size
        if (functionWords < profile.minFunctionWords) return false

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

    /** 모음 검사를 할 단어: 약어와 숫자가 든 낱말을 빼고, 소문자로 바꿔 악센트와 앞뒤 문장부호를 뗀다. */
    private fun vowelCheckWords(text: String): List<String> = text
        .split(' ')
        .filterNot(::isAbbreviation)
        .map { stripAccents(it.lowercase()).trim { char -> !char.isLetterOrDigit() } }
        .filter { word -> word.isNotEmpty() && word.none(Char::isDigit) }

    /** 인쇄물에서 흔한 활자체 문장부호를 검사용 ASCII로 바꾼다(말줄임표 `…`는 `...`). */
    fun normalizeTypography(text: String): String = buildString(text.length) {
        for (char in text) {
            when (char) {
                '\u2018', '\u2019', '\u201B', '\u2032' -> append('\'')
                '\u201C', '\u201D', '\u201F', '\u2033' -> append('"')
                '\u2010', '\u2011', '\u2012', '\u2013', '\u2014', '\u2015', '\u2212' -> append('-')
                '\u00A0', '\u2007', '\u202F', '\u2009', '\u200A', '\t' -> append(' ')
                ELLIPSIS -> append("...")
                else -> append(char)
            }
        }
    }

    /** 허용 문자 집합: 영문·숫자, 악센트 라틴 글자(é, ñ, ü …)와 일반 문장부호. */
    fun isAllowedChar(char: Char): Boolean = when (char) {
        in 'a'..'z', in 'A'..'Z', in '0'..'9', ' ' -> true
        '.', ',', '!', '?', '\'', '"', '(', ')', '-', ';', ':', '&', '%', '$' -> true
        else -> isAccentedLatinLetter(char)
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

    /** 악센트 라틴 글자(U+00C0–U+024F 가운데 글자). 같은 구역의 ×, ÷는 기호라 빠진다. */
    private fun isAccentedLatinLetter(char: Char): Boolean = char.code in 0x00C0..0x024F && char.isLetter()

    /** 악센트를 뗀다(é → e): NFD로 나눈 뒤 결합 부호를 지운다. */
    private fun stripAccents(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(COMBINING_MARKS, "")

    private fun countWords(text: String): Int =
        text.split(' ').count { word -> word.any(Char::isLetterOrDigit) }

    /** 정렬된 수의 중앙값(짝수 개면 가운데 둘의 평균, 소수점 아래는 버린다). 비었으면 0. */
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

    private val COMBINING_MARKS = Regex("\\p{Mn}+")

    private const val ELLIPSIS = '\u2026'

    /** 토큰 앞뒤에 붙는 문장부호. 이것만 떼고 안쪽 기호는 잡음으로 본다. */
    private val TOKEN_EDGE_PUNCT = charArrayOf(
        '.', ',', '!', '?', ';', ':', '\'', '"', '(', ')',
        '\u2018', '\u2019', '\u201C', '\u201D'
    )

    /** [TOKEN_EDGE_PUNCT]에서 마침점만 뺀 것. 점을 찍은 머리글자 약어(`U.N.,`)를 볼 때 끝 점을 남긴다. */
    private val NON_PERIOD_EDGE_PUNCT = TOKEN_EDGE_PUNCT.filter { it != '.' }.toCharArray()

    /** 단어 안에 와도 되는 문장부호. */
    private val TOKEN_INNER_PUNCT = setOf('-', '\'', '.', ',')

    /**
     * 잡음이 아닌 숫자 표기: 서수(21st), 연대(1990s, '90s), 글자-숫자 하이픈(COVID-19),
     * 시각(7:30), 금액($3.50, $1,000), 퍼센트(50%, 3.5%).
     */
    private val ALLOWED_TOKENS = listOf(
        Regex("\\d+(st|nd|rd|th)"),
        Regex("'?\\d{2,4}s"),
        Regex("[A-Za-z]+-\\d+"),
        Regex("\\d{1,2}:\\d{2}"),
        Regex("\\\$\\d+(\\.\\d+)?"),
        Regex("\\\$\\d{1,3}(,\\d{3})+(\\.\\d+)?"),
        Regex("\\d+(\\.\\d+)?%")
    )

    /** 수: 10, 2.5, 1,000(하이픈 낱말의 조각으로 본다). */
    private val NUMBER = Regex("\\d{1,3}(,\\d{3})+(\\.\\d+)?|\\d+(\\.\\d+)?")

    /** 점을 찍은 머리글자 약어(U.N., D.C., U.S.A.). 잡음도 문장 끝도 아니다. */
    private val DOTTED_INITIALISM = Regex("([A-Za-z]\\.){2,}")

    /** 낱말 앞에 붙는 여는 문장부호. 약어·대문자 검사 때 뗀다. */
    private val OPENING_PUNCT = charArrayOf('(', '[', '"', '\'', '\u201C', '\u2018')

    /** 문장 끝 뒤에 붙는 닫는 문장부호(`home!"`, `water.)`). 블록 끝이 문장 끝인지 볼 때 뗀다. */
    private val CLOSING_PUNCT = charArrayOf(')', ']', '"', '\'')

    /** 약어 뒤에 붙을 수 있는 문장부호(마침점 말고). 약어인지 볼 때 뗀다. */
    private val AFTER_ABBREVIATION_PUNCT = charArrayOf(',', ';', ':', '!', '?', ')', ']', '"', '\'')

    /** 뒤에서 문장을 끊지 않는 약어(소문자로 비교한다). */
    private val ABBREVIATIONS = setOf(
        "mr.", "mrs.", "ms.", "dr.", "prof.", "st.", "jr.", "sr.", "vs.", "etc.",
        "e.g.", "i.e.", "u.s.", "u.k.", "a.m.", "p.m."
    )

    /** 한 글자 대문자 + 점(이름 머리글자 `J.`). */
    private val INITIAL = Regex("[A-Z]\\.")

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
