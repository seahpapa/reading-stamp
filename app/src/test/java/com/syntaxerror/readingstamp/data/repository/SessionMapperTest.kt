package com.syntaxerror.readingstamp.data.repository

import com.syntaxerror.readingstamp.data.local.BookEntity
import com.syntaxerror.readingstamp.data.local.PhotoEntity
import com.syntaxerror.readingstamp.data.local.RecordingEntity
import com.syntaxerror.readingstamp.data.local.ReviewEntity
import com.syntaxerror.readingstamp.data.local.SessionBundle
import com.syntaxerror.readingstamp.data.local.SessionEntity
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.StickerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v3 표 묶음(기록·책·녹음 판·사진·확인)을 화면이 보는 기록 한 건으로 조립하는 규칙 시험. 순수 JVM. */
class SessionMapperTest {

    private val session = SessionEntity(
        id = "s1",
        childId = "c1",
        bookId = "b1",
        date = "2026-12-07",
        category = ReadingCategory.NEWS,
        selfRating = 2,
        extractedText = "Once upon a time",
        createdAt = 1_000,
        updatedAt = 2_000
    )

    private val book = BookEntity(
        id = "b1",
        childId = "c1",
        title = "The Little Fox",
        normalizedTitle = "thelittlefox",
        category = ReadingCategory.BOOK,
        createdAt = 1_000,
        updatedAt = 1_000
    )

    @Test
    fun `가장 높은 녹음 판이 소리로 나온다`() {
        val result = SessionMapper.toDomain(
            bundle(
                recordings = listOf(
                    recording(version = 2, fileName = "take_2.m4a", durationMs = 45_900),
                    recording(version = 1, fileName = "take_1.m4a", durationMs = 30_000),
                    // 지운 판은 번호가 더 커도 소리가 아니다.
                    recording(version = 3, fileName = "take_3.m4a", durationMs = 60_000, deletedAt = 9_000)
                )
            )
        )

        assertEquals("take_2.m4a", result.audioPath)
        assertEquals(45, result.durationSec)
        assertEquals(2, result.recordingVersion)
        // 나머지는 기록 행과 책에서 온다.
        assertEquals("s1", result.id)
        assertEquals("c1", result.childId)
        assertEquals("2026-12-07", result.date)
        assertEquals(ReadingCategory.NEWS, result.category)
        assertEquals("The Little Fox", result.title)
        assertEquals("Once upon a time", result.extractedText)
        assertEquals(2, result.selfRating)
        assertEquals(1_000L, result.createdAt)
        assertEquals(2_000L, result.updatedAt)
    }

    @Test
    fun `최신 판에 붙은 확인이 확인이다`() {
        val result = SessionMapper.toDomain(
            bundle(
                recordings = listOf(recording(version = 1), recording(version = 2)),
                reviews = listOf(review(recordingId = "r2", sticker = StickerType.CLAP, memo = "또박또박", reviewedAt = 7_000))
            )
        )

        assertTrue(result.parentChecked)
        assertEquals(StickerType.CLAP, result.stickerType)
        assertEquals("또박또박", result.parentNote)
        assertEquals(7_000L, result.checkedAt)
    }

    @Test
    fun `옛 판에 붙은 확인은 확인으로 치지 않는다`() {
        val result = SessionMapper.toDomain(
            bundle(
                recordings = listOf(recording(version = 1), recording(version = 2)),
                reviews = listOf(review(recordingId = "r1"))
            )
        )

        assertFalse(result.parentChecked)
        assertEquals(StickerType.NONE, result.stickerType)
        assertNull(result.parentNote)
        assertNull(result.checkedAt)
    }

    @Test
    fun `취소된 확인은 확인으로 치지 않는다`() {
        val result = SessionMapper.toDomain(
            bundle(
                recordings = listOf(recording(version = 1)),
                reviews = listOf(review(recordingId = "r1", deletedAt = 6_000))
            )
        )

        assertFalse(result.parentChecked)
        assertEquals(StickerType.NONE, result.stickerType)
        assertNull(result.parentNote)
        assertNull(result.checkedAt)
    }

    @Test
    fun `녹음이 없는 기록은 판에 묶이지 않은 확인을 본다`() {
        val result = SessionMapper.toDomain(bundle(reviews = listOf(review(recordingId = null))))

        assertNull(result.audioPath)
        assertEquals(0, result.durationSec)
        assertTrue(result.parentChecked)
        assertEquals(StickerType.STAR, result.stickerType)
        assertEquals("잘했어", result.parentNote)
        assertEquals(5_000L, result.checkedAt)
    }

    @Test
    fun `같은 판에 확인이 여럿이면 가장 나중에 한 확인이 확인이다`() {
        val result = SessionMapper.toDomain(
            bundle(
                recordings = listOf(recording(version = 1)),
                reviews = listOf(
                    review(recordingId = "r1", sticker = StickerType.THUMBS_UP, memo = "먼저", reviewedAt = 3_000, id = "review-a"),
                    // 가장 나중에 한 확인이 목록 가운데 있어도 이것이 확인이다.
                    review(recordingId = "r1", sticker = StickerType.STAR, memo = "나중", reviewedAt = 8_000, id = "review-b"),
                    review(recordingId = "r1", sticker = StickerType.CLAP, memo = "가운데", reviewedAt = 5_000, id = "review-c"),
                    // 더 늦게 했어도 취소된 확인은 겨루지 않는다.
                    review(recordingId = "r1", sticker = StickerType.NONE, memo = "취소", reviewedAt = 9_000, deletedAt = 9_500, id = "review-d")
                )
            )
        )

        assertTrue(result.parentChecked)
        assertEquals(StickerType.STAR, result.stickerType)
        assertEquals("나중", result.parentNote)
        assertEquals(8_000L, result.checkedAt)
    }

    @Test
    fun `사진은 position 순서다`() {
        val result = SessionMapper.toDomain(
            bundle(
                photos = listOf(
                    photo(position = 2, fileName = "page_3.jpg"),
                    photo(position = 0, fileName = "page_1.jpg"),
                    // 지운 사진은 빠진다.
                    photo(position = 3, fileName = "page_4.jpg", deletedAt = 8_000),
                    photo(position = 1, fileName = "page_2.jpg")
                )
            )
        )

        assertEquals(listOf("page_1.jpg", "page_2.jpg", "page_3.jpg"), result.photoPaths)
    }

    private fun bundle(
        recordings: List<RecordingEntity> = emptyList(),
        photos: List<PhotoEntity> = emptyList(),
        reviews: List<ReviewEntity> = emptyList()
    ) = SessionBundle(
        session = session,
        book = book,
        recordings = recordings,
        photos = photos,
        reviews = reviews
    )

    private fun recording(
        version: Int,
        fileName: String = "take_$version.m4a",
        durationMs: Long = 30_000,
        deletedAt: Long? = null
    ) = RecordingEntity(
        id = "r$version",
        sessionId = "s1",
        version = version,
        fileName = fileName,
        durationMs = durationMs,
        sizeBytes = null,
        sha256 = null,
        createdAt = 1_000L * version,
        updatedAt = 1_000L * version,
        deletedAt = deletedAt
    )

    private fun review(
        recordingId: String?,
        sticker: StickerType = StickerType.STAR,
        memo: String? = "잘했어",
        reviewedAt: Long = 5_000,
        deletedAt: Long? = null,
        id: String = "review-$recordingId"
    ) = ReviewEntity(
        id = id,
        sessionId = "s1",
        recordingId = recordingId,
        sticker = sticker,
        memo = memo,
        reviewedAt = reviewedAt,
        createdAt = reviewedAt,
        updatedAt = reviewedAt,
        deletedAt = deletedAt
    )

    private fun photo(position: Int, fileName: String, deletedAt: Long? = null) = PhotoEntity(
        id = "p$position",
        sessionId = "s1",
        position = position,
        fileName = fileName,
        originalFileName = null,
        createdAt = 1_000,
        updatedAt = 1_000,
        deletedAt = deletedAt
    )
}
