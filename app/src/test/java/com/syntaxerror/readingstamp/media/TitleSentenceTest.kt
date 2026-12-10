package com.syntaxerror.readingstamp.media

import com.syntaxerror.readingstamp.media.EmulatorNewsPagesFixture.penguins
import com.syntaxerror.readingstamp.media.EmulatorNewsPagesFixture.penguinsSentences
import com.syntaxerror.readingstamp.media.EmulatorNewsPagesFixture.robot
import com.syntaxerror.readingstamp.media.EmulatorNewsPagesFixture.robotSentences
import com.syntaxerror.readingstamp.media.ExtractedText.Companion.fromPages
import com.syntaxerror.readingstamp.media.ExtractedText.Companion.withTitleSentence
import com.syntaxerror.readingstamp.media.KidsTimesFixture.allLines
import com.syntaxerror.readingstamp.media.KidsTimesFixture.bodyLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 원어민 먼저 듣기는 기사 제목도 첫 문장으로 읽어 준다(설계 6.3, 결정 33).
 * 제목을 본문 문장 앞에 붙이는 순수 규칙([ExtractedText.withTitleSentence])과, 사진을 읽은 줄들로 결과를 만드는 곳
 * ([ExtractedText.fromPages])을 시험한다. 줄은 실제 신문 쪽의 글자 인식 결과([KidsTimesFixture], [EmulatorNewsPagesFixture])다.
 */
class TitleSentenceTest {

    private val title = "The Spider That Lives Underwater"

    private val body = listOf(
        "Most spiders stay on land, but the diving bell spider makes its home underwater!",
        "First, it spins a silk shelter among water plants.",
        "Then it swims to the surface, collects air on its body, and carries it back to the shelter."
    )

    // ------------------------------------------------------- 제목을 첫 문장으로 붙이는 순수 규칙

    @Test
    fun `제목 후보가 있으면 본문 세 문장 앞에 첫 문장으로 붙어 네 문장이 된다`() {
        val result = withTitleSentence(title, body)

        assertEquals(4, result.size)
        assertEquals(title, result.first())
        assertEquals(body, result.drop(1))
    }

    @Test
    fun `제목이 없거나 빈 글이면 본문 그대로다`() {
        assertEquals(body, withTitleSentence(null, body))
        assertEquals(body, withTitleSentence("", body))
        assertEquals(body, withTitleSentence("   ", body))
        assertEquals(body, withTitleSentence(" \n\t \r\n ", body))
    }

    @Test
    fun `제목은 앞뒤 빈칸과 줄바꿈을 정리한 한 줄로 붙는다`() {
        val result = withTitleSentence("  The Spider\n   That Lives \t Underwater \r\n", body)

        // 문장은 기록에 한 줄에 하나씩 남으므로(녹음 묶음에서 되살릴 때도 줄로 나눈다) 제목 안에 줄바꿈이 있으면 안 된다.
        assertEquals(title, result.first())
        assertFalse(result.first().any { it == '\n' || it == '\r' })
        assertEquals(body, result.drop(1))
    }

    @Test
    fun `본문 첫 문장이 이미 제목과 같은 글이면 겹쳐 붙이지 않는다`() {
        val withTitleInBody = listOf(title) + body

        assertEquals(withTitleInBody, withTitleSentence(title, withTitleInBody))
        // 앞뒤 빈칸, 겹친 빈칸, 대문자와 소문자의 차이는 같은 글로 본다.
        assertEquals(withTitleInBody, withTitleSentence("  $title \n", withTitleInBody))
        assertEquals(withTitleInBody, withTitleSentence("the spider that lives underwater", withTitleInBody))
        assertEquals(withTitleInBody, withTitleSentence("THE SPIDER THAT LIVES UNDERWATER", withTitleInBody))
        val spaced = listOf("The  Spider That Lives Underwater") + body
        assertEquals(spaced, withTitleSentence(title, spaced))
    }

    @Test
    fun `제목과 같은 글이 첫 문장이 아닌 자리에 있으면 제목은 그래도 첫 문장으로 붙는다`() {
        val later = body + title

        assertEquals(listOf(title) + later, withTitleSentence(title, later))
    }

    @Test
    fun `본문 문장이 하나도 없으면 제목만 든 목록을 만들지 않는다`() {
        // 본문을 찾지 못한 쪽은 듣기 시트가 '영어 본문을 찾지 못했어요'를 보여 줘야 한다(제목 하나만 든 목록은 본문을 찾은 것처럼 보인다).
        assertEquals(emptyList<String>(), withTitleSentence(title, emptyList()))
    }

    @Test
    fun `제목이 60자를 넘어도 자르지 않고 붙인다`() {
        // 60자는 제목 칸의 한도다. 읽어 주는 첫 문장은 자르지 않는다.
        val long = "Scientists Find a Surprising New Way to Help Honey Bees Live Longer in Cold Winters"

        assertEquals(listOf(long) + body, withTitleSentence(long, body))
    }

    // ------------------------------------------------------- 사진을 읽은 줄들로 만드는 결과

    @Test
    fun `신문 한 쪽을 읽으면 제목이 첫 문장이고 본문 여섯 문장이 이어진다`() {
        val result = fromPages(listOf(allLines), scanned = 1, profile = OcrProfile.NEWS)

        assertEquals(7, result.sentences.size)
        assertEquals(title, result.sentences.first())
        assertEquals(OcrPostProcessor.process(allLines, OcrProfile.NEWS).sentences, result.sentences.drop(1))
        // 제목 칸에 넣는 제목 후보와 같은 글이다. 후보는 따로 그대로 온다.
        assertEquals(title, result.titleCandidate)
        assertEquals(1, result.scannedPhotos)
    }

    @Test
    fun `책 모드로 읽어도 제목은 첫 문장 하나뿐이다`() {
        val result = fromPages(listOf(allLines), scanned = 1, profile = OcrProfile.BOOK)

        assertEquals(title, result.sentences.first())
        assertEquals(1, result.sentences.count { it == title })
    }

    @Test
    fun `같은 사진을 다시 읽어도 제목은 한 번만 들어간다`() {
        val first = fromPages(listOf(allLines), scanned = 1, profile = OcrProfile.NEWS)
        val again = fromPages(listOf(allLines), scanned = 1, profile = OcrProfile.NEWS)

        assertEquals(first, again)
        assertEquals(1, again.sentences.count { it == title })
    }

    @Test
    fun `사진이 여러 장이면 첫 사진의 제목 하나만 앞에 붙고 다른 사진의 제목은 읽지 않는다`() {
        val result = fromPages(listOf(penguins, robot), scanned = 2, profile = OcrProfile.NEWS)

        val penguinsTitle = "Penguins Return to the lcy Coast"
        assertEquals(listOf(penguinsTitle) + penguinsSentences + robotSentences, result.sentences)
        assertEquals(penguinsTitle, result.titleCandidate)
        assertFalse(result.sentences.any { it.contains("A Robot Helps Children") })
        assertEquals(2, result.scannedPhotos)
    }

    @Test
    fun `첫 사진이 바뀌면 그 사진의 제목이 붙는다`() {
        val result = fromPages(listOf(robot, penguins), scanned = 2, profile = OcrProfile.NEWS)

        assertEquals(listOf("A Robot Helps Children Read Books") + robotSentences + penguinsSentences, result.sentences)
        assertFalse(result.sentences.any { it.contains("Penguins Return") })
    }

    @Test
    fun `첫 사진을 읽지 못했으면 둘째 사진의 제목도 붙이지 않는다`() {
        // 제목 칸에 넣는 후보도 첫 사진에서만 구한다. 같은 사진의 같은 제목이 칸과 목록에 함께 들어가거나 함께 빠진다.
        val result = fromPages(listOf(null, robot), scanned = 1, profile = OcrProfile.NEWS)

        assertEquals(robotSentences, result.sentences)
        assertNull(result.titleCandidate)
    }

    @Test
    fun `첫 사진을 읽었지만 큰 글씨가 없으면 둘째 사진에 제목이 있어도 붙이지 않는다`() {
        // 제목은 첫 사진(0번 자리)에서만 구한다. 첫 사진이 읽혔는데 큰 글씨가 없으면 후보도 없고, 둘째 사진의 제목은 보지 않는다.
        val result = fromPages(listOf(bodyLines, robot), scanned = 2, profile = OcrProfile.NEWS)

        val first = OcrPostProcessor.process(bodyLines, OcrProfile.NEWS)
        assertNull(result.titleCandidate)
        assertEquals(first.sentences + robotSentences, result.sentences)
        assertFalse(result.sentences.any { it.contains("A Robot Helps Children") })
        assertEquals(2, result.scannedPhotos)
        // 읽지 않는 둘째 사진의 제목 줄은 그대로 건너뛴 줄이다(제목으로 읽은 줄이 없으니 뺄 것이 없다).
        assertEquals(first.droppedLines + OcrPostProcessor.process(robot, OcrProfile.NEWS).droppedLines, result.skippedLines)
    }

    @Test
    fun `큰 글씨가 없는 쪽은 달라지는 것이 없다`() {
        // 글씨 크기가 고른 그림책 쪽: 제목 후보가 없다.
        val page = listOf(
            line("Tom has a red ball.", 100, 100, 640, 160),
            line("He kicks the ball.", 100, 180, 610, 240),
            line("The ball goes far.", 100, 260, 600, 320),
            line("Tom is happy.", 100, 340, 470, 400)
        )

        val result = fromPages(listOf(page), scanned = 1, profile = OcrProfile.BOOK)

        val plain = OcrPostProcessor.process(page, OcrProfile.BOOK)
        assertEquals(plain.sentences, result.sentences)
        assertEquals(4, result.sentences.size)
        assertEquals(plain.droppedLines, result.skippedLines)
        assertNull(result.titleCandidate)
    }

    @Test
    fun `제목 줄이 본문 문장에 이미 첫 문장으로 들어 있으면 겹치지 않는다`() {
        // 보통 크기 줄이 셋이 안 되는 쪽은 글씨 크기로 줄을 빼지 않아서 큰 제목 줄도 본문 후보로 남는다.
        val page = listOf(
            line("The Little Fox", 100, 100, 700, 220),
            line("The fox runs to the hill.", 100, 400, 640, 460),
            line("It is a sunny day.", 100, 520, 610, 580)
        )

        val result = fromPages(listOf(page), scanned = 1, profile = OcrProfile.BOOK)

        assertEquals(listOf("The Little Fox", "The fox runs to the hill.", "It is a sunny day."), result.sentences)
        assertEquals("The Little Fox", result.titleCandidate)
    }

    @Test
    fun `본문을 찾지 못한 쪽은 제목이 있어도 목록이 비고 제목 후보만 남는다`() {
        // 큰 제목 하나와 문장이 되지 못하는 짧은 낱말 줄들. 제목 칸은 지금처럼 채우고, 듣기 시트는 본문을 못 찾았다고 알린다.
        val page = listOf(
            line("Word Tips", 100, 100, 500, 190),
            line("spin silk shelter surface", 100, 300, 600, 330),
            line("collect carry release bubble", 100, 360, 640, 390),
            line("breathing oxygen period allow", 100, 420, 640, 450)
        )

        val result = fromPages(listOf(page), scanned = 1, profile = OcrProfile.NEWS)

        assertEquals(emptyList<String>(), result.sentences)
        assertEquals("Word Tips", result.titleCandidate)
        // 제목을 읽지 않으니 그 줄은 지금처럼 건너뛴 줄이다.
        assertEquals(OcrPostProcessor.process(page, OcrProfile.NEWS).droppedLines, result.skippedLines)
        assertEquals(1, result.skippedLines)
    }

    @Test
    fun `읽을 사진이 없거나 하나도 읽지 못하면 빈 결과다`() {
        assertEquals(ExtractedText(emptyList(), 0, 0), fromPages(emptyList(), scanned = 0, profile = OcrProfile.NEWS))
        assertEquals(ExtractedText(emptyList(), 1, 0), fromPages(listOf(null), scanned = 1, profile = OcrProfile.NEWS))
    }

    // ------------------------------------------------------- 읽어 주는 제목은 전체, 제목 칸 후보만 60자

    /** 읽는 순서 맨 위에 [headline] 큰 글씨 줄을 두고 본문 아홉 줄([bodyLines], 여섯 문장)이 이어지는 신문 쪽. */
    private fun newsPage(vararg headline: OcrLine): List<OcrLine> = headline.toList() + bodyLines

    private val longTitle = "Scientists Find a Surprising New Way to Help Honey Bees Live Longer in Cold Winters"

    /** 큰 글씨 두 줄로 이어진 83자 제목([longTitle]). */
    private fun longTitlePage(): List<OcrLine> = newsPage(
        line("Scientists Find a Surprising New Way to Help", 100, 100, 1040, 160),
        line("Honey Bees Live Longer in Cold Winters", 100, 170, 960, 230)
    )

    @Test
    fun `제목이 60자를 넘으면 읽어 주는 첫 문장은 제목 전체이고 제목 후보만 앞 60자다`() {
        val page = longTitlePage()

        val result = fromPages(listOf(page), scanned = 1, profile = OcrProfile.NEWS)

        assertEquals(83, longTitle.length)
        assertEquals(longTitle, result.sentences.first())
        assertEquals(1 + 6, result.sentences.size)
        assertEquals(OcrPostProcessor.process(page, OcrProfile.NEWS).sentences, result.sentences.drop(1))
        // 제목 칸에 넣는 후보는 오늘처럼 60자에서 자른 글이고, 첫 문장의 앞부분이다.
        assertEquals("Scientists Find a Surprising New Way to Help Honey Bees Live", result.titleCandidate)
        assertTrue(longTitle.startsWith(result.titleCandidate.orEmpty()))
    }

    @Test
    fun `제목이 꼭 60자면 첫 문장과 제목 후보가 같고 61자면 첫 문장만 한 글자 더 길다`() {
        val sixty = "Scientists Find a Surprising New Way to Help Honey Bees Live"
        val sixtyOne = sixty + "s"
        assertEquals(60, sixty.length)
        assertEquals(61, sixtyOne.length)

        val exact = fromPages(listOf(newsPage(line(sixty, 100, 100, 1040, 160))), scanned = 1, profile = OcrProfile.NEWS)
        assertEquals(sixty, exact.sentences.first())
        assertEquals(sixty, exact.titleCandidate)

        val over = fromPages(listOf(newsPage(line(sixtyOne, 100, 100, 1040, 160))), scanned = 1, profile = OcrProfile.NEWS)
        assertEquals(sixtyOne, over.sentences.first())
        assertEquals(sixty, over.titleCandidate)
        assertEquals(1 + 6, over.sentences.size)
    }

    @Test
    fun `읽어 주는 제목도 줄바꿈과 겹친 빈칸을 정리한 한 줄이다`() {
        val page = newsPage(
            line("  Scientists Find a Surprising\n New   Way to Help ", 100, 100, 1040, 160),
            line("\tHoney Bees Live Longer in Cold Winters\r\n", 100, 170, 960, 230)
        )

        val result = fromPages(listOf(page), scanned = 1, profile = OcrProfile.NEWS)

        assertEquals(longTitle, result.sentences.first())
        assertFalse(result.sentences.first().any { it == '\n' || it == '\r' || it == '\t' })
    }

    @Test
    fun `긴 제목도 같은 사진을 다시 읽으면 한 번만 들어간다`() {
        val first = fromPages(listOf(longTitlePage()), scanned = 1, profile = OcrProfile.NEWS)
        val again = fromPages(listOf(longTitlePage()), scanned = 1, profile = OcrProfile.NEWS)

        assertEquals(first, again)
        assertEquals(1, again.sentences.count { it == longTitle })
        assertEquals(0, again.sentences.count { it == again.titleCandidate })
    }

    @Test
    fun `제목이 60자를 넘고 본문 첫 문장으로도 들어 있으면 겹치지 않는다`() {
        // 보통 크기 줄이 셋이 안 되는 그림책 쪽이라 큰 제목 줄도 본문 후보로 남아 첫 문장이 된다. 제목 칸용으로 자른 글과 견주면
        // 같은 글이 아니라서 제목이 한 번 더 붙는다.
        val bookTitle = "The Little Fox and the Big Brown Bear Who Lived by the River Bank"
        assertEquals(65, bookTitle.length)
        val page = listOf(
            line(bookTitle, 100, 100, 1100, 220),
            line("The little fox runs up the green hill.", 100, 400, 700, 460),
            line("It is a warm and sunny day in the forest.", 100, 520, 760, 580)
        )

        val result = fromPages(listOf(page), scanned = 1, profile = OcrProfile.BOOK)

        assertEquals(
            listOf(bookTitle, "The little fox runs up the green hill.", "It is a warm and sunny day in the forest."),
            result.sentences
        )
        assertEquals(bookTitle.take(60), result.titleCandidate)
    }

    // ------------------------------------------------------- 건너뛴 줄 수

    @Test
    fun `제목으로 읽는 줄은 건너뛴 줄로 세지 않는다`() {
        val plain = OcrPostProcessor.process(allLines, OcrProfile.NEWS)

        val result = fromPages(listOf(allLines), scanned = 1, profile = OcrProfile.NEWS)

        // 제목 큰 글씨 두 줄('The Spider That Lives', 'Underwater')은 본문에서 빠졌지만 이제 읽으므로 건너뛴 줄이 아니다.
        assertEquals(plain.droppedLines - 2, result.skippedLines)
    }

    @Test
    fun `읽지 않는 다른 사진의 제목 줄은 계속 건너뛴 줄로 센다`() {
        val result = fromPages(listOf(penguins, robot), scanned = 2, profile = OcrProfile.NEWS)

        val first = OcrPostProcessor.process(penguins, OcrProfile.NEWS)
        val second = OcrPostProcessor.process(robot, OcrProfile.NEWS)
        // 첫 사진의 제목 한 줄만 건너뛴 줄이 아니다. 둘째 사진의 제목 줄은 읽지 않는다.
        assertEquals(first.droppedLines - 1 + second.droppedLines, result.skippedLines)
    }

    @Test
    fun `본문 후보로 남아 건너뛰지 않은 제목 줄은 세는 수에서 다시 빼지 않는다`() {
        // 보통 크기 줄이 셋이 안 되는 쪽이라 제목 줄(The Little Fox)도 본문 후보로 남는다. 건너뛴 줄은 세로 출처 줄 하나뿐이다.
        val page = listOf(
            line("The Little Fox", 100, 100, 700, 220),
            line("The fox runs to the hill.", 100, 400, 640, 460),
            line("It is a sunny day.", 100, 520, 610, 580),
            line("Photo by Kim", 20, 400, 45, 560)
        )

        val result = fromPages(listOf(page), scanned = 1, profile = OcrProfile.BOOK)

        assertEquals(1, OcrPostProcessor.process(page, OcrProfile.BOOK).droppedLines)
        assertEquals(1, result.skippedLines)
    }

    private fun line(text: String, left: Int, top: Int, right: Int, bottom: Int, block: Int = 0) =
        OcrLine(text, left, top, right, bottom, block)
}
