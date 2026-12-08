package com.syntaxerror.readingstamp.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.StickerType

/*
 * v3 표 여섯 개(설계 7장). 모든 표가 같은 약속을 따른다.
 * - id는 UUID 문자열이다. 자동 증가 번호는 쓰지 않는다.
 * - updatedAt(ms), rev(바꿀 때마다 +1), deletedAt(지움 표시)을 둔다. 지워지지 않은 행은 deletedAt이 null이다.
 * - 읽기 질의는 deletedAt이 null인 행만 본다.
 * - 파일(녹음·사진)은 경로가 아니라 앱 내부 저장소 기준 파일 이름만 담는다.
 */

/** 아이. 하루 목표(분)와 주간 목표(일수)를 담는다. */
@Entity(tableName = "children")
data class ChildEntity(
    @PrimaryKey val id: String,
    val name: String,
    val dailyGoalMin: Int,
    val weeklyGoalDays: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val rev: Int = 1,
    val deletedAt: Long? = null
)

/**
 * 책. [title]은 쓴 그대로이고, [normalizedTitle]은 같은 책을 찾는 열쇠다(TitleKey).
 * 같은 아이의 같은 열쇠는 한 권이다.
 */
@Entity(
    tableName = "books",
    indices = [Index(value = ["childId", "normalizedTitle"])]
)
data class BookEntity(
    @PrimaryKey val id: String,
    val childId: String,
    val title: String,
    val normalizedTitle: String,
    val category: ReadingCategory,
    val createdAt: Long,
    val updatedAt: Long,
    val rev: Int = 1,
    val deletedAt: Long? = null
)

/** 리딩 기록 한 번. 소리(녹음 판)·사진·확인은 각자의 표에 둔다. */
@Entity(
    tableName = "sessions",
    indices = [Index(value = ["childId", "date"]), Index(value = ["bookId"])]
)
data class SessionEntity(
    @PrimaryKey val id: String,
    val childId: String,
    val bookId: String,
    /** YYYY-MM-DD */
    val date: String,
    val category: ReadingCategory,
    /** 아이가 스스로 남긴 별점(0 = 미선택, 1~3) */
    val selfRating: Int,
    /** ML Kit으로 뽑아 둔 본문 캐시 */
    val extractedText: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val rev: Int = 1,
    val deletedAt: Long? = null
)

/** 녹음 판. 한 기록에 판이 1개 이상이고 [version]은 1부터다. 다시 녹음하면 새 판이 생기고 옛 판은 남는다. */
@Entity(
    tableName = "recordings",
    indices = [Index(value = ["sessionId", "version"], unique = true)]
)
data class RecordingEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val version: Int,
    /** files/audio 아래의 파일 이름 */
    val fileName: String,
    val durationMs: Long,
    /** 옛 기록에는 크기·해시가 없어 null일 수 있다. */
    val sizeBytes: Long?,
    val sha256: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val rev: Int = 1,
    val deletedAt: Long? = null
)

/** 사진. [position]은 0부터다. */
@Entity(
    tableName = "photos",
    indices = [Index(value = ["sessionId"])]
)
data class PhotoEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val position: Int,
    /** files/photos 아래의 파일 이름(축소본) */
    val fileName: String,
    /** 이 기기에만 둔 원본의 파일 이름. 없으면 null. */
    val originalFileName: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val rev: Int = 1,
    val deletedAt: Long? = null
)

/**
 * 부모 확인(도장). 특정 녹음 판([recordingId])에 묶이고, 녹음이 없는 옛 기록의 확인은 null이다.
 * 확인했다는 것은 지워지지 않은 행이 있다는 뜻이고, 확인 취소는 그 행의 [deletedAt]을 표시하는 것이다.
 */
@Entity(
    tableName = "reviews",
    indices = [Index(value = ["sessionId"])]
)
data class ReviewEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val recordingId: String?,
    val sticker: StickerType,
    val memo: String?,
    /** 확인한 때(ms) */
    val reviewedAt: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val rev: Int = 1,
    val deletedAt: Long? = null
)
