package com.syntaxerror.readingstamp.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 부모 확인 루프(확인 저장·취소, 다시 녹음·지우기 규칙, 목록·달력 표시) 순수 로직 테스트. */
class ReviewLoopTest {

    private fun session(
        n: Int,
        date: String = "2026-12-06",
        checked: Boolean = false,
        sticker: StickerType = StickerType.NONE,
        note: String? = null,
        checkedAt: Long? = null,
        createdAt: Long = n.toLong(),
        updatedAt: Long = n.toLong(),
        recordingVersion: Int = 1
    ) = ReadingSession(
        id = "s$n",
        childId = "c1",
        date = date,
        category = ReadingCategory.BOOK,
        title = "책 $n",
        audioPath = "a$n.m4a",
        durationSec = 60,
        photoPaths = emptyList(),
        extractedText = null,
        parentChecked = checked,
        stickerType = sticker,
        parentNote = note,
        checkedAt = checkedAt,
        selfRating = 0,
        createdAt = createdAt,
        updatedAt = updatedAt,
        recordingVersion = recordingVersion
    )

    @Test
    fun `parent check stores sticker, trimmed note and checked time`() {
        val fields = ReviewLoop.reviewFields(
            checked = true,
            sticker = StickerType.STAR,
            note = "  또박또박 잘 읽었어!  ",
            now = 1_000L
        )
        assertTrue(fields.checked)
        assertEquals(StickerType.STAR, fields.sticker)
        assertEquals("또박또박 잘 읽었어!", fields.note)
        assertEquals(1_000L, fields.checkedAt)
    }

    @Test
    fun `blank note becomes null`() {
        val fields = ReviewLoop.reviewFields(true, StickerType.CLAP, "   ", 5L)
        assertNull(fields.note)
        assertEquals(5L, fields.checkedAt)
    }

    @Test
    fun `cancelling a check clears sticker, note and checked time`() {
        val fields = ReviewLoop.reviewFields(
            checked = false,
            sticker = StickerType.THUMBS_UP,
            note = "잘했어",
            now = 2_000L
        )
        assertFalse(fields.checked)
        assertEquals(StickerType.NONE, fields.sticker)
        assertNull(fields.note)
        assertNull(fields.checkedAt)
    }

    @Test
    fun `메모는 공백을 지운 뒤 100자로 자른다`() {
        assertEquals(100, ReviewLoop.MEMO_MAX)
        val fields = ReviewLoop.reviewFields(
            checked = true,
            sticker = StickerType.STAR,
            note = "  " + "가".repeat(150) + "  ",
            now = 1L
        )
        assertEquals("가".repeat(100), fields.note)
    }

    @Test
    fun `확인된 기록은 다시 녹음할 수 없다`() {
        assertTrue(ReviewLoop.canRerecord(session(1)))
        // 이미 다시 녹음한 판(판 2 이상)도 확인 전이면 또 다시 녹음할 수 있다.
        assertTrue(ReviewLoop.canRerecord(session(2, recordingVersion = 2)))
        assertFalse(ReviewLoop.canRerecord(session(3, checked = true, checkedAt = 500L)))
        assertFalse(ReviewLoop.canRerecord(session(4, checked = true, checkedAt = 500L, recordingVersion = 2)))
    }

    @Test
    fun `아이는 확인 전 기록만 지울 수 있다`() {
        assertTrue(ReviewLoop.canChildDelete(session(1)))
        assertTrue(ReviewLoop.canChildDelete(session(2, recordingVersion = 2)))
        assertFalse(ReviewLoop.canChildDelete(session(3, checked = true, checkedAt = 500L)))
        assertFalse(ReviewLoop.canChildDelete(session(4, checked = true, checkedAt = 500L, recordingVersion = 2)))
    }

    @Test
    fun `확인 대기는 오래된 것부터`() {
        // 저장소가 주는 순서(최신 날짜·최신 작성 먼저)로 넣는다. 결과는 날짜 오름, 같은 날이면 만든 시각 오름이다.
        val sessions = listOf(
            session(3, date = "2026-12-06", createdAt = 20),
            session(2, date = "2026-12-06", createdAt = 10),
            session(4, date = "2026-12-05", checked = true, checkedAt = 99),
            session(1, date = "2026-12-04"),
            // 날짜가 가장 이르면 나중에 만들었어도 맨 앞이다.
            session(5, date = "2026-12-03", createdAt = 30)
        )
        val pending = ReviewLoop.pendingForParent(sessions)
        // 확인된 기록(s4)은 빠진다.
        assertEquals(listOf("s5", "s1", "s2", "s3"), pending.map { it.id })
    }

    @Test
    fun `recently confirmed sorts by check time and respects limit`() {
        val sessions = listOf(
            session(1, checked = true, checkedAt = 100),
            session(2, checked = true, checkedAt = 300),
            session(3, checked = true, checkedAt = 200),
            session(4, checked = false)
        )
        assertEquals(listOf("s2", "s3", "s1"), ReviewLoop.recentlyConfirmed(sessions, limit = 3).map { it.id })
        assertEquals(listOf("s2"), ReviewLoop.recentlyConfirmed(sessions, limit = 1).map { it.id })
    }

    @Test
    fun `recently confirmed falls back to updated time for old records without checked time`() {
        val sessions = listOf(
            session(1, checked = true, checkedAt = null, updatedAt = 50),
            session(2, checked = true, checkedAt = 40, updatedAt = 40)
        )
        assertEquals(listOf("s1", "s2"), ReviewLoop.recentlyConfirmed(sessions).map { it.id })
    }

    @Test
    fun `day marks prefer confirmed over recorded`() {
        val sessions = listOf(
            session(1, date = "2026-12-01"),
            session(2, date = "2026-12-02"),
            session(3, date = "2026-12-02", checked = true, checkedAt = 10)
        )
        val marks = ReviewLoop.dayMarks(sessions)
        assertEquals(ReviewLoop.DayMark.RECORDED, marks["2026-12-01"])
        assertEquals(ReviewLoop.DayMark.CONFIRMED, marks["2026-12-02"])
        assertNull(marks["2026-12-03"])
    }

    @Test
    fun `confirmed on today returns the latest checked session`() {
        val sessions = listOf(
            session(1, date = "2026-12-06", checked = true, checkedAt = 10),
            session(2, date = "2026-12-06", checked = true, checkedAt = 30),
            session(3, date = "2026-12-05", checked = true, checkedAt = 50),
            session(4, date = "2026-12-06")
        )
        assertEquals("s2", ReviewLoop.confirmedOn(sessions, "2026-12-06")?.id)
        assertNull(ReviewLoop.confirmedOn(sessions, "2026-12-07"))
    }

    @Test
    fun `confirmed on ignores unchecked sessions on the same day`() {
        val sessions = listOf(session(1, date = "2026-12-06"))
        assertNull(ReviewLoop.confirmedOn(sessions, "2026-12-06"))
    }
}
