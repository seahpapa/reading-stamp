package com.syntaxerror.readingstamp.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 실제 기기에서 엉뚱한 문장이 나왔던 사진(THE KIDS TIMES 「The Spider That Lives Underwater」)의
 * OCR 결과를 그대로 옮긴 픽스처로 후처리 파이프라인을 검증한다.
 *
 * 사진 구성: 위쪽 기사 본문(정답) + 아래 빨간 박스 Word Tips 단어장 + 맨 아래 요일별 스케줄 표
 * + 왼쪽 세로 사진 캡션. 좌표는 1125×1500 기준 픽셀 근사값이다.
 */
class OcrPostProcessorTest {

    // ---------------------------------------------------------------- 정답 본문

    private val bodyLines = listOf(
        line("Most spiders stay on land, but the diving bell spider", 530, 390, 1015, 422),
        line("makes its home underwater! First, it spins a silk", 528, 425, 1015, 457),
        line("shelter among water plants. Then it swims to the", 528, 460, 1000, 492),
        line("surface, collects air on its body, and carries it back to", 528, 495, 1010, 527),
        line("the shelter. The spider releases the air inside, creating", 528, 530, 1010, 562),
        line("a bubble that works like an underwater breathing", 528, 565, 1010, 597),
        line("space. The bubble also collects oxygen from the surrounding water. This", 210, 600, 1010, 632),
        line("allows the spider to stay underwater for long periods and spend almost its", 210, 635, 1010, 667),
        line("entire life in its air-filled home!", 210, 670, 640, 702)
    )

    private val expectedSentences = listOf(
        "Most spiders stay on land, but the diving bell spider makes its home underwater!",
        "First, it spins a silk shelter among water plants.",
        "Then it swims to the surface, collects air on its body, and carries it back to the shelter.",
        "The spider releases the air inside, creating a bubble that works like an underwater breathing space.",
        "The bubble also collects oxygen from the surrounding water.",
        "This allows the spider to stay underwater for long periods and spend almost its entire life in its air-filled home!"
    )

    // ------------------------------------------------- 앱이 실제로 뽑았던 깨진 단어장 줄

    private val wordTipsLines = listOf(
        line("diving bel spider 0l / spin (40129) 2\\C / silk", 480, 760, 1000, 790),
        line("400A/ shelter 4, #7}e 7 surface / collect 9oct / carry", 480, 795, 1000, 825),
        line("94öCH / release LHHLHCH / bubble 7| =(GR) / breathing space 9A", 480, 830, 1000, 860),
        line("3/oxygen / surrounding 4°|7 allow", 480, 865, 900, 895),
        line("~Al öEt / period |2/", 480, 900, 700, 930)
    )

    // ---------------------------------------------------------- 세로 캡션·표·머리글

    private val noiseLines = listOf(
        line("By Younjer Schulte Bapl, Own work, CC BY-SA 3.0, commons.wikimedia.org/w/index.php?curid=5568070", 150, 380, 175, 590),
        line("Thursday, November 26, 2026", 150, 60, 420, 85),
        line("Aha!", 560, 55, 620, 80),
        line("Lv.3", 700, 58, 740, 80),
        line("The KIDS TIMES 7", 820, 55, 1010, 85),
        line("The Spider That Lives", 180, 130, 780, 200),
        line("Underwater", 165, 215, 870, 300),
        line("Word Tips", 280, 745, 400, 773),
        line("For The Kids Times", 880, 715, 1010, 743),
        line("11월 23일 ~ 11월 27일", 560, 1035, 820, 1060),
        line("LEVEL", 500, 1065, 560, 1085),
        line("MON", 600, 1065, 640, 1085),
        line("TUE", 700, 1065, 740, 1085),
        line("Global News", 600, 1080, 700, 1105),
        line("Aha!", 700, 1080, 745, 1105),
        line("People", 760, 1080, 820, 1105),
        line("Think Together", 860, 1080, 980, 1130),
        line("Focus", 990, 1080, 1050, 1105),
        line("National News", 600, 1160, 700, 1185),
        line("Photo News", 700, 1160, 780, 1185),
        line("Let's Go", 800, 1160, 860, 1185),
        line("Science", 880, 1160, 940, 1185),
        line("Culture", 980, 1160, 1040, 1185),
        line("Together", 820, 1110, 900, 1135)
    )

    private val allLines = bodyLines + wordTipsLines + noiseLines

    // ------------------------------------------------------------------ 테스트

    @Test
    fun `본문 문장 6개가 순서대로 복원된다`() {
        val body = OcrPostProcessor.process(allLines)

        assertEquals(expectedSentences, body.sentences)
        assertEquals(6, body.sentences.size)
    }

    @Test
    fun `깨진 단어장 줄은 한 줄도 남지 않는다`() {
        val body = OcrPostProcessor.process(allLines)
        val kept = OcrPostProcessor.filterLines(allLines).map { it.text }

        for (junk in wordTipsLines) {
            assertEquals("깨진 줄이 남았다: ${junk.text}", -1, kept.indexOf(junk.text))
            assertFalse(
                "깨진 줄이 본문에 섞였다: ${junk.text}",
                body.paragraphs.any { it.contains(junk.text.take(12)) }
            )
        }
    }

    @Test
    fun `표 셀과 세로 캡션과 제목은 본문으로 채택되지 않는다`() {
        val body = OcrPostProcessor.process(allLines)
        val keptText = (body.paragraphs + body.sentences).joinToString(" ")

        for (noise in listOf("Together", "Global News", "Aha!", "Word Tips", "Underwater", "LEVEL", "For The Kids Times", "by Younjer")) {
            assertFalse("표/머리글이 본문에 섞였다: $noise", keptText.contains(noise))
        }
        // 세로 캡션은 줄 단계에서 바로 빠진다.
        val kept = OcrPostProcessor.filterLines(allLines).map { it.text }
        assertFalse(kept.any { it.startsWith("By Younjer") })
    }

    @Test
    fun `한글과 깨진 문자 비율로 단어장 줄을 거른다`() {
        for (junk in wordTipsLines) {
            assertFalse("통과하면 안 되는 줄: ${junk.text}", OcrPostProcessor.isBodyCandidateLine(junk))
        }
        assertFalse(
            OcrPostProcessor.isBodyCandidateLine(line("11월 23일 ~ 11월 27일", 560, 1035, 820, 1060))
        )
        assertFalse(OcrPostProcessor.isBodyCandidateLine(line("Aha!", 560, 55, 620, 80)))
        assertFalse(OcrPostProcessor.isBodyCandidateLine(line("LEVEL", 500, 1065, 560, 1085)))
    }

    @Test
    fun `세로로 긴 줄은 방향만으로 거른다`() {
        val caption = line(
            "By Younjer Schulte Bapl, Own work, CC BY-SA 3.0",
            150, 380, 175, 590
        )
        assertTrue(caption.height > caption.width)
        assertFalse(OcrPostProcessor.isBodyCandidateLine(caption))
    }

    @Test
    fun `본문 줄은 모두 후보로 남는다`() {
        for (body in bodyLines) {
            assertTrue("본문 줄이 걸렸다: ${body.text}", OcrPostProcessor.isBodyCandidateLine(body))
        }
    }

    @Test
    fun `사진을 감싸며 들여쓰기가 달라도 한 문단으로 묶인다`() {
        val paragraphs = OcrPostProcessor.groupIntoParagraphs(bodyLines)

        assertEquals(1, paragraphs.size)
        assertEquals(9, paragraphs.first().size)
    }

    @Test
    fun `깨진 문자열은 영어 산문으로 인정하지 않는다`() {
        assertFalse(
            OcrPostProcessor.isProseSentence(
                "94öCH release LHHLHCH bubble 7| =(GR) / breathing space 9A"
            )
        )
        assertFalse(OcrPostProcessor.isProseSentence("LHHLHCH GR 0l 2\\C 40129 9oct #7}e"))
        assertFalse(OcrPostProcessor.isProseSentence("Together"))
        assertFalse(OcrPostProcessor.isProseSentence("Global News"))
        assertFalse(OcrPostProcessor.isProseSentence("The Spider That Lives Underwater"))
    }

    @Test
    fun `정답 문장은 모두 영어 산문으로 인정한다`() {
        for (sentence in expectedSentences) {
            assertTrue("걸리면 안 되는 문장: $sentence", OcrPostProcessor.isProseSentence(sentence))
        }
    }

    @Test
    fun `본문이 없으면 빈 결과를 돌려준다`() {
        val body = OcrPostProcessor.process(wordTipsLines + noiseLines)

        assertTrue(body.isEmpty)
        assertTrue(body.paragraphs.isEmpty())
        assertTrue(body.totalLines > 0)
    }

    @Test
    fun `인쇄물의 굽은 따옴표도 정상 문장으로 처리한다`() {
        val sentence = "The spider doesn\u2019t swim \u2014 it \u201Cwalks\u201D on water and waits."
        assertTrue(OcrPostProcessor.isProseSentence(sentence))
    }

    @Test
    fun `빈 입력과 좌표가 없는 줄은 안전하게 무시한다`() {
        assertTrue(OcrPostProcessor.process(emptyList()).isEmpty)
        assertFalse(OcrPostProcessor.isBodyCandidateLine(line("Most spiders stay on land, but", 10, 10, 10, 40)))
        assertFalse(OcrPostProcessor.isBodyCandidateLine(line("   ", 10, 10, 300, 40)))
    }

    @Test
    fun `한글 인식기 결과의 한글 줄은 버린다`() {
        // 한국어 모델로 바꾸면 단어장의 한글이 진짜 한글로 나온다. 라틴 인식기의 깨진 문자열과 달리
        // 이제는 한글 검사만으로 확실히 걸러진다.
        val koreanWordTips = listOf(
            line("물밑에 사는 거미 diving bell spider 물거미 / spin (거미줄을) 치다 / silk", 480, 760, 1000, 790),
            line("거미실 / shelter 은신처, 보금자리 / surface 수면 / collect 모아 더 / carry", 480, 795, 1000, 825),
            line("말하기 / 듣기 실력을 회상영어 / 전화영어로 준비하자!", 170, 950, 470, 1050)
        )
        val body = OcrPostProcessor.process(bodyLines + koreanWordTips)

        assertEquals(expectedSentences, body.sentences)
        for (line in koreanWordTips) {
            assertTrue("한글 줄이 후보로 남았다: ${line.text}", !OcrPostProcessor.isBodyCandidateLine(line))
        }
    }

    @Test
    fun `잡음 토큰을 걸러 낸다`() {
        // 특수기호\n        assertTrue(OcrPostProcessor.isNoisyToken("2\\C"))
        assertTrue(OcrPostProcessor.isNoisyToken("7|"))
        assertTrue(OcrPostProcessor.isNoisyToken("=(GR)"))
        assertTrue(OcrPostProcessor.isNoisyToken("94öCH"))
        // 영문+숫자 뒤섞임
        assertTrue(OcrPostProcessor.isNoisyToken("40OA"))
        assertTrue(OcrPostProcessor.isNoisyToken("9oct"))
        // 모음 없이 자음만 이어진 조각
        assertTrue(OcrPostProcessor.isNoisyToken("LHHLHCH"))

        // 정상 단어는 잡음이 아니다.
        assertFalse(OcrPostProcessor.isNoisyToken("air-filled"))
        assertFalse(OcrPostProcessor.isNoisyToken("don't"))
        assertFalse(OcrPostProcessor.isNoisyToken("home!"))
        assertFalse(OcrPostProcessor.isNoisyToken("3D"))
        assertFalse(OcrPostProcessor.isNoisyToken("spider"))
        // 언론문에서 흔한 약어·숫자 표기는 살린다.
        assertFalse(OcrPostProcessor.isNoisyToken("U.S."))
        assertFalse(OcrPostProcessor.isNoisyToken("e.g.,"))
        assertFalse(OcrPostProcessor.isNoisyToken("3,000"))
    }

    @Test
    fun `잡음 토큰이 섮인 문장은 산문으로 인정하지 않는다`() {
        assertFalse(
            OcrPostProcessor.isProseSentence(
                "Then it swims to the surface 9oct collects air on its body and carries it back."
            )
        )
        assertFalse(
            OcrPostProcessor.isProseSentence(
                "The spider releases the air inside creating a bubble 7| that works like a space."
            )
        )
    }

    private fun line(text: String, left: Int, top: Int, right: Int, bottom: Int) =
        OcrLine(text, left, top, right, bottom)
}
