package com.syntaxerror.readingstamp.ui.screens.home

import androidx.lifecycle.SavedStateHandle
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.media.ExtractedText
import com.syntaxerror.readingstamp.media.ExtractedText.Companion.fromPages
import com.syntaxerror.readingstamp.media.KidsTimesFixture
import com.syntaxerror.readingstamp.media.OcrLine
import com.syntaxerror.readingstamp.media.OcrProfile
import com.syntaxerror.readingstamp.ui.screens.home.TitleAutofill.TitleState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 원어민 듣기 문장을 고치고 빼는 규칙, 기록에 남길 글, 녹음 묶음에서 되살리기.
 * 사진·종류가 바뀔 때 다시 읽는 규칙과 제목 자동 채우기의 초안 쪽 규칙(작업 16).
 */
class HomeDraftTest {

    @Test
    fun `고치고 뺀 문장이 기록에 한 줄에 하나씩 남는다`() {
        val draft = HomeDraft(
            photoNames = listOf("p1.jpg"),
            extracted = ExtractedText(
                sentences = listOf("Tom has a red ball.", "He kiks the ball.", "Word Tips"),
                scannedPhotos = 1,
                skippedLines = 0
            )
        )

        // 줄바꿈과 겹친 공백은 빈칸 하나로 줄인다.
        val edited = draft.withSentence(1, "He kicks\n  the ball. ").withoutSentence(2)

        assertEquals(listOf("Tom has a red ball.", "He kicks the ball."), edited.extracted?.sentences)
        assertEquals("Tom has a red ball.\nHe kicks the ball.", edited.extractedText)

        // 빈 글로 고치거나 없는 번호를 가리키면 그대로 둔다.
        assertEquals(edited, edited.withSentence(0, "  \n "))
        assertEquals(edited, edited.withSentence(5, "Tom is happy."))
        assertEquals(edited, edited.withoutSentence(-1))

        // 문장을 모두 빼면 기록에 남길 글도 없다.
        assertNull(edited.withoutSentence(1).withoutSentence(0).extractedText)
    }

    @Test
    fun `녹음 묶음에서 되살린 문장은 고친 그대로다`() {
        val sentences = listOf(
            "Mr. Kim went to the U.S. last year.",
            // 아이가 두 문장을 한 줄로 고쳤다. 되살릴 때 다시 나누지 않는다.
            "Wait for me. I am coming!",
            "The ball goes far."
        )
        val draft = HomeDraft(
            category = ReadingCategory.BOOK,
            title = TitleState("Tom and the Ball"),
            photoNames = listOf("p1.jpg"),
            extracted = ExtractedText(sentences, scannedPhotos = 1, skippedLines = 3)
        )

        val restored = HomeDraft.fromTake(draft.toTakeDraft())

        assertEquals(sentences, restored.extracted?.sentences)
        assertEquals(draft.extractedText, restored.extractedText)
    }

    @Test
    fun `사진이 바뀌면 다시 읽고 사진이 모두 빠지면 자동 제목을 비운다`() {
        val read = HomeDraft(
            title = TitleState("The Spider", auto = true),
            photoNames = listOf("p1.jpg"),
            extracted = ExtractedText(listOf("Tom has a red ball."), scannedPhotos = 1, skippedLines = 0)
        )

        // 사진을 더하면 읽은 글자를 비우고 다시 읽는다. 자동 제목은 새 결과가 올 때까지 그대로다.
        val added = read.withPhotos(listOf("p1.jpg", "p2.jpg"))
        assertNull(added.extracted)
        assertTrue(added.needsReading)
        assertEquals(read.title, added.title)

        // 목록이 그대로면(사진을 하나도 불러오지 못했다) 읽은 글자도 그대로다.
        assertEquals(read, read.withPhotos(listOf("p1.jpg")))

        // 사진이 하나도 없으면 읽을 것도, 제목 후보도 없다. 자동 제목은 비우고 아이가 친 제목은 남긴다.
        val none = read.withPhotos(emptyList())
        assertFalse(none.needsReading)
        assertEquals(TitleState(), none.title)
        assertEquals(TitleState("우리 책"), read.copy(title = TitleState("우리 책")).withPhotos(emptyList()).title)
    }

    @Test
    fun `읽기 모드가 바뀌는 종류를 고르면 그 모드로 다시 읽는다`() {
        val news = HomeDraft(
            category = ReadingCategory.NEWS,
            photoNames = listOf("p1.jpg"),
            extracted = ExtractedText(listOf("Most spiders stay on land."), scannedPhotos = 1, skippedLines = 0)
        )

        // 신문 → 영어책: 신문 모드로 읽은 결과를 비우고 책 모드로 다시 읽는다.
        assertTrue(news.withCategory(ReadingCategory.BOOK).needsReading)
        // 영어책 → 교재: 둘 다 책 모드라 읽은 결과를 그대로 쓴다.
        val book = news.copy(category = ReadingCategory.BOOK)
        assertEquals(book.extracted, book.withCategory(ReadingCategory.TEXTBOOK).extracted)
    }

    @Test
    fun `읽은 결과의 제목 후보는 빈 칸과 자동 제목에만 들어간다`() {
        val result = ExtractedText(
            sentences = listOf("Most spiders stay on land."),
            scannedPhotos = 1,
            skippedLines = 4,
            titleCandidate = "The Spider That Lives Underwater"
        )
        val draft = HomeDraft(category = ReadingCategory.NEWS, photoNames = listOf("p1.jpg"))

        val filled = draft.withReading(result)
        assertEquals(result, filled.extracted)
        assertEquals(TitleState("The Spider That Lives Underwater", auto = true), filled.title)
        // 아이가 친 제목은 그대로다.
        assertEquals(TitleState("우리 책"), draft.withTitle("우리 책").withReading(result).title)
    }

    @Test
    fun `자동으로 넣은 제목인지는 화면 상태 저장과 녹음 묶음을 거쳐도 그대로다`() {
        val auto = HomeDraft(title = TitleState("The Spider", auto = true), photoNames = listOf("p1.jpg"))
        val typed = auto.copy(title = TitleState("The Spider", auto = false))

        for (draft in listOf(auto, typed)) {
            val handle = SavedStateHandle()
            draft.writeTo(handle)
            assertEquals(draft.title, HomeDraft.readFrom(handle).title)
            assertEquals(draft.title, HomeDraft.fromTake(draft.toTakeDraft()).title)
        }
    }

    // ---------------------------------------------------------- 제목은 목록의 첫 문장일 뿐이다(결정 33)

    private val spiderTitle = "The Spider That Lives Underwater"

    /** 제목이 첫 문장으로 들어간, 사진 한 장을 읽은 결과. 제목 칸에 넣을 후보도 같은 제목이다. */
    private fun readWithTitle() = ExtractedText(
        sentences = listOf(spiderTitle, "Most spiders stay on land.", "First, it spins a silk shelter."),
        scannedPhotos = 1,
        skippedLines = 27,
        titleCandidate = spiderTitle
    )

    private fun photoDraft() = HomeDraft(category = ReadingCategory.NEWS, photoNames = listOf("p1.jpg"))

    @Test
    fun `사진을 읽은 결과의 첫 문장과 제목 칸은 같은 제목이다`() {
        val result = fromPages(listOf(KidsTimesFixture.allLines), scanned = 1, profile = OcrProfile.NEWS)

        val draft = photoDraft().withReading(result)

        assertEquals(TitleState(spiderTitle, auto = true), draft.title)
        assertEquals(spiderTitle, draft.extracted?.sentences?.first())
        // 기록에 남는 글도 제목이 첫 줄이다.
        assertEquals(spiderTitle, draft.extractedText?.lines()?.first())
    }

    @Test
    fun `제목이 60자를 넘으면 제목 칸에는 앞 60자만 들어가고 읽어 주는 첫 문장은 제목 전체다`() {
        val full = "Scientists Find a Surprising New Way to Help Honey Bees Live Longer in Cold Winters"
        val page = listOf(
            OcrLine("Scientists Find a Surprising New Way to Help", 100, 100, 1040, 160),
            OcrLine("Honey Bees Live Longer in Cold Winters", 100, 170, 960, 230)
        ) + KidsTimesFixture.bodyLines
        val result = fromPages(listOf(page), scanned = 1, profile = OcrProfile.NEWS)

        val draft = photoDraft().withReading(result)

        // 제목 칸은 60자 한도에서 자른 후보다(오늘과 같다). 읽어 주는 첫 문장은 자르지 않은 제목이다.
        assertEquals(TitleState("Scientists Find a Surprising New Way to Help Honey Bees Live", auto = true), draft.title)
        assertEquals(60, draft.title.text.length)
        assertEquals(full, draft.extracted?.sentences?.first())
        assertEquals(full, draft.extractedText?.lines()?.first())

        // 문장을 고치거나 빼도 칸은 그대로고, 다시 읽어도 제목이 쌓이지 않는다.
        assertEquals(draft.title, draft.withSentence(0, "Honey Bees Live Longer").title)
        assertEquals(draft.title, draft.withoutSentence(0).title)
        val again = draft.withoutSentence(0).copy(extracted = null).withReading(result)
        assertEquals(result.sentences, again.extracted?.sentences)
        assertEquals(1, again.extracted?.sentences?.count { it == full })
        assertEquals(draft.title, again.title)

        // 저장했다 복원해도 첫 문장은 제목 전체다.
        val handle = SavedStateHandle()
        draft.writeTo(handle)
        assertEquals(full, HomeDraft.readFrom(handle).extracted?.sentences?.first())
        assertEquals(full, HomeDraft.fromTake(draft.toTakeDraft()).extracted?.sentences?.first())
    }

    @Test
    fun `제목이 첫 문장인 목록은 화면 상태 저장과 녹음 묶음을 거쳐도 그대로다`() {
        val read = readWithTitle()
        val draft = photoDraft().withReading(read)

        val handle = SavedStateHandle()
        draft.writeTo(handle)
        val restored = HomeDraft.readFrom(handle)

        assertEquals(read.sentences, restored.extracted?.sentences)
        assertEquals(draft.title, restored.title)
        // 제목은 목록의 한 문장일 뿐이라 따로 남기는 제목 상태가 없다. 복원은 제목 후보를 만들지 않아 제목 칸을 다시 채우지 않는다.
        assertNull(restored.extracted?.titleCandidate)

        val taken = HomeDraft.fromTake(draft.toTakeDraft())
        assertEquals(read.sentences, taken.extracted?.sentences)
        assertEquals(draft.extractedText, taken.extractedText)
        assertNull(taken.extracted?.titleCandidate)
    }

    @Test
    fun `제목 문장도 다른 문장처럼 고치고 뺄 수 있고 제목 칸은 그대로다`() {
        val read = readWithTitle()
        val draft = photoDraft().withReading(read)
        assertEquals(TitleState(spiderTitle, auto = true), draft.title)

        // 고치기: 줄바꿈과 겹친 공백은 줄이고, 제목 칸은 건드리지 않는다.
        val edited = draft.withSentence(0, "The Spider That\n Lives  Underwater!")
        assertEquals("The Spider That Lives Underwater!", edited.extracted?.sentences?.first())
        assertEquals(read.sentences.drop(1), edited.extracted?.sentences?.drop(1))
        assertEquals(draft.title, edited.title)

        // 빼기: 뺀 제목은 듣기에도 기록에도 남지 않고, 제목 칸은 그대로다.
        val removed = draft.withoutSentence(0)
        assertEquals(read.sentences.drop(1), removed.extracted?.sentences)
        assertEquals("Most spiders stay on land.\nFirst, it spins a silk shelter.", removed.extractedText)
        assertEquals(draft.title, removed.title)

        // 아이가 제목 칸을 지우고 제목 문장을 빼도 칸을 다시 채우지 않는다. 저장했다 복원해도 마찬가지다.
        val cleared = draft.withTitle("").withoutSentence(0)
        assertEquals(TitleState(""), cleared.title)
        val handle = SavedStateHandle()
        cleared.writeTo(handle)
        assertEquals(TitleState(""), HomeDraft.readFrom(handle).title)
        assertEquals(read.sentences.drop(1), HomeDraft.readFrom(handle).extracted?.sentences)
    }

    @Test
    fun `다시 읽어도 제목 문장은 새로 읽은 목록의 첫 문장 하나뿐이다`() {
        val read = readWithTitle()
        val draft = photoDraft().withReading(read)

        // 읽은 결과가 있는 초안에 다시 읽은 결과를 넣어도 제목이 쌓이지 않는다(결과를 통째로 바꾼다).
        val again = draft.withReading(read)
        assertEquals(read.sentences, again.extracted?.sentences)
        assertEquals(1, again.extracted?.sentences?.count { it == spiderTitle })

        // 제목 문장을 뺐다가 [다시 읽기]: 읽은 결과를 비우고 처음부터 다시 읽으면 제목이 첫 문장으로 돌아온다.
        val reread = draft.withoutSentence(0).copy(extracted = null).withReading(read)
        assertEquals(read.sentences, reread.extracted?.sentences)

        // 아이가 친 제목은 다시 읽어도 덮이지 않는다. 읽어 주는 첫 문장은 사진에서 읽은 제목이다.
        val typed = draft.withTitle("우리 책").copy(extracted = null).withReading(read)
        assertEquals(TitleState("우리 책"), typed.title)
        assertEquals(spiderTitle, typed.extracted?.sentences?.first())
    }
}
