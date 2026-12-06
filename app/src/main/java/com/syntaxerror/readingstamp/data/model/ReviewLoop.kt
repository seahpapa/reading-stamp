package com.syntaxerror.readingstamp.data.model

import com.syntaxerror.readingstamp.data.local.ReadingSessionEntity

/**
 * 부모 확인 루프의 순수 로직.
 *
 * 화면·저장소에서 같은 규칙을 쓰도록 한곳에 모아 두고, Android 없이 JVM 테스트로 검증한다.
 * - 부모 확인 저장/취소 시 어떤 값이 남는지([reviewFields])
 * - 아이가 녹음을 다시 올리면 확인 상태가 어떻게 초기화되는지([reRecorded])
 * - 부모가 확인할 목록([pendingForParent])과 최근 확인 목록([recentlyConfirmed])
 * - 내 달력의 날짜별 표시([dayMarks])
 */
object ReviewLoop {

    /** 부모 확인 저장 결과. [checkedAt]은 확인을 찍었을 때만 값이 있다. */
    data class ReviewFields(
        val checked: Boolean,
        val sticker: StickerType,
        val note: String?,
        val checkedAt: Long?
    )

    /**
     * 부모가 '부모 확인 저장'을 눌렀을 때 DB에 남길 값.
     * 확인을 취소하면 스티커·메모·확인 시각을 모두 지운다(아이 화면에서도 함께 사라져야 하므로).
     */
    fun reviewFields(
        checked: Boolean,
        sticker: StickerType,
        note: String?,
        now: Long
    ): ReviewFields {
        if (!checked) {
            return ReviewFields(
                checked = false,
                sticker = StickerType.NONE,
                note = null,
                checkedAt = null
            )
        }
        return ReviewFields(
            checked = true,
            sticker = sticker,
            note = note?.trim()?.takeIf { it.isNotEmpty() },
            checkedAt = now
        )
    }

    /** 아이가 녹음을 다시 올렸을 때: 새 녹음으로 바꾸고 부모 확인을 처음 상태로 되돌린다. */
    fun reRecorded(
        session: ReadingSessionEntity,
        audioName: String,
        durationSec: Int,
        now: Long
    ): ReadingSessionEntity = session.copy(
        audioPath = audioName,
        durationSec = durationSec.coerceAtLeast(1),
        parentChecked = false,
        stickerType = StickerType.NONE,
        parentNote = null,
        checkedAt = null,
        updatedAt = now
    )

    /** 부모 '확인하기' 목록: 확인 대기 기록을 최신 날짜·최신 작성 순으로. */
    fun pendingForParent(sessions: List<ReadingSessionEntity>): List<ReadingSessionEntity> =
        sessions
            .filter { !it.parentChecked }
            .sortedWith(compareByDescending<ReadingSessionEntity> { it.date }.thenByDescending { it.createdAt })

    /** 부모가 최근에 확인한 기록(되돌리기 확인용). 확인 시각이 없는 예전 기록은 수정 시각으로 대신한다. */
    fun recentlyConfirmed(
        sessions: List<ReadingSessionEntity>,
        limit: Int = 5
    ): List<ReadingSessionEntity> =
        sessions
            .filter { it.parentChecked }
            .sortedByDescending { it.checkedAt ?: it.updatedAt }
            .take(limit)

    /** 내 달력에서 날짜별로 보여 줄 표시. */
    enum class DayMark { NONE, RECORDED, CONFIRMED }

    /**
     * 날짜별 표시를 계산한다.
     * 그날 기록 중 하나라도 부모 확인을 받았으면 [DayMark.CONFIRMED](초록 확인 도장),
     * 기록만 있으면 [DayMark.RECORDED](완료 도장)이다.
     */
    fun dayMarks(sessions: List<ReadingSessionEntity>): Map<String, DayMark> =
        sessions
            .filter { it.date.isNotBlank() }
            .groupBy { it.date }
            .mapValues { (_, daySessions) ->
                if (daySessions.any { it.parentChecked }) DayMark.CONFIRMED else DayMark.RECORDED
            }

    /** 오늘 리딩 화면의 "부모님이 확인했어요" 카드에 쓸 오늘의 확인 기록. */
    fun confirmedOn(
        sessions: List<ReadingSessionEntity>,
        date: String
    ): ReadingSessionEntity? =
        sessions
            .filter { it.date == date && it.parentChecked }
            .maxByOrNull { it.checkedAt ?: it.updatedAt }
}
