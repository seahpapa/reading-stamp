package com.syntaxerror.readingstamp.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.text.StaticLayout
import androidx.test.core.app.ApplicationProvider
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.ReadingSession
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.data.model.formatDuration
import com.syntaxerror.readingstamp.data.model.formatFriendlyDate
import com.syntaxerror.readingstamp.ui.components.KoreanWords
import com.syntaxerror.readingstamp.util.SummaryCard.Part
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * 공유 첫 장에 붙는 요약 그림 카드. 내용은 계산만 보고, 그리기는 Robolectric의 진짜 그림 엔진(NATIVE)으로 PNG를 만들어 본다.
 * 칸의 자리(겹침·그림 밖)는 [SummaryCard.arrange]가 돌려주는 칸으로 따진다. 글꼴이 보기 좋은지는 기기에서 눈으로 본다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SummaryCardTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "summary-card").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    // ---------------------------------------------------------------- 내용

    @Test
    fun `제목·종류·날짜가 들어간다`() {
        val content = SummaryCard.content(
            session(title = "The Spider That Lives Underwater", category = ReadingCategory.NEWS, date = "2026-12-08"),
            withRecording = true
        )

        assertEquals("The Spider That Lives Underwater", content.title)
        assertEquals("키즈영어신문", content.categoryLabel)
        assertEquals(formatFriendlyDate("2026-12-08"), content.dateLine)
    }

    @Test
    fun `녹음이 있을 때만 길이 줄이 있다`() {
        val session = session(durationSec = 125)

        assertEquals("녹음 ${formatDuration(125)}", SummaryCard.content(session, withRecording = true).durationLine)
        assertNull(SummaryCard.content(session, withRecording = false).durationLine)
    }

    @Test
    fun `스스로 별점은 1~3일 때만 쓴다`() {
        mapOf(0 to 0, 1 to 1, 2 to 2, 3 to 3, 4 to 0, 5 to 0, -1 to 0).forEach { (rating, shown) ->
            val content = SummaryCard.content(session(selfRating = rating), withRecording = true)
            assertEquals("별점 $rating", shown, content.selfRating)
        }
    }

    @Test
    fun `확인 줄은 확인된 기록에만 있고 스티커 이름을 붙인다`() {
        // 확인 전에는 스티커를 골라 두었어도 줄이 없다.
        val before = SummaryCard.content(session(checked = false, sticker = StickerType.STAR), withRecording = true)
        assertNull(before.checkedLine)

        val star = SummaryCard.content(session(checked = true, sticker = StickerType.STAR), withRecording = true)
        val line = star.checkedLine!!
        assertTrue(line, line.contains("부모 확인 완료"))
        assertTrue(line, line.contains(StickerType.STAR.label))
        assertTrue(line, line.contains(StickerType.STAR.emoji))

        val none = SummaryCard.content(session(checked = true, sticker = StickerType.NONE), withRecording = true)
        assertEquals("부모 확인 완료", none.checkedLine)
    }

    @Test
    fun `메모와 아이 이름은 어디에도 들어가지 않는다`() {
        // 아이를 가리키는 값은 기록의 childId뿐이다(별명은 기록에 없다). 메모와 childId 모두 어느 글 칸에도 없어야 한다.
        val content = SummaryCard.content(
            session(checked = true, sticker = StickerType.CLAP, note = "비밀 메모", selfRating = 2, childId = "비밀 아이"),
            withRecording = true
        )

        val texts = listOfNotNull(
            content.title,
            content.categoryLabel,
            content.dateLine,
            content.durationLine,
            content.checkedLine
        )
        assertEquals(5, texts.size)
        texts.forEach { text ->
            assertFalse(text, text.contains("비밀 메모"))
            assertFalse(text, text.contains("비밀 아이"))
        }
    }

    @Test
    fun `제목이 비어 있으면 리딩 기록을 쓴다`() {
        assertEquals("리딩 기록", SummaryCard.content(session(title = ""), withRecording = true).title)
        assertEquals("리딩 기록", SummaryCard.content(session(title = "   "), withRecording = true).title)
    }

    // ---------------------------------------------------------------- 그리기

    @Test
    fun `카드는 1080×720 PNG로 써지고 맨 위 띠는 불투명한 파랑이다`() {
        val target = File(dir, "card.png")

        assertTrue(SummaryCard.render(full(), target))

        assertEquals(1080, SummaryCard.WIDTH)
        assertEquals(720, SummaryCard.HEIGHT)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(target.path, bounds)
        assertEquals("image/png", bounds.outMimeType)
        assertEquals(1080, bounds.outWidth)
        assertEquals(720, bounds.outHeight)
        val band = decode(target).getPixel(10, 10)
        val hex = Integer.toHexString(band)
        assertEquals("알파 $hex", 255, Color.alpha(band))
        val blue = Color.blue(band) > 200 && Color.red(band) < 100 && Color.blue(band) > Color.green(band) + 60
        assertTrue("파란 계열이 아니다 $hex", blue)
        // 쓰다 만 조각이 남지 않는다.
        assertEquals(listOf("card.png"), dir.list()!!.toList())
    }

    @Test
    fun `칸마다 내용의 글이 들어가고 별점은 채운 별 뒤에 빈 별로 세 칸을 채운다`() {
        val slots = SummaryCard.arrange(full()).associate { it.part to it.layout.text.toString() }

        assertEquals("또박리딩 · 리딩 기록", slots[Part.HEADER])
        assertEquals("The Spider That Lives Underwater", slots[Part.TITLE])
        assertEquals("키즈영어신문 · 12월 8일 (화)", slots[Part.META])
        assertEquals("녹음 2:05", slots[Part.DURATION])
        assertEquals("스스로 ★★☆", slots[Part.STARS])
        assertEquals("부모 확인 완료 ⭐ 최고야", slots[Part.CHECK])

        assertEquals("스스로 ★☆☆", slot(full().copy(selfRating = 1), Part.STARS).layout.text.toString())
        assertEquals("스스로 ★★★", slot(full().copy(selfRating = 3), Part.STARS).layout.text.toString())
    }

    @Test
    fun `제목 칸 안에 바탕이 아닌 점이 있다`() {
        val card = decode(renderTo("card.png", full()))

        val title = slot(full(), Part.TITLE).rect
        assertTrue("제목 칸 $title 안이 모두 바탕이다", hasInk(card, title))
    }

    @Test
    fun `별점 줄은 노란 글씨로 확인 줄은 초록 알약으로 그려진다`() {
        val withBoth = decode(renderTo("both.png", full()))
        val stars = slot(full(), Part.STARS).rect
        val pill = slot(full(), Part.CHECK).rect

        assertTrue("별점 칸 $stars 에 노란 점이 없다", pixels(withBoth, stars).any { isYellow(it) })
        // 알약의 왼쪽 안쪽(글씨 앞 빈 자리)은 초록이다.
        val inside = withBoth.getPixel(pill.left + 10, pill.centerY())
        assertTrue("알약 안쪽이 초록이 아니다 ${Integer.toHexString(inside)}", isGreen(inside))

        // 별점도 확인도 없으면 그 자리는 바탕이다.
        val bare = decode(renderTo("bare.png", full().copy(selfRating = 0, checkedLine = null)))
        assertFalse(hasInk(bare, stars))
        assertFalse(hasInk(bare, pill))
    }

    @Test
    fun `제목이 길면 세 줄까지 쓰고 끝을 줄임표로 줄인다`() {
        val title = slot(full(title = "A".repeat(200)), Part.TITLE).layout

        assertEquals(3, title.lineCount)
        assertTrue("마지막 줄이 줄어들지 않았다", title.getEllipsisCount(2) > 0)
        assertEquals(960, title.width)
    }

    @Test
    fun `제목이 200자이거나 이모지뿐이어도 예외 없이 그려진다`() {
        val longKorean = "$LONG_TITLE $LONG_TITLE $LONG_TITLE"
        val titles = listOf("A".repeat(200), "가나다라마".repeat(40), "🦖".repeat(60), "😀🙂😉".repeat(30), longKorean)
        titles.forEachIndexed { index, title ->
            assertTrue("제목 $index", SummaryCard.render(full(title = title), File(dir, "long-$index.png")))
        }
    }

    @Test
    fun `줄이 모자라거나 많아도 모든 칸이 그림 안에 들고 위에서부터 겹치지 않게 쌓이고 글씨 크기를 지킨다`() {
        val titles = listOf(
            "Bear",
            "The Spider That Lives Underwater",
            "Mr. Kim and the Big Red Ball Went to the Zoo Today and Saw Many Animals",
            SHORT_TITLE,
            SPLIT_TITLE,
            LONG_TITLE,
            "A".repeat(200),
            "가".repeat(200),
            "🦖".repeat(60)
        )
        for (title in titles) for (duration in listOf(null, "녹음 123:45")) for (rating in listOf(0, 1, 3)) {
            for (checked in listOf(null, "부모 확인 완료", "부모 확인 완료 ⭐ 최고야")) {
                val content = SummaryCardContent(title, "키즈영어신문", "12월 28일 (일)", duration, rating, checked)
                assertLaidOut("제목 '${title.take(12)}' 길이=$duration 별=$rating 확인=$checked", content)
            }
        }
    }

    @Test
    fun `모든 줄이 있어도 제목은 세 줄을 다 쓴다`() {
        val slots = SummaryCard.arrange(full(title = "A".repeat(200)))

        assertEquals(3, slots.first { it.part == Part.TITLE }.layout.lineCount)
        assertEquals(
            listOf(Part.HEADER, Part.TITLE, Part.META, Part.DURATION, Part.STARS, Part.CHECK),
            slots.sortedBy { it.rect.top }.map { it.part }
        )
    }

    @Test
    fun `가득 찬 카드도 칸 밖의 양쪽과 아래 여백에는 아무것도 그리지 않는다`() {
        val content = full(title = "가".repeat(200))
        val card = decode(renderTo("full.png", content))
        val slots = SummaryCard.arrange(content)
        val body = slots.filter { it.part != Part.HEADER }
        // 글자 끝이 칸에서 조금 삐져나올 수 있어 4px 여유를 둔다.
        val allowed = Rect(
            body.minOf { it.rect.left } - 4,
            slots.first { it.part == Part.HEADER }.rect.bottom,
            body.maxOf { it.rect.right } + 4,
            body.maxOf { it.rect.bottom } + 4
        )
        val all = pixels(card, Rect(0, 0, card.width, card.height))
        val background = all[(card.height - 1) * card.width]

        var stray: String? = null
        for (y in allowed.top until card.height) {
            for (x in 0 until card.width) {
                val outside = x < allowed.left || x >= allowed.right || y >= allowed.bottom
                val color = all[y * card.width + x]
                if (stray == null && outside && color != background) stray = "($x, $y) ${Integer.toHexString(color)}"
            }
        }
        assertNull("여백에 그려진 점 $stray, 허용 칸 $allowed", stray)
    }

    @Test
    fun `이미 있는 파일은 새 카드로 바꾸고 쓸 수 없는 곳이면 false이고 예외가 새지 않는다`() {
        val target = File(dir, "card.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        assertTrue(SummaryCard.render(full(), target))
        assertEquals(1080, decode(target).width)

        val unwritable = File(dir, "no/such/folder/card.png")
        assertFalse(SummaryCard.render(full(), unwritable))
        assertFalse(unwritable.exists())
        assertFalse(File(dir, "no").exists())
    }

    // ---------------------------------------------------------------- 제목의 한글 낱말(1.3.4)

    @Test
    fun `한글 제목은 줄이 바뀌어도 낱말 중간에서 끊기지 않는다`() {
        val layout = slot(full(title = SPLIT_TITLE), Part.TITLE).layout

        assertTrue("줄이 바뀌는 제목이어야 이 시험이 뜻이 있다", layout.lineCount >= 2)
        assertEquals("낱말 중간에서 줄이 바뀐 자리", emptyList<String>(), wordSplits(layout))
    }

    @Test
    fun `세 줄을 넘는 긴 한글 제목도 낱말 중간에서 끊기지 않고 끝을 줄임표로 줄인다`() {
        val layout = slot(full(title = LONG_TITLE), Part.TITLE).layout

        assertEquals(3, layout.lineCount)
        assertTrue("마지막 줄이 줄어들지 않았다", layout.getEllipsisCount(2) > 0)
        assertEquals("낱말 중간에서 줄이 바뀐 자리", emptyList<String>(), wordSplits(layout))
        // 줄임표 앞에 보이는 글은 접착 문자를 빼면 제목의 앞부분 그대로다(안드로이드는 줄인 글을 …와 U+FEFF로 채워 돌려준다).
        val shown = layout.text.toString().substringBefore('…').replace(KoreanWords.JOINER.toString(), "")
        assertTrue("줄임표 앞 글 '$shown'", shown.length > 30 && LONG_TITLE.startsWith(shown))
    }

    @Test
    fun `그리는 제목에는 낱말 접착 문자만 더해지고 빼면 제목 그대로다`() {
        val titles = listOf(
            SPLIT_TITLE,
            "주 5회 읽은 책 약 40쪽 이야기",
            "Kids 영어신문 12월호 (mp3)",
            "The Spider That Lives Underwater"
        )
        for (title in titles) {
            val layout = slot(full(title = title), Part.TITLE).layout
            // 줄임표로 줄지 않은 제목이라 카드에 제목 전체가 든다.
            assertEquals("줄어든 제목 '$title'", 0, layout.getEllipsisCount(layout.lineCount - 1))
            val drawn = layout.text.toString()
            // 접착 문자(U+2060)와 줄이 바뀌지 않는 빈칸(U+00A0)은 화면 글과 같은 규칙(keepTogether)대로만 든다.
            assertEquals("그리는 제목 '$title'", KoreanWords.keepTogether(title), drawn)
            // 둘을 걷어내면(U+00A0는 보통 빈칸으로) 카드에 같은 낱말이 같은 차례로 든 제목 그대로다.
            val restored = drawn.replace(KoreanWords.JOINER.toString(), "").replace(KoreanWords.NO_BREAK_SPACE, ' ')
            assertEquals("접착 문자를 걷어낸 제목 '$title'", title, restored)
        }
        // 한글 낱말에는 정말 끼워졌고(시험이 헛돌지 않는다), 한글이 없는 제목은 한 글자도 바뀌지 않는다.
        assertTrue(slot(full(title = SPLIT_TITLE), Part.TITLE).layout.text.contains(KoreanWords.JOINER))
        assertFalse(slot(full(), Part.TITLE).layout.text.contains(KoreanWords.JOINER))
    }

    @Test
    fun `카드 내용의 제목에는 접착 문자가 없다`() {
        val content = SummaryCard.content(session(title = "  $SPLIT_TITLE  "), withRecording = true)

        assertEquals(SPLIT_TITLE, content.title)
        assertFalse(content.title.contains(KoreanWords.JOINER))
    }

    @Test
    fun `접착 문자는 폭이 없어서 한 줄 제목은 낱말 접착 문자 없이 잰 폭 그대로 그려진다`() {
        val layout = slot(full(title = SHORT_TITLE), Part.TITLE).layout

        assertTrue("접착 문자가 들지 않았다", layout.text.contains(KoreanWords.JOINER))
        assertEquals(1, layout.lineCount)
        assertEquals(layout.paint.measureText(SHORT_TITLE), layout.getLineWidth(0), 0.5f)
    }

    // ---------------------------------------------------------------- 도우미

    private companion object {
        /** 고치기 전에는 첫 줄이 "…읽은 우주"에서 끝나 "우주탐험대"가 갈라지던 제목(72px 굵게, 폭 960px). 고친 뒤에는 세 줄이 된다. */
        const val SPLIT_TITLE = "이번주 영어신문에서 읽은 우주탐험대 이야기와 새로운 낱말들"

        /** 고치기 전에는 둘째 줄이 "…아주 천천"에서 끝나 "천천히"가 갈라지던 긴 제목(셋째 줄 끝은 줄임표). 1.3.1 기기 확인(O3)의 제목이다. */
        const val LONG_TITLE = "나는 오늘 동네 도서관에서 빌린 커다란 공룡 그림책을 아주 천천히 또박또박 끝까지 소리 내어 읽었어요"

        /** 한 줄에 들어가서 줄이 바뀌지 않는 한글 제목. */
        const val SHORT_TITLE = "나의 첫 영어책 읽기"
    }

    /**
     * 제목 글([layout])에서 줄이 바뀐 자리 가운데 한 낱말의 한글 글자와 글자 사이인 곳을 "앞|뒤"로 적어 돌려준다(없으면 빈 목록).
     * 빈칸이나 문장부호에서 바뀐 자리는 괜찮다. 글자 사이에 낀 접착 문자(U+2060)는 건너뛰고 본다.
     */
    private fun wordSplits(layout: StaticLayout): List<String> {
        val text = layout.text
        fun isSyllable(c: Char) = c in '가'..'힣'
        return (0 until layout.lineCount - 1).mapNotNull { line ->
            val boundary = layout.getLineEnd(line)
            var before = boundary - 1
            while (before >= 0 && text[before] == KoreanWords.JOINER) before--
            var after = boundary
            while (after < text.length && text[after] == KoreanWords.JOINER) after++
            if (before >= 0 && after < text.length && isSyllable(text[before]) && isSyllable(text[after])) {
                val head = text.subSequence(maxOf(0, before - 5), before + 1)
                val tail = text.subSequence(after, minOf(text.length, after + 6))
                "$head|$tail".replace(KoreanWords.JOINER.toString(), "")
            } else {
                null
            }
        }
    }

    private fun full(title: String = "The Spider That Lives Underwater") = SummaryCardContent(
        title = title,
        categoryLabel = "키즈영어신문",
        dateLine = "12월 8일 (화)",
        durationLine = "녹음 2:05",
        selfRating = 2,
        checkedLine = "부모 확인 완료 ⭐ 최고야"
    )

    private fun slot(content: SummaryCardContent, part: Part): SummaryCard.Slot =
        SummaryCard.arrange(content).single { it.part == part }

    private fun renderTo(name: String, content: SummaryCardContent): File =
        File(dir, name).also { assertTrue(name, SummaryCard.render(content, it)) }

    private fun decode(file: File): Bitmap = BitmapFactory.decodeFile(file.path)!!

    /** [area] 안의 점 색을 왼쪽 위부터 줄 단위로. */
    private fun pixels(card: Bitmap, area: Rect): IntArray {
        val colors = IntArray(area.width() * area.height())
        card.getPixels(colors, 0, area.width(), area.left, area.top, area.width(), area.height())
        return colors
    }

    /**
     * [content]의 칸이 모두 그림과 양쪽 여백(60px) 안에 들고, 있는 줄만 위에서부터 차례로 겹치지 않게 쌓이며,
     * 글씨 크기(제목 72px 굵게 최대 세 줄, 나머지 48px 이상)를 지키는지 본다.
     */
    private fun assertLaidOut(where: String, content: SummaryCardContent) {
        val slots = SummaryCard.arrange(content)
        val expected = buildList {
            add(Part.HEADER)
            add(Part.TITLE)
            add(Part.META)
            if (content.durationLine != null) add(Part.DURATION)
            if (content.selfRating > 0) add(Part.STARS)
            if (content.checkedLine != null) add(Part.CHECK)
        }
        val stacked = slots.sortedBy { it.rect.top }
        assertEquals(where, expected, stacked.map { it.part })
        stacked.zipWithNext { upper, lower ->
            val message = "$where: ${upper.part}${upper.rect}와 ${lower.part}${lower.rect}가 겹친다"
            assertTrue(message, upper.rect.bottom <= lower.rect.top)
        }
        val canvas = Rect(0, 0, SummaryCard.WIDTH, SummaryCard.HEIGHT)
        slots.forEach { assertTrue("$where: ${it.part}${it.rect}가 그림 밖이다", canvas.contains(it.rect)) }
        slots.filter { it.part != Part.HEADER }.forEach {
            val inMargins = it.rect.left >= 60 && it.rect.right <= 1020
            assertTrue("$where: ${it.part}${it.rect}가 양쪽 여백 60px 밖으로 나간다", inMargins)
        }
        slots.forEach {
            val size = it.layout.paint.textSize
            assertTrue("$where: ${it.part} 글씨가 ${size}px", size >= if (it.part == Part.TITLE) 72f else 48f)
        }
        val title = slots.first { it.part == Part.TITLE }.layout
        assertTrue("$where: 제목이 ${title.lineCount}줄", title.lineCount in 1..3)
        assertTrue("$where: 제목이 굵지 않다", title.paint.typeface.isBold)
    }

    /** [area] 안에 바탕(카드 왼쪽 아래 구석의 색)과 다른 점이 있다. */
    private fun hasInk(card: Bitmap, area: Rect): Boolean {
        val background = card.getPixel(2, card.height - 3)
        return pixels(card, area).any { it != background }
    }

    private fun isYellow(color: Int) = Color.red(color) > 220 && Color.green(color) in 150..210 && Color.blue(color) < 90

    private fun isGreen(color: Int) =
        Color.green(color) > Color.red(color) + 60 && Color.green(color) > Color.blue(color) + 40

    private fun session(
        title: String = "Kids Times",
        category: ReadingCategory = ReadingCategory.NEWS,
        date: String = "2026-12-08",
        durationSec: Int = 95,
        checked: Boolean = false,
        sticker: StickerType = StickerType.NONE,
        note: String? = null,
        selfRating: Int = 0,
        childId: String = "child-1"
    ) = ReadingSession(
        id = "session-1",
        childId = childId,
        date = date,
        category = category,
        title = title,
        audioPath = "reading_1.aac",
        durationSec = durationSec,
        photoPaths = emptyList(),
        extractedText = null,
        parentChecked = checked,
        stickerType = sticker,
        parentNote = note,
        checkedAt = if (checked) 2_000L else null,
        selfRating = selfRating,
        createdAt = 1_000L,
        updatedAt = 1_000L
    )
}
