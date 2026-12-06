package com.syntaxerror.readingstamp.data.model

import com.syntaxerror.readingstamp.data.local.ReadingSessionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 부모 확인 루프(확인 저장·취소·재녹음 리셋·목록·달력 표시) 순수 로직 테스트. */
class ReviewLoopTest {

    private fun session(
        id: Long,
        date: String = "2026-12-06",
        checked: Boolean = false,
        sticker: StickerType = StickerType.NONE,
        note: String? = null,
        checkedAt: Long? = null,
        createdAt: Long = id,
        updatedAt: Long = id
    ) = ReadingSessionEntity(
        id = id,
        profileId = 1L,
        date = date,
        category = ReadingCategory.BOOK,
        title = "책 $id",
        audioPath = "a$id.m4a",
        durationSec = 60,
        parentChecked = checked,
        stickerType = sticker,
        parentNote = note,
        checkedAt = checkedAt,
        createdAt = createdAt,
        updatedAt = updatedAt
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
    fun `re-recording resets parent check and swaps audio`() {
        val before = session(
            id = 1,
            checked = true,
            sticker = StickerType.STAR,
            note = "최고야",
            checkedAt = 500L
        )
        val after = ReviewLoop.reRecorded(before, "new.m4a", 0, 9_000L)
        assertEquals("new.m4a", after.audioPath)
        assertEquals(1, after.durationSec) // 0초는 1초로 보정
        assertFalse(after.parentChecked)
        assertEquals(StickerType.NONE, after.stickerType)
        assertNull(after.parentNote)
        assertNull(after.checkedAt)
        assertEquals(9_000L, after.updatedAt)
        // 제목·날짜·사진은 그대로 남는다.
        assertEquals(before.title, after.title)
        assertEquals(before.date, after.date)
    }

    @Test
    fun `pending list only has unchecked sessions newest first`() {
        val sessions = listOf(
            session(1, date = "2026-12-04"),
            session(2, date = "2026-12-06", createdAt = 10),
            session(3, date = "2026-12-06", createdAt = 20),
            session(4, date = "2026-12-05", checked = true, checkedAt = 99)
        )
        val pending = ReviewLoop.pendingForParent(sessions)
        assertEquals(listOf(3L, 2L, 1L), pending.map { it.id })
    }

    @Test
    fun `recently confirmed sorts by check time and respects limit`() {
        val sessions = listOf(
            session(1, checked = true, checkedAt = 100),
            session(2, checked = true, checkedAt = 300),
            session(3, checked = true, checkedAt = 200),
            session(4, checked = false)
        )
        assertEquals(listOf(2L, 3L, 1L), ReviewLoop.recentlyConfirmed(sessions, limit = 3).map { it.id })
        assertEquals(listOf(2L), ReviewLoop.recentlyConfirmed(sessions, limit = 1).map { it.id })
    }

    @Test
    fun `recently confirmed falls back to updated time for old records without checked time`() {
        val sessions = listOf(
            session(1, checked = true, checkedAt = null, updatedAt = 50),
            session(2, checked = true, checkedAt = 40, updatedAt = 40)
        )
        assertEquals(listOf(1L, 2L), ReviewLoop.recentlyConfirmed(sessions).map { it.id })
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
        assertEquals(2L, ReviewLoop.confirmedOn(sessions, "2026-12-06")?.id)
        assertNull(ReviewLoop.confirmedOn(sessions, "2026-12-07"))
    }

    @Test
    fun `confirmed on ignores unchecked sessions on the same day`() {
        val sessions = listOf(session(1, date = "2026-12-06"))
        assertNull(ReviewLoop.confirmedOn(sessions, "2026-12-06"))
    }
}
