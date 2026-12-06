package com.syntaxerror.readingstamp.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.StickerType

/**
 * 한 번의 리딩 기록.
 *
 * - [audioPath]와 [photoPaths]에는 파일의 절대 경로가 아니라 앱 내부 저장소 기준
 *   파일 이름만 담는다. (기기 이전·백업 복원 시에도 그대로 쓸 수 있게 하기 위함)
 * - [selfRating]은 아이가 스스로 남긴 별점(0 = 미선택, 1~3).
 */
@Entity(
    tableName = "reading_sessions",
    indices = [Index(value = ["profileId", "date"])]
)
data class ReadingSessionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val profileId: Long,
    /** YYYY-MM-DD */
    val date: String,
    val category: ReadingCategory,
    val title: String,
    /** files/audio 아래의 파일 이름 */
    val audioPath: String? = null,
    val durationSec: Int = 0,
    /** files/photos 아래의 파일 이름 목록 */
    val photoPaths: List<String> = emptyList(),
    /** ML Kit으로 뽑아 둔 본문 캐시 */
    val extractedText: String? = null,
    val parentChecked: Boolean = false,
    val stickerType: StickerType = StickerType.NONE,
    val parentNote: String? = null,
    val selfRating: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val effectiveSticker: StickerType
        get() = if (parentChecked) stickerType else StickerType.NONE
}
