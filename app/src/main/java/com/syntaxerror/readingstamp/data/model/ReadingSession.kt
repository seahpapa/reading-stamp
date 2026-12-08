package com.syntaxerror.readingstamp.data.model

/**
 * 화면이 보는 리딩 기록 한 건.
 *
 * 저장 모양(Room 표)과 떨어져 있어서 저장소 속만 바꿔도 화면·ViewModel·백업은 그대로다.
 * - [id]·[childId]는 문자열이다. 화면은 id를 열어 보지 않고 그대로 넘기기만 한다.
 * - [audioPath]와 [photoPaths]에는 앱 보관 폴더 기준 파일 이름만 담는다.
 * - [selfRating]은 아이가 스스로 남긴 별점(0 = 미선택, 1~3).
 * - [checkedAt]은 부모가 확인 도장을 찍은 시각(ms). 확인 전·확인 취소 시 null.
 * - [recordingVersion]은 [audioPath]가 몇 번째 녹음 판인지다(처음 녹음이 1).
 */
data class ReadingSession(
    val id: String,
    val childId: String,
    /** YYYY-MM-DD */
    val date: String,
    val category: ReadingCategory,
    val title: String,
    val audioPath: String?,
    val durationSec: Int,
    val photoPaths: List<String>,
    val extractedText: String?,
    val parentChecked: Boolean,
    val stickerType: StickerType,
    val parentNote: String?,
    val checkedAt: Long?,
    val selfRating: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val recordingVersion: Int = 1
) {
    /** 확인 전이면 스티커를 고른 적이 있어도 보이지 않는다. */
    val effectiveSticker: StickerType
        get() = if (parentChecked) stickerType else StickerType.NONE
}

/** 아이 한 명(자녀 프로필). */
data class ChildProfile(
    val id: String,
    val name: String,
    /** 하루 목표(분) */
    val dailyGoalMin: Int,
    /** 주간 목표(일수) */
    val weeklyGoalDays: Int,
    val createdAt: Long
)

/** 보관 폴더에 저장을 마친 녹음 파일. [fileName]은 녹음 보관 폴더 기준 이름이다. */
data class SavedAudio(
    val fileName: String,
    val durationSec: Int,
    val sizeBytes: Long? = null,
    val sha256: String? = null
)

/** 새로 만들 기록. 저장소가 id와 만든 시각을 붙인다. */
data class NewSession(
    val childId: String,
    /** YYYY-MM-DD */
    val date: String,
    val category: ReadingCategory,
    val title: String,
    val audio: SavedAudio,
    /** 사진 보관 폴더 기준 파일 이름 */
    val photoNames: List<String>,
    val extractedText: String?
)
