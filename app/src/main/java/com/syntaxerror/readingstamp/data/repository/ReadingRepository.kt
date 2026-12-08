package com.syntaxerror.readingstamp.data.repository

import androidx.room.withTransaction
import com.syntaxerror.readingstamp.data.local.AppDatabase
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
import com.syntaxerror.readingstamp.data.model.ChildProfile
import com.syntaxerror.readingstamp.data.model.NewSession
import com.syntaxerror.readingstamp.data.model.ReadingSession
import com.syntaxerror.readingstamp.data.model.ReadingStats
import com.syntaxerror.readingstamp.data.model.ReviewLoop
import com.syntaxerror.readingstamp.data.model.SavedAudio
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.data.model.TitleComparison
import com.syntaxerror.readingstamp.data.model.TitleKey
import com.syntaxerror.readingstamp.data.model.toDbDate
import com.syntaxerror.readingstamp.data.model.toLocalDateOrNull
import com.syntaxerror.readingstamp.util.FileStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 가져오기 결과(기록 수): 새로 더한 수, 이미 있어서 건너뛴 수, 그리고 이 기기에서 지운 기록이라 되살리지 않고 건너뛴 수.
 */
data class ImportCounts(
    val added: Int,
    val skipped: Int,
    val deletedSkipped: Int = 0
)

/**
 * 가져오는 녹음 판·사진의 파일을 앱 보관 폴더에 놓는다. [ReadingRepository.importRows]는 실제로 넣을 행의 파일만
 * 묻고, 돌려받은 이름을 그 행에 담는다.
 */
interface MediaPlacer {

    /** 녹음 [name]을 녹음 보관 폴더에 놓고, 놓은 파일 이름을 돌려준다. */
    fun placeAudio(name: String): String

    /** 사진 [name]을 사진 보관 폴더에 놓고, 놓은 파일 이름을 돌려준다. */
    fun placePhoto(name: String): String

    /** 파일이 이미 보관 폴더에 있다. 이름을 그대로 쓴다. */
    object InPlace : MediaPlacer {
        override fun placeAudio(name: String): String = name
        override fun placePhoto(name: String): String = name
    }
}

/** [ReadingRepository.addRecordingVersion] 결과. */
enum class AddVersionResult {
    /** 새 녹음 판을 더했다. */
    ADDED,

    /** 이미 부모가 확인한 기록이라 아무것도 더하지 않았다. */
    ALREADY_REVIEWED,

    /** 없는(또는 지운) 기록이다. */
    NOT_FOUND
}

/** [ReadingRepository.deleteSession] 결과. */
enum class DeleteResult {
    /** 기록과 딸린 행에 지움 표시를 하고 파일을 지웠다. */
    DELETED,

    /** 아이는 확인된 기록을 지울 수 없다. 아무것도 지우지 않았다. */
    NOT_ALLOWED,

    /** 없는(또는 이미 지운) 기록이다. */
    NOT_FOUND
}

/**
 * 리딩 기록 저장소.
 * - 저장은 Room v3 표(아이·책·기록·녹음 판·사진·확인)다. 화면에는 [SessionMapper]로 조립한
 *   도메인 모델([ReadingSession]·[ChildProfile])과 문자열 id만 내보낸다.
 * - 새 행의 id는 `UUID.randomUUID()`다. 옛 기록만 [LegacyConversion]의 이름 기반 id를 쓴다.
 * - 지우기는 행에 deletedAt을 표시하고 파일을 지우는 것이다. 행을 고칠 때마다 rev를 1 올린다.
 * - 확인(Review)은 최신 녹음 판에 묶인다. 확인 전에만 다시 녹음(새 판)과 아이의 삭제가 된다(설계 6.9, [ReviewLoop]).
 * - 통계(연속 달성일, 이달 출석)와 제목별 성장 비교를 계산한다.
 */
class ReadingRepository(
    private val db: AppDatabase,
    private val files: FileStore
) {

    private val dao = db.readingDao()

    // ---------------------------------------------------------------- observe

    /** 아이의 기록. 최신 날짜·최신 작성 순. */
    fun observeSessions(childId: String): Flow<List<ReadingSession>> =
        dao.observeBundles(childId).map { bundles -> bundles.map(SessionMapper::toDomain) }

    /** 확인 대기: 최신 녹음 판에 유효한 확인이 없는 기록. 최신 날짜·최신 작성 순. */
    fun observePending(childId: String): Flow<List<ReadingSession>> =
        observeSessions(childId).map { sessions -> sessions.filter { !it.parentChecked } }

    fun observePendingCount(childId: String): Flow<Int> =
        observePending(childId).map { it.size }

    fun observeSession(id: String): Flow<ReadingSession?> =
        dao.observeBundle(id).map { bundle -> bundle?.let(SessionMapper::toDomain) }

    fun observeRecentTitles(childId: String, limit: Int = 8): Flow<List<String>> =
        dao.observeRecentTitles(childId, limit)

    fun observeChildren(): Flow<List<ChildProfile>> =
        dao.observeChildren().map { rows -> rows.map { it.toDomain() } }

    // ---------------------------------------------------------------- child

    /** 지워지지 않은 첫 아이의 id를 돌려준다. 아이가 하나도 없으면 '우리 아이'를 만든다. */
    suspend fun ensureDefaultChild(): String = db.withTransaction {
        dao.getChildren().firstOrNull()?.id ?: newId().also { id ->
            val now = System.currentTimeMillis()
            dao.insertChild(
                ChildEntity(
                    id = id,
                    name = DEFAULT_CHILD_NAME,
                    dailyGoalMin = DEFAULT_DAILY_GOAL_MIN,
                    weeklyGoalDays = DEFAULT_WEEKLY_GOAL_DAYS,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
    }

    /**
     * 지금 아이의 id. [activeChildId](설정이 가리키는 아이)가 지워지지 않은 아이면 그대로다. 아니면(아직 정하지 않았다. 1.3으로
     * 올리면 1.2의 '지금 아이' 키를 지운다) 지워지지 않은 기록이 가장 최근인 아이를 고른다. 1.2에서 다른 기기의 백업을 불러와
     * 더 먼저 만든 아이가 생겼어도 이 기기에서 읽던 아이를 보이기 위해서다. 기록이 하나도 없으면 먼저 만든 아이, 아이가
     * 없으면 '우리 아이'를 만든다. 지금 아이가 비었을 때 고르는 곳(앱 켜기, 오늘 읽기, 처음 시작의 아이 등록, 백업 불러오기)은
     * 모두 이것을 쓴다.
     */
    suspend fun resolveActiveChild(activeChildId: String?): String = db.withTransaction {
        activeChildId?.takeIf { id -> dao.getChildren().any { it.id == id } }
            ?: dao.childWithLatestSession()
            ?: ensureDefaultChild()
    }

    suspend fun getChildren(): List<ChildProfile> = dao.getChildren().map { it.toDomain() }

    /** 있는 아이의 이름·목표를 고친다. */
    suspend fun saveChild(child: ChildProfile) {
        dao.updateChild(
            id = child.id,
            name = child.name,
            dailyGoalMin = child.dailyGoalMin,
            weeklyGoalDays = child.weeklyGoalDays,
            updatedAt = System.currentTimeMillis()
        )
    }

    // ---------------------------------------------------------------- session

    /**
     * 새 기록을 저장하고 그 id를 돌려준다.
     * 책은 같은 아이의 같은 제목 열쇠([TitleKey])로 찾고, 없으면 만든다. 책·기록·녹음 판 1·사진을 한 트랜잭션으로 넣는다.
     * 사진 행에는 이 기기에 둔 원본의 이름([FileStore.findOriginal])도 적는다. 원본이 없는 사진이면 null이다.
     */
    suspend fun createSession(draft: NewSession): String = db.withTransaction {
        val now = System.currentTimeMillis()
        val normalizedTitle = TitleKey.normalize(draft.title)
        val bookId = dao.findBook(draft.childId, normalizedTitle)?.id ?: newId().also { id ->
            dao.insertBook(
                BookEntity(
                    id = id,
                    childId = draft.childId,
                    title = draft.title,
                    normalizedTitle = normalizedTitle,
                    category = draft.category,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        val sessionId = newId()
        dao.insertSession(
            SessionEntity(
                id = sessionId,
                childId = draft.childId,
                bookId = bookId,
                date = draft.date,
                category = draft.category,
                selfRating = 0,
                extractedText = draft.extractedText,
                createdAt = now,
                updatedAt = now
            )
        )
        dao.insertRecording(recordingRow(sessionId, version = 1, audio = draft.audio, now = now))
        dao.insertPhotos(
            draft.photoNames.mapIndexed { index, name ->
                PhotoEntity(
                    id = newId(),
                    sessionId = sessionId,
                    position = index,
                    fileName = name,
                    originalFileName = files.findOriginal(name)?.name,
                    createdAt = now,
                    updatedAt = now
                )
            }
        )
        sessionId
    }

    /**
     * 부모 확인(도장·스티커·메모)을 저장한다.
     * 최신 녹음 판에 묶인 확인이 있으면 고치고(rev +1), 없으면 새로 만든다. 녹음 판이 없는 기록(소리 없이
     * 옮겨 온 옛 기록)의 확인은 판에 묶이지 않는다(recordingId null).
     * 메모는 앞뒤 공백을 지우고, 비면 남기지 않고, [ReviewLoop.MEMO_MAX]자까지만 남긴다. 없는 기록이면 아무 일도 없다.
     */
    suspend fun saveReview(sessionId: String, sticker: StickerType, note: String?) {
        val now = System.currentTimeMillis()
        val fields = ReviewLoop.reviewFields(checked = true, sticker = sticker, note = note, now = now)
        db.withTransaction {
            val bundle = dao.getBundle(sessionId) ?: return@withTransaction
            val latest = SessionMapper.latestRecording(bundle.recordings)
            val active = SessionMapper.activeReview(bundle.reviews, latest)
            if (active != null) {
                dao.updateReview(
                    active.copy(
                        sticker = fields.sticker,
                        memo = fields.note,
                        reviewedAt = now,
                        updatedAt = now,
                        rev = active.rev + 1
                    )
                )
            } else {
                dao.insertReview(
                    ReviewEntity(
                        id = newId(),
                        sessionId = sessionId,
                        recordingId = latest?.id,
                        sticker = fields.sticker,
                        memo = fields.note,
                        reviewedAt = now,
                        createdAt = now,
                        updatedAt = now
                    )
                )
            }
        }
    }

    /**
     * 부모 확인을 푼다. 최신 녹음 판에 묶인 지워지지 않은 확인에 지움 표시를 하면(rev +1) 기록은 다시 확인 대기가 된다.
     * 같은 판에 확인이 여럿이어도(행 단위로 합친 경우) 하나라도 남으면 확인된 채이므로 모두 푼다.
     * 확인이 없거나 없는 기록이면 아무 일도 없다.
     */
    suspend fun cancelReview(sessionId: String) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val bundle = dao.getBundle(sessionId) ?: return@withTransaction
            val latest = SessionMapper.latestRecording(bundle.recordings)
            SessionMapper.activeReviews(bundle.reviews, latest).forEach { dao.markReviewDeleted(it.id, now) }
        }
    }

    /**
     * 아이가 기존 기록에 다시 녹음한 소리를 새 판으로 더한다. 확인 전에만 된다([ReviewLoop.canRerecord]).
     * 다음 판 번호는 지운 판까지 센 가장 높은 번호 + 1이다. 같은 기록에서 판 번호가 겹치면 안 되기 때문이다.
     * 판이 하나도 없던 기록은 1이다. 옛 판의 행과 파일은 남긴다.
     * 기록이 없으면 [AddVersionResult.NOT_FOUND], 이미 확인됐으면 [AddVersionResult.ALREADY_REVIEWED]이고 아무것도
     * 더하지 않는다. 이때 받은 새 파일은 어느 행도 가리키지 않으므로 지우는 일은 부른 쪽이 한다.
     */
    suspend fun addRecordingVersion(sessionId: String, audio: SavedAudio): AddVersionResult = db.withTransaction {
        val bundle = dao.getBundle(sessionId) ?: return@withTransaction AddVersionResult.NOT_FOUND
        if (!ReviewLoop.canRerecord(SessionMapper.toDomain(bundle))) {
            return@withTransaction AddVersionResult.ALREADY_REVIEWED
        }
        val nextVersion = (dao.maxRecordingVersion(sessionId) ?: 0) + 1
        dao.insertRecording(
            recordingRow(
                sessionId = sessionId,
                version = nextVersion,
                audio = audio.copy(durationSec = audio.durationSec.coerceAtLeast(1)),
                now = System.currentTimeMillis()
            )
        )
        AddVersionResult.ADDED
    }

    suspend fun updateSelfRating(id: String, rating: Int) {
        dao.updateSelfRating(id, rating.coerceIn(0, 3), System.currentTimeMillis())
    }

    /**
     * 기록과 거기 딸린 녹음 판·사진·확인에 지움 표시를 하고, 그 파일(모든 판의 소리, 사진 축소본·원본)을 지운다.
     * 지워지지 않은 다른 기록이 같은 파일을 가리키면 그 파일은 남긴다.
     * 아이([byParent]가 false)는 확인 전의 기록만 지울 수 있다([ReviewLoop.canChildDelete]). 확인된 기록이면 아무것도
     * 지우지 않고 [DeleteResult.NOT_ALLOWED]이다. 없는(또는 이미 지운) 기록이면 [DeleteResult.NOT_FOUND].
     * 행은 이미 지움 표시가 됐으므로 파일을 못 지워도 목록에는 남지 않고, 남은 파일은 시작 시 cleanupOrphanFiles()가
     * 다시 정리한다.
     */
    suspend fun deleteSession(id: String, byParent: Boolean): DeleteResult {
        val deletion = db.withTransaction {
            val bundle = dao.getBundle(id) ?: return@withTransaction Deletion(DeleteResult.NOT_FOUND)
            if (!byParent && !ReviewLoop.canChildDelete(SessionMapper.toDomain(bundle))) {
                return@withTransaction Deletion(DeleteResult.NOT_ALLOWED)
            }
            val now = System.currentTimeMillis()
            dao.markSessionDeleted(id, now)
            dao.markRecordingsDeleted(id, now)
            dao.markPhotosDeleted(id, now)
            dao.markReviewsDeleted(id, now)
            val audioInUse = dao.liveAudioFileNames().toSet()
            val photosInUse = dao.livePhotoFileNames().toSet()
            val originalsInUse = dao.liveOriginalFileNames().toSet()
            Deletion(
                DeleteResult.DELETED,
                FilesToDelete(
                    audio = bundle.recordings.map { it.fileName }.distinct().filterNot { it in audioInUse },
                    photos = bundle.photos.map { it.fileName }.distinct().filterNot { it in photosInUse },
                    originals = bundle.photos.mapNotNull { it.originalFileName }.distinct().filterNot { it in originalsInUse }
                )
            )
        }
        // 트랜잭션이 실패하면 파일은 그대로여야 하므로 파일은 트랜잭션이 끝난 뒤에 지운다.
        deletion.files?.let { toDelete ->
            toDelete.audio.forEach { name -> runCatching { files.deleteAudio(name) } }
            runCatching { files.deletePhotos(toDelete.photos) }
            toDelete.originals.forEach { name -> runCatching { files.deleteOriginalFile(name) } }
        }
        return deletion.result
    }

    // ---------------------------------------------------------------- 백업용

    /**
     * 백업으로 내보낼, 지워지지 않은 모든 행. 아이는 만든 순, 기록은 오래된 날짜·작성 순이다.
     * 녹음 판·사진·확인은 지워지지 않은 기록에 딸린 것만 담는다.
     */
    suspend fun exportRows(): RowSet = db.withTransaction {
        RowSet(
            children = dao.getChildren(),
            books = dao.getLiveBooks(),
            sessions = dao.getLiveSessions(),
            recordings = dao.getLiveRecordings(),
            photos = dao.getLivePhotos(),
            reviews = dao.getLiveReviews()
        )
    }

    /**
     * 옛 형식(1.2의 표 모양)의 아이와 기록을 첫 아이(없으면 '우리 아이'를 만든다)에게 더한다. 규칙은 [importRows]다.
     * 마이그레이션과 같은 변환([LegacyConversion])을 거치므로 같은 옛 기록은 언제나 같은 id가 되고,
     * 두 번 가져와도 한 번만 들어간다. 파일은 이미 보관 폴더에 있다고 보고 이름을 그대로 쓴다.
     */
    suspend fun importLegacy(
        profiles: List<LegacyProfile>,
        sessions: List<LegacySession>
    ): ImportCounts = db.withTransaction {
        importRows(LegacyConversion.convert(profiles, sessions), intoChildId = ensureDefaultChild())
    }

    /**
     * 백업의 행을 지금 아이([intoChildId]) 하나에게 합쳐 한 트랜잭션으로 더한다.
     * - 가져온 기록은 모두 지금 아이의 것이 된다. 가져온 아이 행은 넣지 않는다.
     * - 가져온 책은 지금 아이에게 같은 열쇠(normalizedTitle)의 책이 있으면 그 책이 된다. 이번에 가져온 책끼리도 열쇠가
     *   같으면 하나로 합치고, 새 책은 그 책을 쓰는 기록이 들어갈 때만 넣는다. 책 id가 다른 책에 이미 쓰였으면 새 id를 준다.
     * - id가 이미 있는 행은 건너뛴다(지움 표시된 행도 있는 것으로 본다). 녹음 판은 같은 (기록, 판 번호)가 있어도 건너뛴다.
     *   건너뛴 기록은 이미 있던 것([ImportCounts.skipped])과 이 기기에서 지운 것([ImportCounts.deletedSkipped])을 따로 센다.
     *   지운 기록은 되살리지 않는다.
     * - 녹음 판·사진·확인은 지워지지 않은 기록(이번에 더한 것이나 이미 있던 것)에만 붙인다. 지운 기록에는 붙이지 않는다.
     * - 녹음·사진 파일은 실제로 넣을 행의 것만 [media]가 보관 폴더에 놓는다. 행에는 놓은 이름이 들어간다.
     * - 지금 아이에게 기록이 하나도 없었고 가져온 아이가 하나면, 그 아이의 이름과 목표를 지금 아이에 넣는다.
     * 세는 것은 기록뿐이다. 트랜잭션이 실패하면 DB는 그대로이고, 이미 놓은 파일을 지우는 일은 [media]를 준 쪽이 한다.
     */
    suspend fun importRows(
        rows: RowSet,
        intoChildId: String,
        media: MediaPlacer = MediaPlacer.InPlace
    ): ImportCounts = db.withTransaction {
        val child = requireNotNull(dao.getChildren().firstOrNull { it.id == intoChildId }) {
            "가져온 기록을 붙일 아이가 없다: $intoChildId"
        }
        val hadNoSessions = dao.countLiveSessions(intoChildId) == 0

        // 책: 가져온 책 id → 쓸 책 id. 새로 넣을 책은 열쇠마다 하나이고, 만든 때가 가장 이른 것이다.
        val bookIds = HashMap<String, String>()
        val newBooks = LinkedHashMap<String, BookEntity>()
        for (book in rows.books.sortedWith(compareBy({ it.createdAt }, { it.id }))) {
            bookIds[book.id] = dao.findBook(intoChildId, book.normalizedTitle)?.id
                ?: newBooks.getOrPut(book.normalizedTitle) {
                    book.copy(id = if (dao.bookExists(book.id)) newId() else book.id, childId = intoChildId)
                }.id
        }

        val sessions = rows.sessions.map { it.copy(childId = intoChildId, bookId = bookIds[it.bookId] ?: it.bookId) }
        val results = dao.insertSessionsIfAbsent(sessions)
        val added = sessions.filterIndexed { index, _ -> results[index] != SKIPPED_ROW }
        val deletedSkipped = sessions.filterIndexed { index, _ -> results[index] == SKIPPED_ROW }
            .count { dao.isDeletedSession(it.id) }
        val usedBookIds = added.mapTo(HashSet()) { it.bookId }
        dao.insertBooksIfAbsent(newBooks.values.filter { it.id in usedBookIds })

        val liveSessions = HashMap<String, Boolean>()
        suspend fun isLive(sessionId: String): Boolean =
            liveSessions.getOrPut(sessionId) { dao.isLiveSession(sessionId) }
        for (recording in rows.recordings) {
            if (!isLive(recording.sessionId)) continue
            if (dao.recordingTaken(recording.id, recording.sessionId, recording.version)) continue
            dao.insertRecording(recording.copy(fileName = media.placeAudio(recording.fileName)))
        }
        for (photo in rows.photos) {
            if (!isLive(photo.sessionId) || dao.photoExists(photo.id)) continue
            dao.insertPhotos(listOf(photo.copy(fileName = media.placePhoto(photo.fileName))))
        }
        dao.insertReviewsIfAbsent(rows.reviews.filter { isLive(it.sessionId) })

        val imported = rows.children.singleOrNull()
        if (hadNoSessions && imported != null && !child.hasSameProfile(imported)) {
            dao.updateChild(
                id = intoChildId,
                name = imported.name,
                dailyGoalMin = imported.dailyGoalMin,
                weeklyGoalDays = imported.weeklyGoalDays,
                updatedAt = System.currentTimeMillis()
            )
        }
        ImportCounts(
            added = added.size,
            skipped = sessions.size - added.size - deletedSkipped,
            deletedSkipped = deletedSkipped
        )
    }

    // ---------------------------------------------------------------- 통계

    fun computeStats(
        sessions: List<ReadingSession>,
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
        sessions: List<ReadingSession>,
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

    /** 지워지지 않은 녹음 판이 가리키는 녹음 파일 이름 전부. */
    suspend fun liveAudioFileNames(): Set<String> = dao.liveAudioFileNames().toSet()

    /**
     * 어느 행도 가리키지 않는 고아 파일을 정리한다. 녹음 보관 폴더, 사진(축소본) 보관 폴더, 원본 사진 폴더만 본다.
     * - 지워지지 않은 모든 녹음 판의 파일과 사진의 축소본·원본 파일은 남긴다.
     * - 저장하기 전의 녹음 묶음(`files/takes`)은 건드리지 않고, 그 초안이 쓰는 사진([takePhotoNames])과 그 원본(이름의 바탕이
     *   같은 파일), 저장하려고 녹음 보관 폴더에 둔 녹음([takeAudioNames], 기록 행을 만들기 전)도 남긴다.
     * - 그 이름이 null이면(읽을 수 없는 녹음 묶음이 있어 무엇을 쓰는지 다 모르면) 그 폴더의 파일은 하나도 지우지 않는다.
     *   [takePhotoNames]가 null이면 축소본과 원본을 모두 지우지 않는다.
     */
    suspend fun cleanupOrphanFiles(
        takePhotoNames: Set<String>?,
        takeAudioNames: Set<String>?,
        olderThanMs: Long = 24 * 60 * 60 * 1000L
    ) {
        val threshold = System.currentTimeMillis() - olderThanMs
        if (takeAudioNames != null) {
            val audioNames = dao.liveAudioFileNames().toSet() + takeAudioNames
            files.audioDir.listFiles()?.forEach { file ->
                if (file.name !in audioNames && file.lastModified() < threshold) {
                    runCatching { file.delete() }
                }
            }
        }
        if (takePhotoNames != null) {
            val photoNames = dao.livePhotoFileNames().toSet() + takePhotoNames
            files.photoDir.listFiles()?.forEach { file ->
                if (file.name !in photoNames && file.lastModified() < threshold) {
                    runCatching { file.delete() }
                }
            }
            val originalNames = dao.liveOriginalFileNames().toSet()
            val draftBases = takePhotoNames.mapTo(HashSet(), FileStore::photoBaseName)
            files.originalPhotoDir.listFiles()?.forEach { file ->
                val inUse = file.name in originalNames || FileStore.photoBaseName(file.name) in draftBases
                if (!inUse && file.lastModified() < threshold) {
                    runCatching { file.delete() }
                }
            }
        }
    }

    /**
     * 만든 지 [keepDays]일이 지난 사진의 원본을 지운다(한 기기 모드, 설계 6.7). 그 사진 행의 원본 이름을 비우고(rev +1)
     * 원본 파일을 지운다. 축소본은 남는다. 지운 원본 파일 수를 돌려준다(이미 없던 파일도 지운 것으로 센다).
     * 아직 [keepDays]일이 안 된 지워지지 않은 다른 사진 행이 같은 원본을 가리키면 그 파일은 남긴다.
     * 행은 한 트랜잭션으로 고치고 파일은 그 뒤에 지운다. 못 지운 파일은 이제 어느 행도 가리키지 않으므로 고아 파일 정리가 지운다.
     */
    suspend fun deleteOldOriginals(nowMs: Long = System.currentTimeMillis(), keepDays: Int = 90): Int {
        val cutoff = nowMs - TimeUnit.DAYS.toMillis(keepDays.toLong())
        val expiredNames = db.withTransaction {
            val (expired, kept) = dao.getLivePhotosWithOriginal().partition { it.createdAt < cutoff }
            if (expired.isEmpty()) return@withTransaction emptyList()
            dao.clearOriginalsCreatedBefore(cutoff, nowMs)
            val keptNames = kept.mapNotNullTo(HashSet()) { it.originalFileName }
            expired.mapNotNull { it.originalFileName }.distinct().filterNot { it in keptNames }
        }
        return expiredNames.count { name -> runCatching { files.deleteOriginalFile(name) }.getOrDefault(false) }
    }

    /**
     * 초안(아직 저장하지 않은 오늘 읽기)에서 뺀 사진 [photoName]의 축소본과 원본을 지운다.
     * 지워지지 않은 기록이 같은 파일을 가리키면(저장한 뒤 되살아난 초안에서 뺀 경우) 그 파일은 남긴다.
     */
    suspend fun deleteDraftPhoto(photoName: String) {
        if (photoName !in dao.livePhotoFileNames()) files.deletePhoto(photoName)
        val original = files.findOriginal(photoName) ?: return
        if (original.name !in dao.liveOriginalFileNames()) files.deleteOriginalFile(original.name)
    }

    fun audioUsageBytes(): Long = files.audioUsageBytes()

    fun photoUsageBytes(): Long = files.photoUsageBytes()

    // ---------------------------------------------------------------- 내부

    /** 지움 표시를 한 기록에서 지울 파일 이름. [photos]는 축소본, [originals]는 원본 폴더의 파일이다. */
    private class FilesToDelete(val audio: List<String>, val photos: List<String>, val originals: List<String>)

    /** [deleteSession]의 트랜잭션 결과. 지움 표시를 했을 때만 지울 [files]가 있다. */
    private class Deletion(val result: DeleteResult, val files: FilesToDelete? = null)

    private fun newId(): String = UUID.randomUUID().toString()

    private fun recordingRow(sessionId: String, version: Int, audio: SavedAudio, now: Long) = RecordingEntity(
        id = newId(),
        sessionId = sessionId,
        version = version,
        fileName = audio.fileName,
        durationMs = audio.durationSec * 1000L,
        sizeBytes = audio.sizeBytes,
        sha256 = audio.sha256,
        createdAt = now,
        updatedAt = now
    )

    private companion object {
        const val DEFAULT_CHILD_NAME = "우리 아이"
        const val DEFAULT_DAILY_GOAL_MIN = 10
        const val DEFAULT_WEEKLY_GOAL_DAYS = 5

        /** `OnConflictStrategy.IGNORE` 삽입이 이미 있는 id라서 건너뛴 행에 돌려주는 값. */
        const val SKIPPED_ROW = -1L
    }
}

private fun ChildEntity.toDomain(): ChildProfile = ChildProfile(
    id = id,
    name = name,
    dailyGoalMin = dailyGoalMin,
    weeklyGoalDays = weeklyGoalDays,
    createdAt = createdAt
)

/** 이름과 목표가 같은지. */
private fun ChildEntity.hasSameProfile(other: ChildEntity): Boolean =
    name == other.name && dailyGoalMin == other.dailyGoalMin && weeklyGoalDays == other.weeklyGoalDays
