package com.syntaxerror.readingstamp.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.syntaxerror.readingstamp.data.model.StickerType
import kotlinx.coroutines.flow.Flow

@Dao
interface ReadingDao {

    // ---------------------------------------------------------------- sessions

    @Query(
        "SELECT * FROM reading_sessions WHERE profileId = :profileId " +
            "ORDER BY date DESC, createdAt DESC"
    )
    fun observeAll(profileId: Long): Flow<List<ReadingSessionEntity>>

    @Query(
        "SELECT * FROM reading_sessions WHERE profileId = :profileId " +
            "ORDER BY date ASC, createdAt ASC"
    )
    fun observeAllAscending(profileId: Long): Flow<List<ReadingSessionEntity>>

    @Query(
        "SELECT * FROM reading_sessions WHERE profileId = :profileId AND date = :date " +
            "ORDER BY createdAt DESC"
    )
    fun observeByDate(profileId: Long, date: String): Flow<List<ReadingSessionEntity>>

    @Query(
        "SELECT * FROM reading_sessions WHERE profileId = :profileId " +
            "AND date BETWEEN :startDate AND :endDate ORDER BY date ASC, createdAt ASC"
    )
    fun observeBetween(
        profileId: Long,
        startDate: String,
        endDate: String
    ): Flow<List<ReadingSessionEntity>>

    @Query(
        "SELECT * FROM reading_sessions WHERE profileId = :profileId " +
            "AND parentChecked = 0 ORDER BY date DESC, createdAt DESC"
    )
    fun observePending(profileId: Long): Flow<List<ReadingSessionEntity>>

    @Query("SELECT * FROM reading_sessions WHERE id = :id")
    fun observeById(id: Long): Flow<ReadingSessionEntity?>

    @Query("SELECT * FROM reading_sessions WHERE id = :id")
    suspend fun getById(id: Long): ReadingSessionEntity?

    @Query(
        "SELECT * FROM reading_sessions WHERE profileId = :profileId " +
            "ORDER BY date DESC, createdAt DESC"
    )
    suspend fun getAll(profileId: Long): List<ReadingSessionEntity>

    @Query("SELECT * FROM reading_sessions ORDER BY date ASC, createdAt ASC")
    suspend fun getAllForBackup(): List<ReadingSessionEntity>

    @Query(
        "SELECT * FROM reading_sessions WHERE profileId = :profileId AND title = :title " +
            "ORDER BY date ASC, createdAt ASC"
    )
    fun observeByTitle(profileId: Long, title: String): Flow<List<ReadingSessionEntity>>

    @Query(
        "SELECT * FROM reading_sessions WHERE profileId = :profileId AND title = :title " +
            "ORDER BY date ASC, createdAt ASC"
    )
    suspend fun getByTitle(profileId: Long, title: String): List<ReadingSessionEntity>

    @Query(
        "SELECT COUNT(*) FROM reading_sessions WHERE profileId = :profileId AND date = :date"
    )
    suspend fun countOnDate(profileId: Long, date: String): Int

    @Query(
        "SELECT COUNT(*) FROM reading_sessions WHERE profileId = :profileId AND date = :date"
    )
    fun observeCountOnDate(profileId: Long, date: String): Flow<Int>

    @Query(
        "SELECT title FROM reading_sessions WHERE profileId = :profileId " +
            "AND title != '' GROUP BY title ORDER BY MAX(createdAt) DESC LIMIT :limit"
    )
    fun observeRecentTitles(profileId: Long, limit: Int): Flow<List<String>>

    @Query(
        "SELECT DISTINCT title FROM reading_sessions WHERE profileId = :profileId " +
            "AND title != '' ORDER BY title ASC"
    )
    suspend fun distinctTitles(profileId: Long): List<String>

    @Query(
        "SELECT COUNT(*) FROM reading_sessions WHERE profileId = :profileId AND parentChecked = 0"
    )
    fun observePendingCount(profileId: Long): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(session: ReadingSessionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(sessions: List<ReadingSessionEntity>): List<Long>

    @Update
    suspend fun update(session: ReadingSessionEntity)

    @Query(
        "UPDATE reading_sessions SET parentChecked = :checked, stickerType = :sticker, " +
            "parentNote = :note, checkedAt = :checkedAt, updatedAt = :updatedAt WHERE id = :id"
    )
    suspend fun updateParentCheck(
        id: Long,
        checked: Boolean,
        sticker: StickerType,
        note: String?,
        checkedAt: Long?,
        updatedAt: Long
    )

    @Query(
        "UPDATE reading_sessions SET selfRating = :rating, updatedAt = :updatedAt WHERE id = :id"
    )
    suspend fun updateSelfRating(id: Long, rating: Int, updatedAt: Long)

    @Delete
    suspend fun delete(session: ReadingSessionEntity)

    @Query("DELETE FROM reading_sessions WHERE profileId = :profileId")
    suspend fun deleteAllForProfile(profileId: Long)

    // ---------------------------------------------------------------- profiles

    @Query("SELECT * FROM child_profiles ORDER BY createdAt ASC")
    fun observeProfiles(): Flow<List<ChildProfileEntity>>

    @Query("SELECT * FROM child_profiles WHERE id = :id")
    fun observeProfile(id: Long): Flow<ChildProfileEntity?>

    @Query("SELECT * FROM child_profiles WHERE id = :id")
    suspend fun getProfile(id: Long): ChildProfileEntity?

    @Query("SELECT * FROM child_profiles ORDER BY createdAt ASC")
    suspend fun getProfiles(): List<ChildProfileEntity>

    @Query("SELECT COUNT(*) FROM child_profiles")
    suspend fun profileCount(): Int

    @Insert
    suspend fun insertProfile(profile: ChildProfileEntity): Long

    @Update
    suspend fun updateProfile(profile: ChildProfileEntity)
}
