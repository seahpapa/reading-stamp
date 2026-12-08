package com.syntaxerror.readingstamp.data.repository

import com.syntaxerror.readingstamp.data.local.RecordingEntity
import com.syntaxerror.readingstamp.data.local.ReviewEntity
import com.syntaxerror.readingstamp.data.local.SessionBundle
import com.syntaxerror.readingstamp.data.model.ReadingSession
import com.syntaxerror.readingstamp.data.model.StickerType

/**
 * v3 표 묶음을 화면이 보는 기록 한 건으로 조립한다.
 *
 * - 소리 = 지워지지 않은 녹음 판 중 version이 가장 큰 것(최신 판).
 * - 확인 = 지워지지 않은 확인 중 최신 판에 묶인 것. 녹음이 없으면 판에 묶이지 않은(recordingId null) 것.
 *   옛 판에 붙은 확인과 취소된 확인은 확인이 아니다.
 * - 사진 = 지워지지 않은 사진을 position 순서로.
 * - 제목 = 책 제목(책이 없으면 빈 글자).
 */
object SessionMapper {

    fun toDomain(bundle: SessionBundle): ReadingSession {
        val session = bundle.session
        val latest = latestRecording(bundle.recordings)
        val review = activeReview(bundle.reviews, latest)
        return ReadingSession(
            id = session.id,
            childId = session.childId,
            date = session.date,
            category = session.category,
            title = bundle.book?.title ?: "",
            audioPath = latest?.fileName,
            durationSec = latest?.let { (it.durationMs / 1000).toInt() } ?: 0,
            photoPaths = bundle.photos
                .filter { it.deletedAt == null }
                .sortedBy { it.position }
                .map { it.fileName },
            extractedText = session.extractedText,
            parentChecked = review != null,
            stickerType = review?.sticker ?: StickerType.NONE,
            parentNote = review?.memo,
            checkedAt = review?.reviewedAt,
            selfRating = session.selfRating,
            createdAt = session.createdAt,
            updatedAt = session.updatedAt,
            recordingVersion = latest?.version ?: 1
        )
    }

    /** 지워지지 않은 녹음 판 중 가장 높은 판. 없으면 null. */
    fun latestRecording(recordings: List<RecordingEntity>): RecordingEntity? =
        recordings.filter { it.deletedAt == null }.maxByOrNull { it.version }

    /** 지금 유효한 확인들: 지워지지 않았고 [latest]에 묶인 것([latest]가 없으면 판에 묶이지 않은 것). */
    fun activeReviews(reviews: List<ReviewEntity>, latest: RecordingEntity?): List<ReviewEntity> =
        reviews.filter { it.deletedAt == null && it.recordingId == latest?.id }

    /** 지금 유효한 확인. [activeReviews]가 여럿이면 가장 나중에 한 확인. */
    fun activeReview(reviews: List<ReviewEntity>, latest: RecordingEntity?): ReviewEntity? =
        activeReviews(reviews, latest).maxByOrNull { it.reviewedAt }
}
