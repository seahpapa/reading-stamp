package com.syntaxerror.readingstamp.util

import com.syntaxerror.readingstamp.data.local.BookEntity
import com.syntaxerror.readingstamp.data.local.ChildEntity
import com.syntaxerror.readingstamp.data.local.PhotoEntity
import com.syntaxerror.readingstamp.data.local.RecordingEntity
import com.syntaxerror.readingstamp.data.local.ReviewEntity
import com.syntaxerror.readingstamp.data.local.SessionEntity
import com.syntaxerror.readingstamp.data.migration.LegacyConversion
import com.syntaxerror.readingstamp.data.migration.LegacyProfile
import com.syntaxerror.readingstamp.data.migration.LegacySession
import com.syntaxerror.readingstamp.data.migration.RowSet
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.StickerType
import kotlinx.serialization.Serializable

/*
 * 백업 ZIP의 manifest.json 형식. ZIP에는 manifest.json, audio/<파일 이름>, photos/<파일 이름>이 들어간다.
 * - v2(1.3부터 쓴다): 표마다 지워지지 않은 행을 엔티티와 같은 필드로 담는다. id가 UUID라서 불러올 때 이미 있는 행을
 *   건너뛸 수 있다. 사진은 축소본만 담고 원본 이름(originalFileName)은 넣지 않는다. 원본은 이 기기에만 둔다.
 * - v1(1.2까지 썼다): 아이와 기록을 1.2의 한 줄 모양으로 담았다. 이제 읽기만 하고, 옛 기록 변환([LegacyConversion])을
 *   거쳐 v2와 같은 길로 불러온다.
 * 종류는 [ReadingCategory.code], 스티커는 [StickerType] 이름(글자)으로 담는다. 모르는 값은 불러올 때 기타·없음이 된다.
 */

/**
 * 불러오기 결과. [added]·[skipped]·[deletedSkipped]는 기록 수이고, [missingFiles]는 백업에 없던 녹음·사진 파일 수다.
 * [skipped]는 이미 있는 기록이라 건너뛴 수, [deletedSkipped]는 이 기기에서 지운 기록이라 되살리지 않은 수다.
 */
data class ImportReport(val added: Int, val skipped: Int, val missingFiles: Int, val deletedSkipped: Int = 0)

/** 내보내기 결과: 담은 기록 수와 녹음·사진 파일 수. */
data class ExportReport(val sessions: Int, val audioFiles: Int, val photoFiles: Int)

/** manifest의 형식 번호만 먼저 읽을 때 쓴다. 번호가 없는 manifest는 v1로 본다. */
@Serializable
data class BackupHeader(val schemaVersion: Int = BackupManifestV1.SCHEMA_VERSION)

// ------------------------------------------------------------------ v2

@Serializable
data class BackupManifestV2(
    val schemaVersion: Int = SCHEMA_VERSION,
    val appVersion: String = "",
    val exportedAt: Long = 0L,
    val children: List<BackupChild> = emptyList(),
    val books: List<BackupBook> = emptyList(),
    val sessions: List<BackupSession> = emptyList(),
    val recordings: List<BackupRecording> = emptyList(),
    val photos: List<BackupPhoto> = emptyList(),
    val reviews: List<BackupReview> = emptyList()
) {
    companion object {
        const val SCHEMA_VERSION = 2
    }
}

/** [ChildEntity]와 같은 필드. */
@Serializable
data class BackupChild(
    val id: String,
    val name: String,
    val dailyGoalMin: Int,
    val weeklyGoalDays: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val rev: Int = 1,
    val deletedAt: Long? = null
)

/** [BookEntity]와 같은 필드. [category]는 [ReadingCategory.code]다. */
@Serializable
data class BackupBook(
    val id: String,
    val childId: String,
    val title: String,
    val normalizedTitle: String,
    val category: String,
    val createdAt: Long,
    val updatedAt: Long,
    val rev: Int = 1,
    val deletedAt: Long? = null
)

/** [SessionEntity]와 같은 필드. [category]는 [ReadingCategory.code]다. */
@Serializable
data class BackupSession(
    val id: String,
    val childId: String,
    val bookId: String,
    val date: String,
    val category: String,
    val selfRating: Int,
    val extractedText: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val rev: Int = 1,
    val deletedAt: Long? = null
)

/** [RecordingEntity]와 같은 필드. [fileName]은 ZIP의 audio/ 아래 이름이다. */
@Serializable
data class BackupRecording(
    val id: String,
    val sessionId: String,
    val version: Int,
    val fileName: String,
    val durationMs: Long,
    val sizeBytes: Long? = null,
    val sha256: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val rev: Int = 1,
    val deletedAt: Long? = null
)

/** [PhotoEntity]와 같은 필드에서 원본 이름만 뺐다. [fileName]은 ZIP의 photos/ 아래 축소본 이름이다. */
@Serializable
data class BackupPhoto(
    val id: String,
    val sessionId: String,
    val position: Int,
    val fileName: String,
    val createdAt: Long,
    val updatedAt: Long,
    val rev: Int = 1,
    val deletedAt: Long? = null
)

/** [ReviewEntity]와 같은 필드. [sticker]는 [StickerType] 이름이다. */
@Serializable
data class BackupReview(
    val id: String,
    val sessionId: String,
    val recordingId: String? = null,
    val sticker: String,
    val memo: String? = null,
    val reviewedAt: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val rev: Int = 1,
    val deletedAt: Long? = null
)

/** 내보낼 행으로 v2 manifest를 만든다. 사진의 원본 이름은 넣지 않는다. */
fun RowSet.toManifestV2(appVersion: String, exportedAt: Long): BackupManifestV2 = BackupManifestV2(
    appVersion = appVersion,
    exportedAt = exportedAt,
    children = children.map {
        BackupChild(
            id = it.id,
            name = it.name,
            dailyGoalMin = it.dailyGoalMin,
            weeklyGoalDays = it.weeklyGoalDays,
            createdAt = it.createdAt,
            updatedAt = it.updatedAt,
            rev = it.rev,
            deletedAt = it.deletedAt
        )
    },
    books = books.map {
        BackupBook(
            id = it.id,
            childId = it.childId,
            title = it.title,
            normalizedTitle = it.normalizedTitle,
            category = it.category.code,
            createdAt = it.createdAt,
            updatedAt = it.updatedAt,
            rev = it.rev,
            deletedAt = it.deletedAt
        )
    },
    sessions = sessions.map {
        BackupSession(
            id = it.id,
            childId = it.childId,
            bookId = it.bookId,
            date = it.date,
            category = it.category.code,
            selfRating = it.selfRating,
            extractedText = it.extractedText,
            createdAt = it.createdAt,
            updatedAt = it.updatedAt,
            rev = it.rev,
            deletedAt = it.deletedAt
        )
    },
    recordings = recordings.map {
        BackupRecording(
            id = it.id,
            sessionId = it.sessionId,
            version = it.version,
            fileName = it.fileName,
            durationMs = it.durationMs,
            sizeBytes = it.sizeBytes,
            sha256 = it.sha256,
            createdAt = it.createdAt,
            updatedAt = it.updatedAt,
            rev = it.rev,
            deletedAt = it.deletedAt
        )
    },
    photos = photos.map {
        BackupPhoto(
            id = it.id,
            sessionId = it.sessionId,
            position = it.position,
            fileName = it.fileName,
            createdAt = it.createdAt,
            updatedAt = it.updatedAt,
            rev = it.rev,
            deletedAt = it.deletedAt
        )
    },
    reviews = reviews.map {
        BackupReview(
            id = it.id,
            sessionId = it.sessionId,
            recordingId = it.recordingId,
            sticker = it.sticker.name,
            memo = it.memo,
            reviewedAt = it.reviewedAt,
            createdAt = it.createdAt,
            updatedAt = it.updatedAt,
            rev = it.rev,
            deletedAt = it.deletedAt
        )
    }
)

/** v2 manifest를 넣을 행으로 바꾼다. 파일 이름은 백업에 적힌 그대로이고, 사진의 원본 이름은 없다. */
fun BackupManifestV2.toRows(): RowSet = RowSet(
    children = children.map {
        ChildEntity(
            id = it.id,
            name = it.name,
            dailyGoalMin = it.dailyGoalMin,
            weeklyGoalDays = it.weeklyGoalDays,
            createdAt = it.createdAt,
            updatedAt = it.updatedAt,
            rev = it.rev,
            deletedAt = it.deletedAt
        )
    },
    books = books.map {
        BookEntity(
            id = it.id,
            childId = it.childId,
            title = it.title,
            normalizedTitle = it.normalizedTitle,
            category = ReadingCategory.fromCode(it.category),
            createdAt = it.createdAt,
            updatedAt = it.updatedAt,
            rev = it.rev,
            deletedAt = it.deletedAt
        )
    },
    sessions = sessions.map {
        SessionEntity(
            id = it.id,
            childId = it.childId,
            bookId = it.bookId,
            date = it.date,
            category = ReadingCategory.fromCode(it.category),
            selfRating = it.selfRating,
            extractedText = it.extractedText,
            createdAt = it.createdAt,
            updatedAt = it.updatedAt,
            rev = it.rev,
            deletedAt = it.deletedAt
        )
    },
    recordings = recordings.map {
        RecordingEntity(
            id = it.id,
            sessionId = it.sessionId,
            version = it.version,
            fileName = it.fileName,
            durationMs = it.durationMs,
            sizeBytes = it.sizeBytes,
            sha256 = it.sha256,
            createdAt = it.createdAt,
            updatedAt = it.updatedAt,
            rev = it.rev,
            deletedAt = it.deletedAt
        )
    },
    photos = photos.map {
        PhotoEntity(
            id = it.id,
            sessionId = it.sessionId,
            position = it.position,
            fileName = it.fileName,
            originalFileName = null,
            createdAt = it.createdAt,
            updatedAt = it.updatedAt,
            rev = it.rev,
            deletedAt = it.deletedAt
        )
    },
    reviews = reviews.map {
        ReviewEntity(
            id = it.id,
            sessionId = it.sessionId,
            recordingId = it.recordingId,
            sticker = StickerType.fromName(it.sticker),
            memo = it.memo,
            reviewedAt = it.reviewedAt,
            createdAt = it.createdAt,
            updatedAt = it.updatedAt,
            rev = it.rev,
            deletedAt = it.deletedAt
        )
    }
)

// ------------------------------------------------------------------ v1 (1.2까지, 읽기만)

/** 1.2까지의 manifest. 기록에 id가 없고, 기록은 1.2 DB의 아이 번호(Long)로 아이를 가리킨다. */
@Serializable
data class BackupManifestV1(
    val schemaVersion: Int = SCHEMA_VERSION,
    val appVersion: String = "1.0.0",
    val exportedAt: Long = 0L,
    val profiles: List<BackupProfileV1> = emptyList(),
    val sessions: List<BackupSessionV1> = emptyList()
) {
    companion object {
        const val SCHEMA_VERSION = 1
    }
}

@Serializable
data class BackupProfileV1(
    val id: Long,
    val name: String,
    val dailyGoalMin: Int,
    val weeklyGoalDays: Int,
    val createdAt: Long
)

@Serializable
data class BackupSessionV1(
    val profileId: Long,
    val date: String,
    /** [ReadingCategory.code] */
    val category: String,
    val title: String,
    val audioFile: String? = null,
    val durationSec: Int = 0,
    val photoFiles: List<String> = emptyList(),
    val extractedText: String? = null,
    val parentChecked: Boolean = false,
    val stickerType: String = "NONE",
    val parentNote: String? = null,
    /** 부모 확인 시각(ms). v1.2 백업부터 들어 있고, 예전 백업에는 없다. */
    val checkedAt: Long? = null,
    val selfRating: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

/**
 * v1 manifest를 마이그레이션(2→3)과 같은 옛 기록 변환([LegacyConversion])으로 v3 행으로 바꾼다. 그래서 이미 옮겨진
 * 같은 기록은 같은 id가 된다. 파일 이름은 백업에 적힌 그대로 넘긴다. 같은 기록 쌍은 녹음·사진 이름 순서로도 순번을
 * 받으므로, 복사하며 바뀐 이름으로 변환하면 마이그레이션과 순번이 어긋날 수 있다. 이름은 복사할 때만 바꾼다.
 */
fun BackupManifestV1.toRows(): RowSet = LegacyConversion.convert(
    profiles = profiles.map {
        LegacyProfile(
            id = it.id,
            name = it.name,
            dailyGoalMin = it.dailyGoalMin,
            weeklyGoalDays = it.weeklyGoalDays,
            createdAt = it.createdAt
        )
    },
    sessions = sessions.mapIndexed { index, it ->
        LegacySession(
            // v1 백업의 기록에는 id가 없어 manifest 속 순번(1부터)을 쓴다. 변환에서는 마지막 순서 기준으로만 쓰인다.
            id = index + 1L,
            profileId = it.profileId,
            date = it.date,
            category = ReadingCategory.fromCode(it.category).name,
            title = it.title,
            audioPath = it.audioFile,
            durationSec = it.durationSec,
            photoPaths = it.photoFiles,
            extractedText = it.extractedText,
            parentChecked = it.parentChecked,
            stickerType = it.stickerType,
            parentNote = it.parentNote,
            checkedAt = it.checkedAt,
            selfRating = it.selfRating,
            createdAt = it.createdAt,
            updatedAt = it.updatedAt
        )
    }
)
