package com.syntaxerror.readingstamp.media

import com.syntaxerror.readingstamp.media.KidsTimesFixture.allLines
import com.syntaxerror.readingstamp.media.KidsTimesFixture.bodyLines
import com.syntaxerror.readingstamp.media.KidsTimesFixture.wordTipsLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 글씨 크기로 쪽의 제목 후보를 찾는 규칙(추가 설계 5.2). 아이가 읽는 The Kids Times 한 쪽([KidsTimesFixture])에 맞춘다.
 */
class HeadlineFinderTest {

    @Test
    fun `더 키즈 타임스 쪽의 제목은 큰 글씨 두 줄을 이은 것이다`() {
        assertEquals("The Spider That Lives Underwater", HeadlineFinder.titleOf(allLines, OcrProfile.NEWS))
    }

    @Test
    fun `책 모드로 읽어도 더 키즈 타임스 쪽의 제목을 찾는다`() {
        // 종류의 처음 값은 영어책(BOOK)이라 아이가 종류를 고르지 않고 신문 쪽을 찍을 수 있다.
        assertEquals("The Spider That Lives Underwater", HeadlineFinder.titleOf(allLines, OcrProfile.BOOK))
    }

    @Test
    fun `큰 글씨가 없으면 제목 후보도 없다`() {
        assertNull(HeadlineFinder.titleOf(bodyLines, OcrProfile.NEWS))
    }

    @Test
    fun `세로 글씨는 제목이 되지 않는다`() {
        // 사진 옆의 세로 출처(폭 25, 높이 210). 본문 줄 높이(32)보다 훨씬 높지만 가로 줄이 아니다.
        val vertical = line("By Younjer Schulte Bapl, Own work, CC BY-SA 3.0", 150, 380, 175, 590)

        assertNull(HeadlineFinder.titleOf(bodyLines + vertical, OcrProfile.NEWS))
    }

    @Test
    fun `영어 글자가 없는 큰 글씨는 제목이 되지 않는다`() {
        // 쪽 맨 위의 한글 띠 제목(높이 70). 영어 제목보다 위에 있어도 건너뛴다.
        val korean = line("과학 뉴스", 100, 20, 400, 90)

        assertEquals("The Spider That Lives Underwater", HeadlineFinder.titleOf(allLines + korean, OcrProfile.NEWS))
    }

    @Test
    fun `제목은 60자에서 자른다`() {
        val headline = listOf(
            line("Scientists Find a Surprising New Way to Help", 100, 100, 1040, 160),
            line("Honey Bees Live Longer in Cold Winters", 100, 170, 960, 230)
        )

        val title = HeadlineFinder.titleOf(headline + bodyLines, OcrProfile.NEWS)

        assertEquals("Scientists Find a Surprising New Way to Help Honey Bees Live", title)
        assertEquals(60, title?.length)
    }

    @Test
    fun `같은 블록에서 바로 아래로 이어지는 큰 줄만 제목에 잇는다`() {
        val first = line("The Spider That Lives", 180, 130, 780, 200)
        val second = line("Underwater", 165, 215, 870, 300)

        // 같은 블록, 세로 간격 15(앞 줄 높이 70의 0.7배인 49 이하)면 잇는다.
        assertEquals("The Spider That Lives Underwater", HeadlineFinder.titleOf(bodyLines + first + second, OcrProfile.NEWS))
        // 다른 블록의 큰 줄은 잇지 않는다.
        assertEquals("The Spider That Lives", HeadlineFinder.titleOf(bodyLines + first + second.copy(block = 1), OcrProfile.NEWS))
        // 세로 간격이 50으로 앞 줄 높이의 0.7배를 넘으면 잇지 않는다.
        assertEquals(
            "The Spider That Lives",
            HeadlineFinder.titleOf(bodyLines + first + second.copy(top = 250, bottom = 335), OcrProfile.NEWS)
        )
        // 바로 아래가 아니라 옆으로 비켜 있으면(가로로 겹치지 않는다) 잇지 않는다.
        assertEquals(
            "The Spider That Lives",
            HeadlineFinder.titleOf(bodyLines + first + second.copy(left = 800, right = 1100), OcrProfile.NEWS)
        )
    }

    @Test
    fun `신문 이름 줄은 제목이 되지 않고 그 아래 기사 제목을 쓴다`() {
        // 1면 꼴: 맨 위에 큰 신문 이름(높이 90), 그 아래 기사 제목 두 줄과 본문.
        val masthead = line("The KIDS TIMES", 150, 20, 1000, 110)
        val headline = listOf(
            line("The Spider That Lives", 180, 130, 780, 200),
            line("Underwater", 165, 215, 870, 300)
        )

        // 신문 이름이 기사 제목 바로 위 같은 블록에 있어도 잇지 않는다.
        assertEquals(
            "The Spider That Lives Underwater",
            HeadlineFinder.titleOf(listOf(masthead) + headline + bodyLines, OcrProfile.NEWS)
        )
        // 신문 이름이 따로 블록이어도 그것이 제목이 되지 않는다.
        assertEquals(
            "The Spider That Lives Underwater",
            HeadlineFinder.titleOf(listOf(masthead.copy(block = 1)) + headline + bodyLines, OcrProfile.NEWS)
        )
    }

    @Test
    fun `본문 줄 높이는 줄마다 글자 수로 무게를 단 중앙값이다`() {
        // 짧은 큰 줄 셋(높이 120, 글자 3개씩)보다 긴 본문 줄 하나(높이 60, 글자 35개)가 기준을 정한다.
        val short = listOf(line("Big", 100, 100, 400, 220), line("Red", 100, 230, 400, 350), line("Box", 100, 360, 400, 480))
        val long = line("Tom kicks the ball up high and runs after it.", 100, 520, 1000, 580)
        assertEquals(60, HeadlineFinder.medianBodyHeight(short + long, OcrProfile.BOOK))

        // 무게가 꼭 절반에서 나뉘면 두 높이의 평균이다(무게가 모두 같으면 보통 중앙값과 같다).
        val even = listOf(line("Tom has a ball.", 100, 100, 600, 130), line("Sam has a kite.", 100, 200, 600, 260))
        assertEquals(45, HeadlineFinder.medianBodyHeight(even, OcrProfile.BOOK))
    }

    @Test
    fun `본문 줄 높이는 그 모드의 줄 걸러내기를 통과한 가로 줄 높이의 중앙값이다`() {
        assertEquals(32, HeadlineFinder.medianBodyHeight(allLines, OcrProfile.NEWS))
        // 남는 줄이 없으면(깨진 단어장 줄과 세로 출처뿐) 기준도 없다.
        val vertical = line("By Younjer Schulte Bapl, Own work, CC BY-SA 3.0", 150, 380, 175, 590)
        assertNull(HeadlineFinder.medianBodyHeight(wordTipsLines + vertical, OcrProfile.NEWS))
    }

    // ------------------------------------------------- 제목 전체(읽어 줄 첫 문장)와 제목 후보(제목 칸, 60자)

    @Test
    fun `제목 전체는 60자에서 자르지 않고 제목 후보만 앞 60자로 자른다`() {
        val headline = listOf(
            line("Scientists Find a Surprising New Way to Help", 100, 100, 1040, 160),
            line("Honey Bees Live Longer in Cold Winters", 100, 170, 960, 230)
        )
        val lines = headline + bodyLines

        val full = HeadlineFinder.fullTitleOf(lines, OcrProfile.NEWS)

        assertEquals("Scientists Find a Surprising New Way to Help Honey Bees Live Longer in Cold Winters", full)
        // 제목 칸에 넣는 후보는 같은 글의 앞 60자다(오늘과 같다).
        assertEquals(full?.take(60), HeadlineFinder.titleOf(lines, OcrProfile.NEWS))
        assertEquals("Scientists Find a Surprising New Way to Help Honey Bees Live", HeadlineFinder.titleOf(lines, OcrProfile.NEWS))
    }

    @Test
    fun `제목이 꼭 60자면 그대로이고 61자면 후보만 60자로 잘린다`() {
        val sixty = "Scientists Find a Surprising New Way to Help Honey Bees Live"
        val sixtyOne = sixty + "s"
        assertEquals(60, sixty.length)
        assertEquals(61, sixtyOne.length)

        val exact = listOf(line(sixty, 100, 100, 1040, 160)) + bodyLines
        assertEquals(sixty, HeadlineFinder.fullTitleOf(exact, OcrProfile.NEWS))
        assertEquals(sixty, HeadlineFinder.titleOf(exact, OcrProfile.NEWS))

        val over = listOf(line(sixtyOne, 100, 100, 1040, 160)) + bodyLines
        assertEquals(sixtyOne, HeadlineFinder.fullTitleOf(over, OcrProfile.NEWS))
        assertEquals(sixty, HeadlineFinder.titleOf(over, OcrProfile.NEWS))
    }

    @Test
    fun `제목 전체도 줄마다 빈칸과 줄바꿈을 정리해 빈칸 하나로 잇는다`() {
        val headline = listOf(
            line("  The Spider   That Lives ", 180, 130, 780, 200),
            line("\tUnderwater\n", 165, 215, 870, 300)
        )

        assertEquals("The Spider That Lives Underwater", HeadlineFinder.fullTitleOf(bodyLines + headline, OcrProfile.NEWS))
        assertEquals("The Spider That Lives Underwater", HeadlineFinder.titleOf(bodyLines + headline, OcrProfile.NEWS))
    }

    @Test
    fun `짧은 제목은 제목 전체와 제목 후보가 같은 글이고 큰 글씨가 없으면 둘 다 없다`() {
        assertEquals("The Spider That Lives Underwater", HeadlineFinder.fullTitleOf(allLines, OcrProfile.NEWS))
        assertEquals(HeadlineFinder.titleOf(allLines, OcrProfile.NEWS), HeadlineFinder.fullTitleOf(allLines, OcrProfile.NEWS))
        // 신문 이름 줄은 건너뛰고, 큰 글씨가 없으면 제목도 없다(제목 후보와 같은 규칙).
        val masthead = line("The KIDS TIMES", 150, 20, 1000, 110)
        assertEquals(
            "The Spider That Lives Underwater",
            HeadlineFinder.fullTitleOf(listOf(masthead) + allLines, OcrProfile.NEWS)
        )
        assertNull(HeadlineFinder.fullTitleOf(bodyLines, OcrProfile.NEWS))
    }

    private fun line(text: String, left: Int, top: Int, right: Int, bottom: Int, block: Int = 0) =
        OcrLine(text, left, top, right, bottom, block)
}
