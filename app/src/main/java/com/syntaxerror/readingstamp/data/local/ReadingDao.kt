package com.syntaxerror.readingstamp.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * v3 표(아이·책·기록·녹음 판·사진·확인) 질의.
 *
 * - 읽기 질의는 지움 표시(deletedAt)가 없는 행만 본다. 기록 묶음([SessionBundle])에 딸려 오는 녹음 판·사진·확인은
 *   지운 것까지 오고, 거르는 일은 SessionMapper가 한다.
 * - 지우기는 행을 없애지 않고 deletedAt을 표시한다. 행을 고칠 때마다 rev를 1 올린다.
 */
@Dao
interface ReadingDao {

    // ---------------------------------------------------------------- 기록 묶음

    /** 아이의 기록. 최신 날짜·최신 작성 순. */
    @Transaction
    @Query(
        "SELECT * FROM sessions WHERE childId = :childId AND deletedAt IS NULL " +
            "ORDER BY date DESC, createdAt DESC"
    )
    fun observeBundles(childId: String): Flow<List<SessionBundle>>

    @Transaction
    @Query("SELECT * FROM sessions WHERE id = :id AND deletedAt IS NULL")
    fun observeBundle(id: String): Flow<SessionBundle?>

    @Transaction
    @Query("SELECT * FROM sessions WHERE id = :id AND deletedAt IS NULL")
    suspend fun getBundle(id: String): SessionBundle?

    /** 모든 아이의 기록. 오래된 날짜·작성 순. */
    @Transaction
    @Query("SELECT * FROM sessions WHERE deletedAt IS NULL ORDER BY date ASC, createdAt ASC")
    suspend fun getAllBundles(): List<SessionBundle>

    /** 아이가 최근에 읽은 책 제목. 같은 제목은 한 번만, 마지막으로 읽은 때가 늦은 순. 지운 기록·지운 책은 빼고 본다. */
    @Query(
        "SELECT b.title FROM sessions s INNER JOIN books b ON b.id = s.bookId " +
            "WHERE s.childId = :childId AND s.deletedAt IS NULL AND b.deletedAt IS NULL AND b.title != '' " +
            "GROUP BY b.title ORDER BY MAX(s.createdAt) DESC LIMIT :limit"
    )
    fun observeRecentTitles(childId: String, limit: Int): Flow<List<String>>

    // ---------------------------------------------------------------- 아이

    @Query("SELECT * FROM children WHERE deletedAt IS NULL ORDER BY createdAt ASC")
    fun observeChildren(): Flow<List<ChildEntity>>

    @Query("SELECT * FROM children WHERE deletedAt IS NULL ORDER BY createdAt ASC")
    suspend fun getChildren(): List<ChildEntity>

    /** 지워지지 않은 기록 가운데 가장 최근에 만든 기록의 아이(지워지지 않은 아이만). 그런 기록이 없으면 null. */
    @Query(
        "SELECT s.childId FROM sessions s INNER JOIN children c ON c.id = s.childId " +
            "WHERE s.deletedAt IS NULL AND c.deletedAt IS NULL ORDER BY s.createdAt DESC, s.id ASC LIMIT 1"
    )
    suspend fun childWithLatestSession(): String?

    @Insert
    suspend fun insertChild(child: ChildEntity)

    @Query(
        "UPDATE children SET name = :name, dailyGoalMin = :dailyGoalMin, weeklyGoalDays = :weeklyGoalDays, " +
            "updatedAt = :updatedAt, rev = rev + 1 WHERE id = :id AND deletedAt IS NULL"
    )
    suspend fun updateChild(id: String, name: String, dailyGoalMin: Int, weeklyGoalDays: Int, updatedAt: Long)

    // ---------------------------------------------------------------- 책

    /** 아이의 같은 책(정리한 제목이 같은 것). 여럿이면 먼저 만든 책. */
    @Query(
        "SELECT * FROM books WHERE childId = :childId AND normalizedTitle = :normalizedTitle " +
            "AND deletedAt IS NULL ORDER BY createdAt ASC LIMIT 1"
    )
    suspend fun findBook(childId: String, normalizedTitle: String): BookEntity?

    @Insert
    suspend fun insertBook(book: BookEntity)

    // ---------------------------------------------------------------- 기록 쓰기

    @Insert
    suspend fun insertSession(session: SessionEntity)

    @Insert
    suspend fun insertRecording(recording: RecordingEntity)

    @Insert
    suspend fun insertPhotos(photos: List<PhotoEntity>)

    @Insert
    suspend fun insertReview(review: ReviewEntity)

    @Update
    suspend fun updateReview(review: ReviewEntity)

    @Query(
        "UPDATE sessions SET selfRating = :rating, updatedAt = :updatedAt, rev = rev + 1 " +
            "WHERE id = :id AND deletedAt IS NULL"
    )
    suspend fun updateSelfRating(id: String, rating: Int, updatedAt: Long)

    /**
     * 기록의 가장 높은 녹음 판 번호. (sessionId, version)이 겹치면 안 되므로 지운 판까지 센다.
     * 판이 하나도 없으면 null.
     */
    @Query("SELECT MAX(version) FROM recordings WHERE sessionId = :sessionId")
    suspend fun maxRecordingVersion(sessionId: String): Int?

    // ---------------------------------------------------------------- 지움 표시

    @Query(
        "UPDATE sessions SET deletedAt = :now, updatedAt = :now, rev = rev + 1 " +
            "WHERE id = :id AND deletedAt IS NULL"
    )
    suspend fun markSessionDeleted(id: String, now: Long)

    @Query(
        "UPDATE recordings SET deletedAt = :now, updatedAt = :now, rev = rev + 1 " +
            "WHERE sessionId = :sessionId AND deletedAt IS NULL"
    )
    suspend fun markRecordingsDeleted(sessionId: String, now: Long)

    @Query(
        "UPDATE photos SET deletedAt = :now, updatedAt = :now, rev = rev + 1 " +
            "WHERE sessionId = :sessionId AND deletedAt IS NULL"
    )
    suspend fun markPhotosDeleted(sessionId: String, now: Long)

    @Query(
        "UPDATE reviews SET deletedAt = :now, updatedAt = :now, rev = rev + 1 " +
            "WHERE sessionId = :sessionId AND deletedAt IS NULL"
    )
    suspend fun markReviewsDeleted(sessionId: String, now: Long)

    @Query(
        "UPDATE reviews SET deletedAt = :now, updatedAt = :now, rev = rev + 1 " +
            "WHERE id = :id AND deletedAt IS NULL"
    )
    suspend fun markReviewDeleted(id: String, now: Long)

    // ---------------------------------------------------------------- 파일 정리

    /** 지워지지 않은 모든 녹음 판의 파일 이름. */
    @Query("SELECT fileName FROM recordings WHERE deletedAt IS NULL")
    suspend fun liveAudioFileNames(): List<String>

    /** 지워지지 않은 모든 사진의 축소본(files/photos) 파일 이름. */
    @Query("SELECT fileName FROM photos WHERE deletedAt IS NULL")
    suspend fun livePhotoFileNames(): List<String>

    /** 지워지지 않은 모든 사진의 원본(files/photos_orig) 파일 이름. */
    @Query("SELECT originalFileName FROM photos WHERE deletedAt IS NULL AND originalFileName IS NOT NULL")
    suspend fun liveOriginalFileNames(): List<String>

    /** 원본 이름이 적힌 지워지지 않은 사진. */
    @Query("SELECT * FROM photos WHERE deletedAt IS NULL AND originalFileName IS NOT NULL")
    suspend fun getLivePhotosWithOriginal(): List<PhotoEntity>

    /** [cutoff]보다 먼저 만든, 원본 이름이 적힌 지워지지 않은 사진에서 원본 이름을 지운다(rev +1). */
    @Query(
        "UPDATE photos SET originalFileName = NULL, updatedAt = :now, rev = rev + 1 " +
            "WHERE deletedAt IS NULL AND originalFileName IS NOT NULL AND createdAt < :cutoff"
    )
    suspend fun clearOriginalsCreatedBefore(cutoff: Long, now: Long)

    // ---------------------------------------------------------------- 백업 내보내기
    // 지워지지 않은 행만. 녹음 판·사진·확인은 지워지지 않은 기록에 딸린 것만.

    @Query("SELECT * FROM books WHERE deletedAt IS NULL ORDER BY createdAt ASC, id ASC")
    suspend fun getLiveBooks(): List<BookEntity>

    @Query("SELECT * FROM sessions WHERE deletedAt IS NULL ORDER BY date ASC, createdAt ASC, id ASC")
    suspend fun getLiveSessions(): List<SessionEntity>

    @Query(
        "SELECT * FROM recordings WHERE deletedAt IS NULL " +
            "AND sessionId IN (SELECT id FROM sessions WHERE deletedAt IS NULL) ORDER BY sessionId ASC, version ASC"
    )
    suspend fun getLiveRecordings(): List<RecordingEntity>

    @Query(
        "SELECT * FROM photos WHERE deletedAt IS NULL " +
            "AND sessionId IN (SELECT id FROM sessions WHERE deletedAt IS NULL) ORDER BY sessionId ASC, position ASC, id ASC"
    )
    suspend fun getLivePhotos(): List<PhotoEntity>

    @Query(
        "SELECT * FROM reviews WHERE deletedAt IS NULL " +
            "AND sessionId IN (SELECT id FROM sessions WHERE deletedAt IS NULL) ORDER BY sessionId ASC, reviewedAt ASC, id ASC"
    )
    suspend fun getLiveReviews(): List<ReviewEntity>

    // ---------------------------------------------------------------- 가져오기
    // "있다"는 지움 표시가 된 행까지 센다. 지운 행의 id는 다시 쓰지 않는다.

    /** 아이의 지워지지 않은 기록 수. */
    @Query("SELECT COUNT(*) FROM sessions WHERE childId = :childId AND deletedAt IS NULL")
    suspend fun countLiveSessions(childId: String): Int

    @Query("SELECT EXISTS(SELECT 1 FROM sessions WHERE id = :id AND deletedAt IS NULL)")
    suspend fun isLiveSession(id: String): Boolean

    /** 이 id의 기록이 지움 표시된 채 있는지. */
    @Query("SELECT EXISTS(SELECT 1 FROM sessions WHERE id = :id AND deletedAt IS NOT NULL)")
    suspend fun isDeletedSession(id: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM books WHERE id = :id)")
    suspend fun bookExists(id: String): Boolean

    /** 이 id이거나 같은 (기록, 판 번호)인 녹음 판이 있는지. (sessionId, version)은 UNIQUE다. */
    @Query("SELECT EXISTS(SELECT 1 FROM recordings WHERE id = :id OR (sessionId = :sessionId AND version = :version))")
    suspend fun recordingTaken(id: String, sessionId: String, version: Int): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM photos WHERE id = :id)")
    suspend fun photoExists(id: String): Boolean

    // id가 이미 있는 행은 건너뛴다. 돌려받은 목록에서 -1이 건너뛴 행이다.

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBooksIfAbsent(books: List<BookEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSessionsIfAbsent(sessions: List<SessionEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertReviewsIfAbsent(reviews: List<ReviewEntity>): List<Long>
}
