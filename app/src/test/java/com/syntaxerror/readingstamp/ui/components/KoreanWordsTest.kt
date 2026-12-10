package com.syntaxerror.readingstamp.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [KoreanWords.keepTogether]: 한글 낱말 안쪽에는 낱말 접착 문자를 끼워 줄이 바뀌지 않게 하고, 빈칸과 문장부호 자리는 그대로 둔다.
 * 화면 없이 JVM에서 시험한다. 접착 문자와 줄이 바뀌지 않는 빈칸은 눈에 보이지 않아서 시험 글에서는 [joiner]와 [noBreak]로 쓴다.
 */
class KoreanWordsTest {

    private val joiner = KoreanWords.JOINER
    private val noBreak = KoreanWords.NO_BREAK_SPACE

    @Test
    fun `한글 낱말은 글자 사이마다 접착 문자를 끼운다`() {
        assertEquals("정${joiner}보${joiner}를", KoreanWords.keepTogether("정보를"))
        assertEquals("원${joiner}어${joiner}민 먼${joiner}저 듣${joiner}기", KoreanWords.keepTogether("원어민 먼저 듣기"))
    }

    @Test
    fun `빈칸과 문장부호 자리는 줄을 바꿀 수 있게 그대로 둔다`() {
        assertEquals("또${joiner}박 리${joiner}딩, 좋${joiner}아${joiner}요.", KoreanWords.keepTogether("또박 리딩, 좋아요."))
    }

    @Test
    fun `한글에 붙은 숫자와 영어는 한 낱말이다`() {
        assertEquals("5${joiner}회", KoreanWords.keepTogether("5회"))
        assertEquals("40MB${joiner}는", KoreanWords.keepTogether("40MB는"))
        assertEquals("mp3${joiner}를", KoreanWords.keepTogether("mp3를"))
        assertEquals("1${joiner}분 10${joiner}초", KoreanWords.keepTogether("1분 10초"))
    }

    @Test
    fun `가운뎃점으로 이은 낱말은 한 덩어리다`() {
        assertEquals(
            "문${joiner}자${joiner}·${joiner}카${joiner}톡${joiner}으${joiner}로 나${joiner}가${joiner}요",
            KoreanWords.keepTogether("문자·카톡으로 나가요")
        )
    }

    @Test
    fun `띄어 쓴 가운뎃점은 앞뒤에서 줄을 바꿀 수 있다`() {
        assertEquals("카${joiner}메${joiner}라 · 갤${joiner}러${joiner}리", KoreanWords.keepTogether("카메라 · 갤러리"))
    }

    @Test
    fun `닫는 괄호와 따옴표 뒤에 붙은 한글은 괄호에 붙는다`() {
        assertEquals("(구${joiner}글)${joiner}는", KoreanWords.keepTogether("(구글)는"))
        assertEquals("‘제${joiner}목’${joiner}에", KoreanWords.keepTogether("‘제목’에"))
        assertEquals("[한${joiner}글]${joiner}을", KoreanWords.keepTogether("[한글]을"))
    }

    @Test
    fun `여는 괄호 앞에서는 줄을 바꿀 수 있다`() {
        assertEquals("번${joiner}역(구${joiner}글", KoreanWords.keepTogether("번역(구글"))
    }

    @Test
    fun `한 글자 한글 낱말과 숫자 사이 빈칸은 줄이 바뀌지 않는 빈칸이 된다`() {
        assertEquals("(약${noBreak}40MB)${joiner}는", KoreanWords.keepTogether("(약 40MB)는"))
        assertEquals("주${noBreak}5${joiner}회", KoreanWords.keepTogether("주 5회"))
        assertEquals("총${noBreak}3${joiner}장", KoreanWords.keepTogether("총 3장"))
        assertEquals("약${noBreak}40MB", KoreanWords.keepTogether("약 40MB"))
    }

    @Test
    fun `수와 있어요 없어요 사이 빈칸은 줄이 바뀌지 않는 빈칸이 된다`() {
        assertEquals("할 수${noBreak}있${joiner}어${joiner}요", KoreanWords.keepTogether("할 수 있어요"))
        assertEquals(
            "되${joiner}돌${joiner}릴 수${noBreak}없${joiner}어${joiner}요.",
            KoreanWords.keepTogether("되돌릴 수 없어요.")
        )
    }

    @Test
    fun `수나 숫자 앞이 아닌 한 글자 낱말 뒤의 빈칸은 그대로 둔다`() {
        assertEquals("이 기${joiner}기", KoreanWords.keepTogether("이 기기"))
        assertEquals("수 많${joiner}아${joiner}요", KoreanWords.keepTogether("수 많아요"))
    }

    @Test
    fun `두 글자 이상 낱말과 숫자 사이 빈칸은 그대로 둔다`() {
        assertEquals("연${joiner}속 12${joiner}일${joiner}째", KoreanWords.keepTogether("연속 12일째"))
        assertEquals("이${joiner}달 9${joiner}회", KoreanWords.keepTogether("이달 9회"))
    }

    @Test
    fun `한글이 없는 글은 같은 객체를 돌려준다`() {
        for (text in listOf("", "a", "Hello, world 40MB", "en-US 0.85x", "00:18", "1 / 3", "🎧 ⭐")) {
            assertSame(text, KoreanWords.keepTogether(text))
        }
    }

    @Test
    fun `글자가 하나인 글과 바꿀 곳이 없는 한글은 같은 객체를 돌려준다`() {
        for (text in listOf("가", "아", "녹 음", "가 나 다", "기 타.")) {
            assertSame(text, KoreanWords.keepTogether(text))
        }
    }

    @Test
    fun `이미 바꾼 글에 다시 불러도 같은 글이 나온다`() {
        for (text in listOf("정보를 보내요", "(약 40MB)는", "문자·카톡으로 나가요.", "‘제목’에 다시 올리던 녹음", "주 5회 · 하루 10분")) {
            val once = KoreanWords.keepTogether(text)
            assertEquals(once, KoreanWords.keepTogether(once))
        }
    }

    @Test
    fun `접착 문자를 빼고 줄이 바뀌지 않는 빈칸을 빈칸으로 되돌리면 넘겨 준 글이다`() {
        val samples = listOf(
            "모든 기록은 이 기기 안에 저장돼요. 공유를 누를 때만 문자·카톡으로 나가요.",
            "한국어 번역 데이터(약 40MB)는 처음 한 번 구글에서 받아요.",
            "사진을 등록하면 영어 본문을 원어민 발음으로 들려줘요",
            "한국어 번역 데이터를 받고 있어요 (약 40MB, 한 번만)",
            "‘Kids Times’에 다시 올리던 녹음이 저장되지 않았어요.",
            "녹음과 사진은 이 기기 안에 저장돼요. 백업 파일로 다른 기기에 옮길 수 있어요.",
            "녹음 파일과 사진도 함께 지워지며, 되돌릴 수 없어요.",
            "목표: 주 5회 · 하루 10분",
            "녹음 1건 · 3.5 MB 사용 중",
            "12/08 첫 녹음 (0:45)"
        )
        for (sample in samples) {
            val joined = KoreanWords.keepTogether(sample)
            assertTrue("글자가 바뀌었다: $sample", joined.length >= sample.length)
            assertEquals(sample, joined.replace(joiner.toString(), "").replace(noBreak, ' '))
        }
    }

    @Test
    fun `한글 낱말 안에는 접착 문자가 아닌 줄바꿈 자리가 남지 않는다`() {
        // 접착 문자가 아닌 글자끼리 붙은 한글 글자 쌍이 없다: 글자 쌍 사이에는 늘 접착 문자가 있다.
        val joined = KoreanWords.keepTogether("모든 기록은 이 기기 안에 저장돼요. 공유를 누를 때만 문자·카톡으로 나가요.")
        for (i in 1 until joined.length) {
            val before = joined[i - 1]
            val current = joined[i]
            if (before.isLetterOrDigit() && current.isLetterOrDigit()) {
                throw AssertionError("낱말 안의 줄바꿈 자리가 남았다: '$before$current' (자리 $i)")
            }
        }
    }

    /** 코드 포인트로 글을 만든다(풀어 쓴 자모나 이모지는 소스에 그대로 적기 어렵다). */
    private fun codes(vararg codePoints: Int): String = String(codePoints, 0, codePoints.size)

    @Test
    fun `풀어 쓴 한글 자모 글은 그대로 둔다`() {
        // NFD로 풀어 쓴 "한글": 초성 ᄒ 중성 ᅡ 종성 ᆫ, 초성 ᄀ 중성 ᅳ 종성 ᆯ. 자모 사이에 접착 문자를 끼우면 글자로 합쳐지지 않는다.
        val decomposed = codes(0x1112, 0x1161, 0x11AB, 0x1100, 0x1173, 0x11AF)
        assertSame(decomposed, KoreanWords.keepTogether(decomposed))
        val twoWords = decomposed + " " + decomposed
        assertSame(twoWords, KoreanWords.keepTogether(twoWords))
    }

    @Test
    fun `음절 글자 뒤에 붙은 모음 받침 자모도 건드리지 않는다`() {
        // "하" 뒤에 받침 자모 ᆫ이 붙으면 합쳐져 "한"이 된다.
        val withTail = codes(0xD558, 0x11AB)
        assertSame(withTail, KoreanWords.keepTogether(withTail))
    }

    @Test
    fun `호환 자모는 지금처럼 글자 사이에 접착 문자를 끼운다`() {
        assertEquals("ㅋ${joiner}ㅋ${joiner}ㅋ", KoreanWords.keepTogether("ㅋㅋㅋ"))
    }

    @Test
    fun `이모지 곁의 한글은 짝 글자를 깨지 않는다`() {
        val emoji = codes(0x1F600) // UTF-16에서는 짝 글자 둘이다
        val between = "한" + emoji + "글"
        assertSame(between, KoreanWords.keepTogether(between))
        assertEquals("한${joiner}글" + emoji, KoreanWords.keepTogether("한글" + emoji))
        assertEquals(emoji + "한${joiner}글", KoreanWords.keepTogether(emoji + "한글"))
    }

    @Test
    fun `글자인 보충 문자 곁의 한글에는 접착 문자를 끼우지 않는다`() {
        val mathBoldA = codes(0x1D400) // 짝 글자 둘로 된 글자
        val text = mathBoldA + "한"
        assertSame(text, KoreanWords.keepTogether(text))
    }

    @Test
    fun `줄바꿈 글자 곁의 한글은 줄바꿈 자리를 그대로 둔다`() {
        val lf = 10.toChar()
        val cr = 13.toChar()
        val one = "한" + lf + "글"
        assertSame(one, KoreanWords.keepTogether(one))
        assertEquals("정${joiner}보${joiner}를" + lf + "보${joiner}내${joiner}요", KoreanWords.keepTogether("정보를" + lf + "보내요"))
        assertEquals("한${joiner}글" + cr + lf + "한${joiner}글", KoreanWords.keepTogether("한글" + cr + lf + "한글"))
    }

    @Test
    fun `이미 접착 문자나 줄이 바뀌지 않는 빈칸이 든 글에는 겹쳐 끼우지 않는다`() {
        val already = "정${joiner}보${joiner}를 (약${noBreak}40MB)${joiner}는"
        assertSame(already, KoreanWords.keepTogether(already))
        val twice = "정${joiner}${joiner}보"
        assertSame(twice, KoreanWords.keepTogether(twice))
        // 반만 들어 있으면 모자란 곳만 채우고 있던 것은 그대로 둔다.
        assertEquals("정${joiner}보${joiner}를", KoreanWords.keepTogether("정${joiner}보를"))
        assertEquals("약${noBreak}40MB", KoreanWords.keepTogether("약${noBreak}40MB"))
    }
}
