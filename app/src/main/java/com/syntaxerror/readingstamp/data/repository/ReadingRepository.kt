package com.syntaxerror.readingstamp.data.repository

import com.syntaxerror.readingstamp.data.local.ChildProfileEntity
import com.syntaxerror.readingstamp.data.local.ReadingDao
import com.syntaxerror.readingstamp.data.local.ReadingSessionEntity
import com.syntaxerror.readingstamp.data.model.ReadingStats
import com.syntaxerror.readingstamp.data.model.ReviewLoop
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.data.model.TitleComparison
import com.syntaxerror.readingstamp.data.model.toDbDate
import com.syntaxerror.readingstamp.data.model.toLocalDateOrNull
import com.syntaxerror.readingstamp.util.FileStore
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.YearMonth

/**
 * 리딩 기록 저장소.
 * - 세션 삭제 시 연결된 오디오/사진 파일을 함께 지운다.
 * - 통계(연속 달성일, 이달 출석)와 제목별 성장 비교를 계산한다.
 */
class ReadingRepository(
    private val dao: ReadingDao,
    private val files: FileStore
) {

    // ---------------------------------------------------------------- observe

    fun observeSessions(profileId: Long): Flow<List<ReadingSessionEntity>> =
        dao.observeAll(profileId)

    fun observeSessionsAscending(profileId: Long): Flow<List<ReadingSessionEntity>> =
        dao.observeAllAscending(profileId)

    fun observeByDate(profileId: Long, date: String): Flow<List<ReadingSessionEntity>> =
        dao.observeByDate(profileId, date)

    fun observeBetween(
        profileId: Long,
        month: YearMonth
    ): Flow<List<ReadingSessionEntity>> {
        val start = month.atDay(1).toDbDate()
        val end = month.atEndOfMonth().toDbDate()
        return dao.observeBetween(profileId, start, end)
    }

    fun observePending(profileId: Long): Flow<List<ReadingSessionEntity>> =
        dao.observePending(profileId)

    fun observePendingCount(profileId: Long): Flow<Int> = dao.observePendingCount(profileId)

    fun observeSession(id: Long): Flow<ReadingSessionEntity?> = dao.observeById(id)

    fun observeRecentTitles(profileId: Long, limit: Int = 8): Flow<List<String>> =
        dao.observeRecentTitles(profileId, limit)

    fun observeProfiles(): Flow<List<ChildProfileEntity>> = dao.observeProfiles()

    fun observeProfile(id: Long): Flow<ChildProfileEntity?> = dao.observeProfile(id)

    // ---------------------------------------------------------------- profile

    /** 앱을 처음 켰을 때 기본 자녀 프로필을 만들어 둔다. */
    suspend fun ensureDefaultProfile(): Long {
        val existing = dao.getProfiles()
        if (existing.isEmpty()) {
            val id = dao.insertProfile(
                ChildProfileEntity(
                    name = "우리 아이",
                    dailyGoalMin = 10,
                    weeklyGoalDays = 5
                )
            )
            return id
        }
        return existing.first().id
    }

    suspend fun getProfile(id: Long): ChildProfileEntity? = dao.getProfile(id)

    suspend fun getProfiles(): List<ChildProfileEntity> = dao.getProfiles()

    suspend fun saveProfile(profile: ChildProfileEntity) {
        if (profile.id == 0L) {
            dao.insertProfile(profile)
        } else {
            dao.updateProfile(profile)
        }
    }

    // ---------------------------------------------------------------- session

    suspend fun saveSession(session: ReadingSessionEntity): Long {
        val now = System.currentTimeMillis()
        return dao.insert(
            session.copy(
                createdAt = if (session.createdAt == 0L) now else session.createdAt,
                updatedAt = now
            )
        )
    }

    suspend fun getSession(id: Long): ReadingSessionEntity? = dao.getById(id)

    suspend fun updateParentReview(
        id: Long,
        checked: Boolean,
        sticker: StickerType,
        note: String?
    ) {
        // 확인 도장을 해제하면 스티커·메모·확인 시각도 함께 내린다(아이 화면에서 같이 사라져야 하므로).
        val now = System.currentTimeMillis()
        val fields = ReviewLoop.reviewFields(checked, sticker, note, now)
        dao.updateParentCheck(
            id = id,
            checked = fields.checked,
            sticker = fields.sticker,
            note = fields.note,
            checkedAt = fields.checkedAt,
            updatedAt = now
        )
    }

    /**
     * 아이가 기존 기록의 녹음을 다시 올린다.
     * 부모 확인은 '대기'로 초기화되고, 이전 오디오 파일은 지운다.
     */
    suspend fun replaceRecording(id: Long, audioName: String, durationSec: Int): Boolean {
        val session = dao.getById(id) ?: return false
        val updated = ReviewLoop.reRecorded(
            session = session,
            audioName = audioName,
            durationSec = durationSec,
            now = System.currentTimeMillis()
        )
        dao.update(updated)
        if (session.audioPath != null && session.audioPath != audioName) {
            runCatching { files.deleteAudio(session.audioPath) }
        }
        return true
    }

    suspend fun updateSelfRating(id: Long, rating: Int) {
        dao.updateSelfRating(id, rating.coerceIn(0, 3), System.currentTimeMillis())
    }

    /**
     * 세션과 연결된 오디오·사진 파일을 지운 뒤 DB 행을 지운다.
     * DB 행은 항상 지우되(목록에 남지 않도록), 파일을 모두 지웠는지의 여부를 돌려준다.
     * 남은 파일은 시작 시 cleanupOrphanFiles()가 다시 정리한다.
     */
    suspend fun deleteSession(id: Long): Boolean {
        val session = dao.getById(id) ?: return true
        val audioRemoved = runCatching { files.deleteAudio(session.audioPath) }.getOrDefault(false)
        val photosRemoved = runCatching { files.deletePhotos(session.photoPaths) }.getOrDefault(false)
        dao.delete(session)
        return audioRemoved && photosRemoved
    }

    /** 저장에 실패한 녹음 파일을 정리할 때 사용한다. 지우지 못하면 false. */
    fun deleteAudioFile(name: String?): Boolean = files.deleteAudio(name)

    suspend fun getSessions(profileId: Long): List<ReadingSessionEntity> = dao.getAll(profileId)

    suspend fun getSessionsByTitle(profileId: Long, title: String): List<ReadingSessionEntity> =
        dao.getByTitle(profileId, title)

    suspend fun countOnDate(profileId: Long, date: String): Int = dao.countOnDate(profileId, date)

    suspend fun distinctTitles(profileId: Long): List<String> = dao.distinctTitles(profileId)

    // ---------------------------------------------------------------- 백업용

    suspend fun getAllForBackup(): List<ReadingSessionEntity> = dao.getAllForBackup()

    suspend fun insertImportedSessions(sessions: List<ReadingSessionEntity>) {
        if (sessions.isNotEmpty()) dao.insertAll(sessions)
    }

    suspend fun insertImportedProfile(profile: ChildProfileEntity): Long =
        dao.insertProfile(profile)

    // ---------------------------------------------------------------- 통계

    fun computeStats(
        sessions: List<ReadingSessionEntity>,
        today: LocalDate = LocalDate.now()
    ): ReadingStats {
        if (sessions.isEmpty()) return ReadingStats()
        val todayText = today.toDbDate()
        val todaySessions = sessions.filter { it.date == todayText }
        val distinctDates = sessions.mapNotNull { it.date.toLocalDateOrNull() }.toSet()
        val monthDays = distinctDates.count {
            it.year == today.year && it.monthValue == today.monthValue
        }
        val monthCount = sessions.count { session ->
            session.date.toLocalDateOrNull()?.let {
                it.year == today.year && it.monthValue == today.monthValue
            } == true
        }
        return ReadingStats(
            todayDone = todaySessions.isNotEmpty(),
            todayCount = todaySessions.size,
            monthDays = monthDays,
            monthCount = monthCount,
            streakDays = computeStreak(distinctDates, today),
            totalSessions = sessions.size,
            pendingCount = sessions.count { !it.parentChecked }
        )
    }

    /** 오늘(또는 어제)부터 거꾸로 이어진 연속 리딩 일수. */
    fun computeStreak(dates: Set<LocalDate>, today: LocalDate): Int {
        if (dates.isEmpty()) return 0
        var cursor = when {
            dates.contains(today) -> today
            dates.contains(today.minusDays(1)) -> today.minusDays(1)
            else -> return 0
        }
        var streak = 0
        while (dates.contains(cursor)) {
            streak++
            cursor = cursor.minusDays(1)
        }
        return streak
    }

    /**
     * 같은 제목의 첫 녹음과 최근 녹음을 묶어 성장 비교 카드를 만든다.
     * 같은 날 여러 번 읽은 경우도 비교 대상에 포함한다.
     */
    fun buildComparisons(
        sessions: List<ReadingSessionEntity>,
        limit: Int = 20
    ): List<TitleComparison> =
        sessions
            .filter { it.title.isNotBlank() }
            .groupBy { it.title.trim() }
            .mapNotNull { (title, group) ->
                if (group.size < 2) return@mapNotNull null
                val sorted = group.sortedWith(
                    compareBy({ it.date }, { it.createdAt })
                )
                TitleComparison(title = title, first = sorted.first(), latest = sorted.last())
            }
            .sortedByDescending { it.latest.createdAt }
            .take(limit)

    /** 삭제되었거나 남은 고아 파일을 정리한다. */
    suspend fun cleanupOrphanFiles(olderThanMs: Long = 24 * 60 * 60 * 1000L) {
        val sessions = dao.getAllForBackup()
        val audioNames = sessions.mapNotNull { it.audioPath }.toSet()
        val photoNames = sessions.flatMap { it.photoPaths }.toSet()
        val threshold = System.currentTimeMillis() - olderThanMs

        files.audioDir.listFiles()?.forEach { file ->
            if (file.name !in audioNames && file.lastModified() < threshold) {
                runCatching { file.delete() }
            }
        }
        files.photoDir.listFiles()?.forEach { file ->
            if (file.name !in photoNames && file.lastModified() < threshold) {
                runCatching { file.delete() }
            }
        }
    }

    fun storageUsageBytes(): Long = files.usageBytes()

    fun audioUsageBytes(): Long = files.audioUsageBytes()

    fun photoUsageBytes(): Long = files.photoUsageBytes()
}
