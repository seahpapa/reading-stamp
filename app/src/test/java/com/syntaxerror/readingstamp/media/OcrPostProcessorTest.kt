package com.syntaxerror.readingstamp.media

import com.syntaxerror.readingstamp.media.KidsTimesFixture.allLines
import com.syntaxerror.readingstamp.media.KidsTimesFixture.bodyLines
import com.syntaxerror.readingstamp.media.KidsTimesFixture.noiseLines
import com.syntaxerror.readingstamp.media.KidsTimesFixture.wordTipsLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 실제 기기에서 엉뚱한 문장이 나왔던 사진(THE KIDS TIMES 「The Spider That Lives Underwater」)의
 * OCR 결과를 그대로 옮긴 픽스처([KidsTimesFixture])로 후처리 파이프라인을 검증한다.
 */
class OcrPostProcessorTest {

    // ---------------------------------------------------------------- 정답 본문

    private val expectedSentences = listOf(
        "Most spiders stay on land, but the diving bell spider makes its home underwater!",
        "First, it spins a silk shelter among water plants.",
        "Then it swims to the surface, collects air on its body, and carries it back to the shelter.",
        "The spider releases the air inside, creating a bubble that works like an underwater breathing space.",
        "The bubble also collects oxygen from the surrounding water.",
        "This allows the spider to stay underwater for long periods and spend almost its entire life in its air-filled home!"
    )

    // ------------------------------------------------------------------ 테스트

    @Test
    fun `본문 문장 6개가 순서대로 복원된다`() {
        val body = OcrPostProcessor.process(allLines)

        assertEquals(expectedSentences, body.sentences)
        assertEquals(6, body.sentences.size)
    }

    @Test
    fun `책 모드로 읽어도 본문 문장을 모두 찾는다`() {
        // 종류의 처음 값은 영어책(BOOK)이라 아이가 종류를 고르지 않고 신문 쪽을 찍을 수 있다.
        val body = OcrPostProcessor.process(allLines, OcrProfile.BOOK)

        for (sentence in expectedSentences) {
            assertTrue("책 모드에서 본문 문장을 잃었다: $sentence", sentence in body.sentences)
        }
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
        // 특수기호
        assertTrue(OcrPostProcessor.isNoisyToken("2\\C"))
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
    fun `잡음 토큰이 섞인 문장은 산문으로 인정하지 않는다`() {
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

    // ------------------------------------------ 그림책·두 단 지면·숫자 낱말·약어·말줄임표·짧은 줄

    @Test
    fun `책 모드에서는 그림책의 짧은 문장을 살린다`() {
        val page = listOf(
            line("Tom has a red ball.", 100, 100, 640, 160),
            line("He kicks the ball.", 100, 180, 610, 240),
            line("The ball goes far.", 100, 260, 600, 320),
            line("Tom is happy.", 100, 340, 470, 400)
        )

        val body = OcrPostProcessor.process(page, OcrProfile.BOOK)

        assertEquals(
            listOf("Tom has a red ball.", "He kicks the ball.", "The ball goes far.", "Tom is happy."),
            body.sentences
        )
    }

    @Test
    fun `21st가 든 첫 줄도 버리지 않는다`() {
        val lines = listOf(
            line("In the 21st century, many children read books and news on", 100, 100, 1000, 132),
            line("tablets and phones, but paper books are still loved by many.", 100, 137, 1010, 169)
        )

        val first = OcrPostProcessor.process(lines, OcrProfile.NEWS).sentences.firstOrNull().orEmpty()

        assertTrue("첫 문장: $first", first.startsWith("In the 21st century"))
        // 서수·연대·글자-숫자 하이픈·시각·금액·퍼센트는 잡음이 아니다.
        for (token in listOf("21st", "2nd", "1990s", "'90s", "COVID-19", "7:30", "\$3.50", "50%")) {
            assertFalse("잡음으로 본 낱말: $token", OcrPostProcessor.isNoisyToken(token))
        }
    }

    @Test
    fun `두 단 지면은 왼쪽 단을 끝까지 읽고 오른쪽 단을 읽는다`() {
        val left1 = line("The left column tells the story of a little fox.", 60, 100, 520, 130, block = 0)
        val left2 = line("The fox lives in a quiet forest near the river.", 60, 135, 520, 165, block = 0)
        val right1 = line("The right column tells the story of a big bear.", 580, 100, 1040, 130, block = 1)
        val right2 = line("The bear sleeps in a warm cave all winter long.", 580, 135, 1040, 165, block = 1)

        // ML Kit이 돌려준 순서처럼 위 줄끼리, 아래 줄끼리 섞어 넣는다.
        val body = OcrPostProcessor.process(listOf(left1, right1, left2, right2))

        assertEquals(listOf(left1.text, left2.text, right1.text, right2.text), body.sentences)
    }

    // JVM 메서드 이름에는 '.'을 쓸 수 없어 이름에서만 점을 뺐다(입력과 기대값은 그대로).
    @Test
    fun `Mr와 US 뒤에서 문장을 자르지 않는다`() {
        assertEquals(
            listOf("Mr. Kim went to the U.S. last year.", "He liked it."),
            OcrPostProcessor.splitSentences("Mr. Kim went to the U.S. last year. He liked it.")
        )
        // 한 글자 대문자 + 점(이름 머리글자) 뒤에서도 자르지 않는다.
        assertEquals(
            listOf("J. K. Rowling wrote a book."),
            OcrPostProcessor.splitSentences("J. K. Rowling wrote a book.")
        )
        // 약어는 모음 검사에서 빠지므로 짧은 책 문장이 Dr. 때문에 버려지지 않는다.
        assertTrue(OcrPostProcessor.isProseSentence("Dr. Bear is here.", OcrProfile.BOOK))
    }

    @Test
    fun `말줄임표와 악센트 글자가 든 문장을 살린다`() {
        val lines = listOf(
            line("She waited\u2026 and waited for the little caf\u00E9 on the corner to open its doors.", 100, 100, 1040, 132)
        )

        val body = OcrPostProcessor.process(lines, OcrProfile.NEWS)

        assertEquals(1, body.sentences.size)
        // 말줄임표(…)는 마침표 세 개로 바뀌고, 악센트 글자는 그대로 남는다.
        assertEquals(
            "She waited... and waited for the little caf\u00E9 on the corner to open its doors.",
            body.sentences.single()
        )
        // 말줄임표 뒤에 대문자로 시작하는 낱말이 오면 거기서 자른다.
        assertEquals(
            listOf("She waited...", "Then the door opened."),
            OcrPostProcessor.splitSentences("She waited\u2026 Then the door opened.")
        )
        // 모음은 악센트를 뗀 뒤 본다(Björk → Bjork).
        assertFalse(OcrPostProcessor.isNoisyToken("Bj\u00F6rk"))
    }

    @Test
    fun `문단 끝의 한 단어 줄도 앞 문장에 붙는다`() {
        val lines = listOf(
            line("The children watched the colorful fish swim deep", 100, 100, 900, 130),
            line("underwater.", 100, 135, 260, 165)
        )

        // 신문 모드: 한 단어라 짧은 줄이지만 같은 블록의 남은 줄 바로 아래라 남고, 그 줄과 한 문단이 된다.
        // (이 문장은 기능어가 the 하나뿐이라 신문 모드의 문장 검사(기능어 2개)는 넘지 못한다.)
        val kept = OcrPostProcessor.filterLines(lines, OcrProfile.NEWS)
        assertEquals(lines, kept)
        assertEquals(listOf(lines), OcrPostProcessor.groupIntoParagraphs(kept))

        // 책 모드: 문장이 underwater.로 끝난다.
        val body = OcrPostProcessor.process(lines, OcrProfile.BOOK)
        assertEquals(listOf("The children watched the colorful fish swim deep underwater."), body.sentences)
    }

    // ------------------------------------------ 블록이 나뉜 문단·두 단을 가로지르는 블록(R35·R36)

    @Test
    fun `사진을 감싸느라 두 블록으로 나뉜 문단도 문장이 끊기지 않는다`() {
        // 사진 오른쪽의 본문 여섯 줄은 블록 0, 사진 아래 넓은 세 줄은 블록 1. 나머지 줄은 ML Kit처럼 저마다 다른 블록이다.
        // "…an underwater breathing" / "space." 문장이 두 블록에 걸친다.
        val lines = bodyLines.take(6).map { it.copy(block = 0) } +
            bodyLines.drop(6).map { it.copy(block = 1) } +
            (wordTipsLines + noiseLines).mapIndexed { index, line -> line.copy(block = index + 2) }

        assertEquals(expectedSentences, OcrPostProcessor.process(lines).sentences)
    }

    @Test
    fun `두 단 위를 가로지르는 블록을 먼저 읽고 두 단은 왼쪽 단부터 읽는다`() {
        val lead = line("The big news today is about two animals that live in the same forest.", 60, 20, 1040, 52, block = 4)
        val left1 = line("The left column tells the story of a little fox.", 60, 100, 520, 130, block = 0)
        val left2 = line("The fox lives in a quiet forest near the river.", 60, 300, 520, 330, block = 1)
        val right1 = line("The right column tells the story of a big bear.", 580, 100, 1040, 130, block = 2)
        val right2 = line("The bear sleeps in a warm cave all winter long.", 580, 300, 1040, 330, block = 3)

        val body = OcrPostProcessor.process(listOf(left1, right1, lead, left2, right2))

        assertEquals(listOf(lead.text, left1.text, left2.text, right1.text, right2.text), body.sentences)
    }

    // ------------------------------------------ 하이픈 낱말·금액·퍼센트·머리글자 약어(R37)

    @Test
    fun `하이픈으로 이은 나이 표현이 든 줄도 버리지 않는다`() {
        val sentence = "A 3-year-old boy found a big shell on the beach with his dad."

        val body = OcrPostProcessor.process(listOf(line(sentence, 100, 100, 1040, 132)), OcrProfile.NEWS)

        assertEquals(listOf(sentence), body.sentences)
        assertFalse(OcrPostProcessor.isNoisyToken("10-year-old"))
        assertFalse(OcrPostProcessor.isNoisyToken("21st-century"))
    }

    @Test
    fun `천 단위 쉼표가 든 금액이 든 줄도 버리지 않는다`() {
        val sentence = "The school raised \$1,000 to buy new books for the library."

        val body = OcrPostProcessor.process(listOf(line(sentence, 100, 100, 1040, 132)), OcrProfile.NEWS)

        assertEquals(listOf(sentence), body.sentences)
    }

    @Test
    fun `소수점 퍼센트가 든 줄도 버리지 않는다`() {
        val sentence = "About 3.5% of the students in our city walk to school every day."

        val body = OcrPostProcessor.process(listOf(line(sentence, 100, 100, 1040, 132)), OcrProfile.NEWS)

        assertEquals(listOf(sentence), body.sentences)
    }

    @Test
    fun `점을 찍은 머리글자 약어 뒤에서 문장을 자르지 않는다`() {
        val sentence = "The U.N. said that every child has the right to go to school."

        val body = OcrPostProcessor.process(listOf(line(sentence, 100, 100, 1040, 132)), OcrProfile.NEWS)

        assertEquals(listOf(sentence), body.sentences)
        // 모음 글자가 없는 머리글자 약어도 잡음이 아니다.
        assertFalse(OcrPostProcessor.isNoisyToken("C.D.C."))
    }

    // ------------------------------------------ 산문 비율은 위치로 이어진 묶음으로·머리글자 약어 뒤 쉼표·옆 상자(고침 1)

    @Test
    fun `짧은 문장이 많은 블록이 한 단 안에 있어도 긴 문장을 잃지 않는다`() {
        // 한 단의 블록 둘이 바로 이어진다. 블록 1은 짧은 문장이 긴 문장보다 많지만, 산문 비율은 위치로 이어진 묶음 전체로 본다.
        val lines = listOf(
            line("Most spiders stay on land, but the diving bell spider makes", 100, 100, 1000, 132, block = 0),
            line("its home underwater in a little bubble of air.", 100, 137, 900, 169, block = 0),
            line("Do you like bugs? Many people don't. But the diving bell", 100, 174, 1000, 206, block = 1),
            line("spider is one of the most amazing bugs in the whole world.", 100, 211, 950, 243, block = 1)
        )

        val body = OcrPostProcessor.process(lines)

        assertEquals(
            listOf(
                "Most spiders stay on land, but the diving bell spider makes its home underwater in a little bubble of air.",
                "But the diving bell spider is one of the most amazing bugs in the whole world."
            ),
            body.sentences
        )
    }

    @Test
    fun `쉼표가 붙은 머리글자 약어가 든 문장을 살린다`() {
        val sentence = "The C.D.C., a health agency, said that children should wash their hands often."

        val body = OcrPostProcessor.process(listOf(line(sentence, 100, 100, 1040, 132)), OcrProfile.NEWS)

        assertEquals(listOf(sentence), body.sentences)
    }

    @Test
    fun `넓은 본문 단 옆의 좁은 상자는 본문 단을 다 읽은 뒤에 읽는다`() {
        // 지면 글자 폭 1000 가운데 본문 단이 62%, 옆 상자가 38%다. 본문 단은 띠가 아니라 왼쪽 단이다.
        val main1 = line("The main story is about a spider that lives under the water.", 100, 100, 720, 130, block = 0)
        val main2 = line("The spider carries air down to its silk home in the pond.", 100, 300, 720, 330, block = 1)
        val side1 = line("The side box tells you a fun fact about the spider.", 720, 100, 1100, 130, block = 2)
        val side2 = line("It can stay under the water for a very long time.", 720, 300, 1100, 330, block = 3)

        val body = OcrPostProcessor.process(listOf(side1, main1, side2, main2))

        assertEquals(listOf(main1.text, main2.text, side1.text, side2.text), body.sentences)
    }

    // ------------------------------------------ 글씨 크기로 제목·사진 설명·출처 빼기(작업 16)

    @Test
    fun `큰 글씨 제목은 문장 꼴이어도 본문에서 뺀다`() {
        // 제목(높이 60)이 본문(높이 30) 바로 위 같은 블록에 있다. 마침표가 없어 크기를 보지 않으면 첫 문장에 붙는다.
        val title = "Scientists Find a New Way to Help Honey Bees Live Longer"
        val lines = listOf(
            line(title, 100, 100, 1040, 160),
            line("Scientists in Korea have found a new way to keep honey bees", 100, 175, 1040, 205),
            line("healthy. They give the bees a special food made from flowers,", 100, 210, 1040, 240),
            line("and the bees now live many weeks longer than before.", 100, 245, 900, 275)
        )

        val body = OcrPostProcessor.process(lines, OcrProfile.NEWS)

        assertFalse("제목이 본문에 섞였다: ${body.sentences}", body.sentences.any { it.contains(title) })
        assertEquals(
            listOf(
                "Scientists in Korea have found a new way to keep honey bees healthy.",
                "They give the bees a special food made from flowers, and the bees now live many weeks longer than before."
            ),
            body.sentences
        )
    }

    @Test
    fun `본문보다 작은 사진 설명 줄은 뺀다`() {
        // 본문(높이 32) 아래의 사진 설명(높이 20). 그 자체로는 멀쩡한 영어 문장이다.
        val caption = line("A diving bell spider rests inside its silk bubble under the water.", 210, 720, 900, 740, block = 1)

        val body = OcrPostProcessor.process(bodyLines + caption)

        assertFalse("사진 설명이 본문에 섞였다: ${body.sentences}", body.sentences.any { it.startsWith("A diving bell spider rests") })
        assertEquals(expectedSentences, body.sentences)
    }

    @Test
    fun `글씨 크기가 모두 같으면 아무 줄도 빼지 않는다`() {
        // 작업 13의 그림책 쪽: 줄마다 높이 60이다. 기준(높이 중앙값)도 60이라 큰 줄도 작은 줄도 없다.
        val page = listOf(
            line("Tom has a red ball.", 100, 100, 640, 160),
            line("He kicks the ball.", 100, 180, 610, 240),
            line("The ball goes far.", 100, 260, 600, 320),
            line("Tom is happy.", 100, 340, 470, 400)
        )

        val body = OcrPostProcessor.process(page, OcrProfile.BOOK)

        assertEquals(4, body.sentences.size)
        assertEquals(0, body.droppedLines)
    }

    @Test
    fun `본문 바로 아래 같은 블록의 작은 출처 줄이 기사 문장을 버리게 하지 않는다`() {
        // 마지막 본문 줄(높이 32) 바로 아래, 같은 블록에 붙은 출처 줄(높이 20).
        val credit = line("Photo by Kim. Source: Seoul Daily.", 210, 705, 640, 725)

        assertEquals(expectedSentences, OcrPostProcessor.process(allLines + credit).sentences)
        // 기사 문장이 적은 묶음: 출처 줄의 짧은 문장 둘이 산문 비율을 절반 아래로 끌어내려 묶음을 통째로 버리지 않는다.
        assertEquals(
            expectedSentences.takeLast(2),
            OcrPostProcessor.process(bodyLines.takeLast(3) + credit).sentences
        )
    }

    @Test
    fun `위아래로 튀어나온 글자가 없는 끝줄은 상자가 낮아도 문장에 남는다`() {
        // 문단 끝줄 "ocean."은 글자가 모두 작은 글씨 높이(x-height)라 ML Kit이 상자를 16px로 낮게 잡는다.
        // 본문 줄(높이 32) 바로 아래 같은 블록에서 끝나지 않은 문장을 잇는다.
        val lines = bodyLines +
            line("Most other spiders would drown in a pond, a river or the", 210, 705, 1000, 737) +
            line("ocean.", 210, 748, 290, 764)

        val body = OcrPostProcessor.process(lines)

        assertEquals(expectedSentences + "Most other spiders would drown in a pond, a river or the ocean.", body.sentences)
    }

    @Test
    fun `끝나지 않은 문장을 잇는 짧은 끝줄은 상자가 낮아도 문장에 남는다`() {
        // "away."는 아래로만 튀어나와(y) ML Kit 상자가 23px로, 본문 줄(높이 32)의 0.75배인 24px보다 낮다.
        val swim = line("Most other spiders would drown if they tried to swim", 210, 705, 1000, 737)
        val away = line("away.", 210, 748, 275, 771)
        val expected = expectedSentences + "Most other spiders would drown if they tried to swim away."

        // 같은 블록에서 끝나지 않은 문장 바로 아래에 있다.
        assertEquals(expected, OcrPostProcessor.process(bodyLines + swim + away).sentences)
        // 위로 튀어나온 글자가 없는 낮은 줄(23px)은 ML Kit이 따로 블록으로 돌려줘(같은 블록의 앞 줄이 없어도) 작은 줄이 아니다.
        assertEquals(
            expectedSentences + "Most other spiders would drown if they tried to swim across a wavy sea.",
            OcrPostProcessor.process(bodyLines + swim + line("across a wavy sea.", 210, 748, 470, 771, block = 1)).sentences
        )
        // 위아래로 다 튀어나온 낮은 줄(23px)이라도 같은 블록에서 끝나지 않은 문장을 이으면 빼지 않는다.
        val byNight = line("by night.", 210, 748, 330, 771)
        assertEquals(
            expectedSentences + "Most other spiders would drown if they tried to swim by night.",
            OcrPostProcessor.process(bodyLines + swim + byNight).sentences
        )
    }

    @Test
    fun `보통 크기 줄이 세 줄보다 적으면 글씨 크기로 줄을 빼지 않는다`() {
        // 그림책 쪽: 큰 제목(높이 120) 아래 본문 한 줄(높이 60). 기준(중앙값)이 90이라 본문이 작은 줄로 보인다.
        val title = line("Tom and the Big Red Ball", 100, 100, 1000, 220)

        val kicks = OcrPostProcessor.process(listOf(title, line("Tom kicks the ball.", 100, 240, 600, 300)), OcrProfile.BOOK)
        assertTrue("본문 문장이 빠졌다: ${kicks.sentences}", kicks.sentences.any { it.endsWith("Tom kicks the ball.") })

        // 위아래로 다 튀어나온 본문 줄이 제목과 떨어져 있어도(문단 간격 밖) 빼지 않는다.
        val plays = OcrPostProcessor.process(listOf(title, line("Tom plays with a big ball.", 100, 300, 700, 360)), OcrProfile.BOOK)
        assertTrue("본문 문장이 빠졌다: ${plays.sentences}", "Tom plays with a big ball." in plays.sentences)

        // 제목 글자(29개)가 본문(14개)보다 많아 글자 수로 정한 기준도 제목 높이다. 보통 크기 줄이 제목 한 줄뿐이라 크기로 빼지 않는다.
        val longTitle = line("Tom and the Very Big Red Ball of Yarn", 100, 100, 1000, 220)
        val withIt = OcrPostProcessor.process(listOf(longTitle, line("Tom plays with it.", 100, 300, 600, 360)), OcrProfile.BOOK)
        assertTrue("본문 문장이 빠졌다: ${withIt.sentences}", "Tom plays with it." in withIt.sentences)
    }

    // ------------------------------------------ 글자 수로 정한 기준·문단마다 산문 비율·이어지는 작은 줄(고침 2)

    @Test
    fun `제목 줄이 많아도 글자 수로 정한 기준이라 본문을 지키고 제목을 찾는다`() {
        // 그림책 쪽: 큰 제목 세 줄(높이 120, 글자 19개)과 본문 두 줄(높이 60, 글자 44개). 줄 수로는 제목이 많다.
        val page = listOf(
            line("Tom and the", 100, 100, 700, 220),
            line("Big Red", 100, 230, 600, 350),
            line("Ball", 100, 360, 400, 480),
            line("Tom kicks the ball up high.", 100, 520, 800, 580, block = 1),
            line("Then it lands in the big pond.", 100, 600, 850, 660, block = 1)
        )

        val body = OcrPostProcessor.process(page, OcrProfile.BOOK)

        assertEquals(60, HeadlineFinder.medianBodyHeight(page, OcrProfile.BOOK))
        assertTrue("본문 문장이 빠졌다: ${body.sentences}", body.sentences.any { it.endsWith("Tom kicks the ball up high.") })
        assertTrue("본문 문장이 빠졌다: ${body.sentences}", "Then it lands in the big pond." in body.sentences)
        assertEquals("Tom and the Big Red Ball", HeadlineFinder.titleOf(page, OcrProfile.BOOK))
    }

    @Test
    fun `작은 라벨 줄이 많아도 글자 수로 정한 기준이라 본문을 크다고 빼지 않는다`() {
        // 본문 두 줄(높이 32)과 표 머리글 LEVEL·MON·TUE(높이 20). 줄 수로는 라벨이 많다.
        val labels = noiseLines.filter { it.text in setOf("LEVEL", "MON", "TUE") }

        val body = OcrPostProcessor.process(bodyLines.takeLast(2) + labels, OcrProfile.BOOK)

        assertEquals(
            listOf("allows the spider to stay underwater for long periods and spend almost its entire life in its air-filled home!"),
            body.sentences
        )
    }

    @Test
    fun `따로 블록인 출처 줄이 남아도 본문 문단은 제 산문 비율로 받는다`() {
        // 아래로 튀어나온 글자가 없어 작은 줄로 빠지지 않는 출처 줄(높이 20). ML Kit은 글씨 크기가 다른 줄을 따로 블록으로 돌려준다.
        // 위치로는 본문과 한 묶음이라 묶음 전체의 산문 비율은 2/5지만, 본문 문단만 보면 2/3이다.
        val credit = line("Photo: NASA. Source: AFP.", 210, 705, 640, 725, block = 1)

        assertEquals(expectedSentences.takeLast(2), OcrPostProcessor.process(bodyLines.takeLast(3) + credit).sentences)
    }

    @Test
    fun `그림책 쪽에서 문장이 끝난 줄 아래의 낮은 짧은 문장도 남긴다`() {
        // 글씨 크기가 하나인 그림책 쪽. 위로만 튀어나온 짧은 문장은 ML Kit 상자가 본문 줄(높이 60)의 0.72배쯤인 43px로 낮게 나온다.
        // 새 문장처럼 대문자로 시작해도 그 자체로 문장(산문)이므로 출처·설명 줄이 아니다.
        val funPage = listOf(
            line("Tom plays with a big dog.", 100, 100, 700, 160),
            line("The dog jumps up high.", 100, 180, 650, 240),
            line("They play all day.", 100, 260, 560, 320),
            line("It is fun.", 100, 340, 330, 383)
        )
        val cakePage = listOf(
            line("Sam has a pig.", 100, 100, 500, 160),
            line("The pig is pink.", 100, 180, 520, 240),
            line("It ate the cake.", 100, 260, 480, 303),
            line("Sam is happy.", 100, 320, 450, 380)
        )

        assertEquals(
            listOf(
                listOf("Tom plays with a big dog.", "The dog jumps up high.", "They play all day.", "It is fun."),
                listOf("Sam has a pig.", "The pig is pink.", "It ate the cake.", "Sam is happy.")
            ),
            listOf(funPage, cakePage).map { OcrPostProcessor.process(it, OcrProfile.BOOK).sentences }
        )
    }

    @Test
    fun `따옴표 말 뒤에 소문자로 잇는 낮은 줄은 문장에 남는다`() {
        // 따옴표 안 말이 !로 끝나도 소문자로 이어지면(said …) 같은 문장이다. 이어지는 줄은 위로만 튀어나와 상자가 낮다.
        val news = bodyLines +
            line("The children cheered. \"This is the best day of my life!\"", 210, 705, 1000, 737) +
            line("said one student.", 210, 748, 420, 771)
        // 그림책 쪽(본문 줄 높이 60)에서 크기로 줄을 빼도록 보통 크기 줄이 세 줄이다.
        val book = listOf(
            line("Tom has a new red ball.", 100, 100, 600, 160),
            line("He throws it up to the sky.", 100, 180, 650, 240),
            line("\"Look at my ball fly!\"", 100, 260, 560, 320),
            line("said Tom.", 100, 340, 300, 383)
        )

        assertEquals(
            listOf(
                expectedSentences + "\"This is the best day of my life!\" said one student.",
                listOf("Tom has a new red ball.", "He throws it up to the sky.", "\"Look at my ball fly!\" said Tom.")
            ),
            listOf(OcrPostProcessor.process(news).sentences, OcrPostProcessor.process(book, OcrProfile.BOOK).sentences)
        )
    }

    @Test
    fun `같은 블록에서 문장이 끝난 줄 바로 아래의 낮은 줄은 글자와 상관없이 뺀다`() {
        // 아래로 튀어나온 글자가 없는 출처 줄(높이 20)이 "…home!" 바로 아래 같은 블록에 붙었다. 앞 문장이 끝났으니 이어지는 본문이
        // 아니다. 남기면 본문 문단의 산문 비율이 2/5가 되어 기사 문장까지 잃는다.
        val credit = line("Photo: NASA. Source: AFP.", 210, 705, 640, 725)

        assertEquals(expectedSentences.takeLast(2), OcrPostProcessor.process(bodyLines.takeLast(3) + credit).sentences)
    }

    @Test
    fun `작은 줄이 둘 이어져도 끝나지 않은 문장 끝까지 남긴다`() {
        // 본문 줄(높이 32) 아래 같은 블록에 높이 23인 줄이 둘 이어지며 한 문장을 끝낸다.
        val lines = bodyLines +
            line("Most other spiders would drown in a pond, but this spider swims", 210, 705, 1000, 737) +
            line("deep into the big pond and", 210, 748, 600, 771) +
            line("brings back a big bubble.", 210, 782, 560, 805)

        val body = OcrPostProcessor.process(lines)

        assertEquals(
            expectedSentences +
                "Most other spiders would drown in a pond, but this spider swims deep into the big pond and brings back a big bubble.",
            body.sentences
        )
    }

    // ------------------------------------------ 줄 간격이 넓은 쪽(작업 15 기기 확인 F3, 에뮬레이터 ML Kit 줄 그대로)

    @Test
    fun `줄 간격이 넓은 신문 쪽에서도 끝나지 않은 문장은 다음 줄로 이어 문단 끝 문장을 잃지 않는다`() {
        // "…Teachers say the" 바로 아래 "students are reading more books every week."가 18px 아래에 있다. 남은 줄 높이 중앙값이 24라
        // 문단 간격 한계(0.7배, 16.8px)를 넘지만 앞 줄의 문장이 끝나지 않았다.
        assertEquals(
            EmulatorNewsPagesFixture.robotSentences,
            OcrPostProcessor.process(EmulatorNewsPagesFixture.robot, OcrProfile.NEWS).sentences
        )
    }

    @Test
    fun `문장이 끝난 줄 아래는 줄 사이가 문단 간격보다 넓으면 같은 크기여도 잇지 않는다`() {
        // 본문(높이 30) 아래 22px에 같은 크기의 출처 줄. 중앙값 30의 0.7배(21px)를 넘고 앞 문장이 끝났으니 다른 문단이다.
        // 이으면 한 문단의 산문 비율이 1/3이 되어 기사 문장까지 잃는다.
        val article = line("The children planted ten small trees in the school garden last spring.", 100, 100, 1040, 130)
        val credit = line("Photo: Kim Min. Source: City Daily.", 100, 152, 600, 182)

        assertEquals(listOf(article.text), OcrPostProcessor.process(listOf(article, credit), OcrProfile.NEWS).sentences)
    }

    @Test
    fun `줄 간격이 넓은 신문 쪽에서 신문 이름·제목·날짜·사진 설명·출처는 빼고 본문 여섯 문장을 읽는다`() {
        assertEquals(
            EmulatorNewsPagesFixture.penguinsSentences,
            OcrPostProcessor.process(EmulatorNewsPagesFixture.penguins, OcrProfile.NEWS).sentences
        )
    }

    // ------------------------------------------ 넓은 줄 간격은 같은 블록에서 줄이 차서 넘어간 문장만 잇는다(R51, 검토 Important 1)
    // 본문은 높이 25 줄이라 문단 간격 한계가 17.5px이다. 아래 줄들은 그보다 넓고 줄 높이보다는 좁게 떨어져 있으며 마침표로 끝나지 않는다.

    @Test
    fun `마침표 없는 바이라인은 따로 블록이든 본문 블록이든 본문 첫 문장에 붙지 않는다`() {
        // 본문 20px 위, 본문과 같은 높이 25.
        val ownBlock = line("By Mina Park, Kids Times reporter", 100, 100, 600, 125, block = 0)
        val bodyBlock = ownBlock.copy(block = 1)

        assertEquals(looseBodySentences, OcrPostProcessor.process(listOf(ownBlock) + looseBody(top = 145, firstBlock = 1)).sentences)
        // 본문 블록의 첫 줄이어도 오른쪽 끝이 짧다(줄이 차서 넘어간 것이 아니다).
        assertEquals(looseBodySentences, OcrPostProcessor.process(listOf(bodyBlock) + looseBody(top = 145, firstBlock = 1)).sentences)
    }

    @Test
    fun `괄호로 끝나는 사진 설명 줄은 본문 첫 문장에 붙지 않는다`() {
        // 문장을 끝내는지 볼 때 닫는 괄호를 떼면 "Library"라 끝나지 않은 문장처럼 보인다. 본문 22px 위, 높이 20, 따로 블록.
        val caption = line(
            "A small robot listens to a student reading a picture book. (Photo: City Library)",
            100, 100, 900, 120, block = 0
        )

        val sentences = OcrPostProcessor.process(listOf(caption) + looseBody(top = 142, firstBlock = 1)).sentences

        assertTrue("본문 문장에 사진 설명이 붙었다: $sentences", looseBodySentences.all { it in sentences })
    }

    @Test
    fun `마침표를 잃은 문단 끝 줄 아래의 출처 줄은 그 문장에 붙지 않는다`() {
        // 마지막 줄의 마침표를 OCR이 놓쳤다. 그 아래 20px, 높이 22, 따로 블록인 출처 줄.
        val lastLine = "turn standing on the outside of the group, and then it moves back to the warm middle"
        val credit = line("Written by Mina Park, Kids Times reporter", 700, 292, 1100, 314, block = 3)

        assertEquals(
            looseBodySentences.dropLast(1) + "Each bird takes a turn standing on the outside of the group, and then it moves back to the warm middle",
            OcrPostProcessor.process(looseBody(top = 100, firstBlock = 1, lastText = lastLine, lastRight = 900) + credit).sentences
        )
    }

    @Test
    fun `본문만큼 넓은 부제 줄도 따로 블록이면 본문 첫 문장에 붙지 않는다`() {
        // 본문 27px 위, 높이 33(본문의 1.32배라 큰 줄이 아니다), 본문과 같은 폭, 따로 블록. 오른쪽 끝만 보면 줄이 찬 것처럼 보인다.
        val deck = line("Scientists count more emperor penguins on the ice this winter", 100, 100, 1100, 133, block = 0)

        val sentences = OcrPostProcessor.process(listOf(deck) + looseBody(top = 160, firstBlock = 1)).sentences

        assertTrue("본문 문장에 부제가 붙었다: $sentences", looseBodySentences.all { it in sentences })
    }

    @Test
    fun `줄 오른쪽 끝이 OCR 상자 흔들림만큼 짧아도 줄이 차서 넘어간 문장은 잇는다`() {
        // 양쪽 맞춤 본문의 앞 줄 오른쪽 끝이 다음 줄보다 2px 짧게 잡혔다(1158 < 1160). 줄 사이 18px > 한계 17.5px.
        val lines = listOf(
            line("When the library opens in the morning, the small robot waits by the door and", 100, 100, 1158, 125),
            line("says hello to every child who comes in to read a book with", 100, 143, 1160, 168),
            line("it before school starts.", 100, 186, 420, 211)
        )

        assertEquals(
            listOf(
                "When the library opens in the morning, the small robot waits by the door and says hello to every child who " +
                    "comes in to read a book with it before school starts."
            ),
            OcrPostProcessor.process(lines).sentences
        )
    }

    /** 줄 간격이 넓은 본문 두 문단(높이 25, 문단 안 줄 사이 17px, 문단 사이 38px). 문단마다 블록이 다르다. */
    private fun looseBody(
        top: Int,
        firstBlock: Int,
        lastText: String = "turn standing on the outside of the group, and then it moves back to the warm middle.",
        lastRight: Int = 1100
    ) = listOf(
        line("Every winter, thousands of emperor penguins walk across the frozen sea to reach their", 100, top, 1100, top + 25, firstBlock),
        line("nesting grounds. Scientists say that more birds arrived this year than last year.", 100, top + 42, 1000, top + 67, firstBlock),
        line(
            "The penguins huddle together to stay warm when the wind blows hard. Each bird takes a",
            100, top + 105, 1100, top + 130, firstBlock + 1
        ),
        line(lastText, 100, top + 147, lastRight, top + 172, firstBlock + 1)
    )

    private val looseBodySentences = listOf(
        "Every winter, thousands of emperor penguins walk across the frozen sea to reach their nesting grounds.",
        "Scientists say that more birds arrived this year than last year.",
        "The penguins huddle together to stay warm when the wind blows hard.",
        "Each bird takes a turn standing on the outside of the group, and then it moves back to the warm middle."
    )

    private fun line(text: String, left: Int, top: Int, right: Int, bottom: Int, block: Int = 0) =
        OcrLine(text, left, top, right, bottom, block)
}
