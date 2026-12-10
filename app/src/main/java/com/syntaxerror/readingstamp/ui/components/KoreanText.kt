package com.syntaxerror.readingstamp.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

/**
 * 한글 글은 낱말(어절) 안에서 줄이 바뀌지 않게 보인다(1.3.4).
 *
 * 안드로이드는 한글 글자와 글자 사이를 줄바꿈 자리로 쳐서, 줄이 꽉 차면 "정보/를", "카톡으/로"처럼 낱말 중간에서 줄을 바꾸고 외톨이
 * 글자를 남긴다(안드로이드 10·13·17 에뮬레이터 모두 같다). 줄바꿈 설정(LineBreak)의 낱말 단위 끊기(WordBreak.Phrase)는 안드로이드 10·13에서는
 * 한글에 듣지 않고 17에서만 듣는다(그 사이 버전은 확인하지 못했다).
 * 그래서 보이는 글에서만 한글 낱말 안쪽에 낱말 접착 문자(U+2060, 폭이 없고 눈에 보이지 않는다)를 끼워 줄바꿈 자리를 없앤다.
 * 빈칸과 문장부호 자리에서는 그대로 줄이 바뀐다.
 *
 * 화면에 그리는 글자만 달라진다. 접근성(TalkBack)과 시험이 읽는 글(semantics 글)은 넘겨 준 글 그대로다.
 *
 * 낱말이 끊기지 않으면 마지막 줄에 낱말 하나만 외톨이로 남기 쉬워서, 글 상자는 줄 길이를 고르게 나눈다([BALANCED_LINE_BREAK]).
 */
object KoreanWords {

    /** 낱말 접착 문자(WORD JOINER). 이 자리에서는 줄이 바뀌지 않고 폭도 없다. */
    const val JOINER = '\u2060'

    /** 줄이 바뀌지 않는 빈칸(NO-BREAK SPACE). */
    const val NO_BREAK_SPACE = '\u00A0'

    /** 가운뎃점. */
    private const val MIDDLE_DOT = '\u00B7'

    /** 닫는 따옴표·괄호: ) ] } ’ ” » */
    private const val CLOSERS = ")]}\u2019\u201D\u00BB"

    /**
     * [text]에서 한글 낱말을 줄바꿈으로 쪼개지 못하게 한 글을 돌려준다. 한글이 없거나 바꿀 곳이 없으면 [text] 그대로(같은 객체)다.
     * - 한글과 붙어 있는 글자·숫자는 한 낱말이다("5회", "40MB는", "mp3를"): 사이에 [JOINER].
     * - 가운뎃점(·)은 앞뒤 한글 낱말과 이어 쓴다("문자·카톡으로").
     * - 닫는 괄호·따옴표 뒤에 바로 붙은 한글은 그 괄호와 이어 쓴다("(…)는", "‘제목’에").
     * - 한 글자짜리 한글 낱말과 그 뒤의 숫자는 한 덩어리다("약 40MB", "주 5회", "총 3장"): 빈칸을 [NO_BREAK_SPACE]로.
     * - "수"와 그 뒤의 "있어요·없어요"도 한 덩어리다("볼 수 있어요", "되돌릴 수 없어요"): 빈칸을 [NO_BREAK_SPACE]로.
     * - 풀어 쓴(NFD) 한글 자모는 건드리지 않는다. 자모 사이에 접착 문자를 끼우면 글자로 합쳐지지 않는다.
     * 이미 바꾼 글에 다시 불러도 같은 글이 나온다(이미 든 접착 문자와 줄이 바뀌지 않는 빈칸은 겹쳐 끼우지 않는다).
     */
    fun keepTogether(text: String): String {
        if (text.length < 2) return text
        var out: StringBuilder? = null
        for (i in 1 until text.length) {
            val before = text[i - 1]
            val current = text[i]
            if (needsJoiner(before, current)) {
                if (out == null) out = StringBuilder(text.length + 16).append(text, 0, i)
                out.append(JOINER)
            }
            val glue = if (current == ' ' && isGluedShortWord(text, i)) NO_BREAK_SPACE else current
            if (glue != current && out == null) out = StringBuilder(text.length + 16).append(text, 0, i)
            out?.append(glue)
        }
        return out?.toString() ?: text
    }

    private fun needsJoiner(before: Char, current: Char): Boolean {
        val beforeHangul = isHangul(before)
        val currentHangul = isHangul(current)
        if (!beforeHangul && !currentHangul) return false
        // 풀어 쓴(NFD) 한글은 자모끼리 모여 한 글자가 된다. 사이에 접착 문자를 끼우면 합쳐지지 않아 글이 깨지므로 끼우지 않는다.
        if ((isConjoiningJamo(before) && isConjoiningJamo(current)) || isJamoContinuation(current)) return false
        return when {
            before.isLetterOrDigit() && current.isLetterOrDigit() -> true
            beforeHangul && current == MIDDLE_DOT -> true
            before == MIDDLE_DOT && currentHangul -> true
            currentHangul && before in CLOSERS -> true
            else -> false
        }
    }

    /**
     * [index]의 빈칸이 "한 글자 한글 낱말 + 빈칸 + 숫자"("약 40", "주 5")나 "수 + 빈칸 + 있/없"("수 있어요")의 가운데인가.
     * 낱말 앞에 글자가 더 있으면(접착 문자가 낀 글자도) 한 글자 낱말이 아니다.
     */
    private fun isGluedShortWord(text: String, index: Int): Boolean {
        if (index < 1 || index + 1 >= text.length) return false
        val word = text[index - 1]
        if (!isHangul(word)) return false
        if (index >= 2) {
            val beforeWord = text[index - 2]
            if (beforeWord.isLetterOrDigit() || beforeWord == JOINER) return false
        }
        val next = text[index + 1]
        return next.isDigit() || (word == '\uC218' && (next == '\uC788' || next == '\uC5C6'))
    }

    /** 한글 자모(U+1100~11FF). 풀어 쓴(NFD) 글에서는 이 자모끼리 모여 한 글자가 된다. */
    private fun isConjoiningJamo(c: Char): Boolean = c.code in 0x1100..0x11FF

    /** 모음·받침 자모(U+1160~11FF). 앞 글자에 이어 붙을 뿐 혼자서는 글자를 시작하지 않는다. */
    private fun isJamoContinuation(c: Char): Boolean = c.code in 0x1160..0x11FF

    /** 한글 음절(가-힣)과 한글 자모. */
    private fun isHangul(c: Char): Boolean =
        c in '\uAC00'..'\uD7A3' || c in '\u1100'..'\u11FF' || c in '\u3130'..'\u318F'
}

/**
 * 여러 줄이 되는 글의 줄 길이를 고르게 나누는 줄바꿈 설정(줄 수는 그대로). 글자 모양에 줄바꿈 설정이 따로 없을 때만 쓴다.
 */
private val BALANCED_LINE_BREAK = LineBreak(
    strategy = LineBreak.Strategy.Balanced,
    strictness = LineBreak.Strictness.Normal,
    wordBreak = LineBreak.WordBreak.Default
)

/**
 * 머티리얼 [androidx.compose.material3.Text]와 같은 글 상자인데, 한글 낱말 안에서는 줄이 바뀌지 않는다([KoreanWords]).
 * 화면의 글은 모두 이것을 쓴다(`import ...ui.components.Text`). 이름과 인자가 같아서 쓰는 쪽은 가져오는 줄만 다르다.
 */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current
) {
    val shown = remember(text) { KoreanWords.keepTogether(text) }
    val lineStyle = remember(style) {
        if (style.lineBreak == LineBreak.Unspecified) style.copy(lineBreak = BALANCED_LINE_BREAK) else style
    }
    androidx.compose.material3.Text(
        text = shown,
        // 보이는 글만 다르다. 접근성과 시험이 읽는 글은 넘겨 받은 글 그대로 둔다(바깥 semantics가 머티리얼 글 상자 안쪽의 것을 이긴다).
        modifier = if (shown == text) modifier else modifier.semantics { this.text = AnnotatedString(text) },
        color = color,
        fontSize = fontSize,
        fontStyle = fontStyle,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        letterSpacing = letterSpacing,
        textDecoration = textDecoration,
        textAlign = textAlign,
        lineHeight = lineHeight,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        onTextLayout = onTextLayout,
        style = lineStyle
    )
}

/** 꾸민 글([AnnotatedString], 단어를 누르는 영어 글 등)은 그대로 그린다. */
@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current
) {
    androidx.compose.material3.Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        fontStyle = fontStyle,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        letterSpacing = letterSpacing,
        textDecoration = textDecoration,
        textAlign = textAlign,
        lineHeight = lineHeight,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        inlineContent = inlineContent,
        onTextLayout = onTextLayout,
        style = style
    )
}

/**
 * 머티리얼 기본 스낵바와 같은 모양(바깥 여백 12dp 포함)인데 글을 [Text]로 그린다(낱말 안에서 줄이 바뀌지 않게).
 * 이 앱의 스낵바는 단추 없는 알림 글뿐이다. 그래도 나중에 누르는 단추([SnackbarVisuals.actionLabel])나 닫기 단추
 * ([SnackbarVisuals.withDismissAction])가 있는 스낵바가 생기면 머티리얼 기본 스낵바를 그대로 그려 단추를 빠뜨리지 않는다.
 */
@Composable
fun KoreanSnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(hostState, modifier) { data ->
        if (data.visuals.actionLabel != null || data.visuals.withDismissAction) {
            Snackbar(data)
        } else {
            Snackbar(modifier = Modifier.padding(12.dp)) { Text(data.visuals.message) }
        }
    }
}
