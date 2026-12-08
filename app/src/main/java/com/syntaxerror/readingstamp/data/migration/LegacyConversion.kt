package com.syntaxerror.readingstamp.data.migration

import com.syntaxerror.readingstamp.data.local.BookEntity
import com.syntaxerror.readingstamp.data.local.ChildEntity
import com.syntaxerror.readingstamp.data.local.PhotoEntity
import com.syntaxerror.readingstamp.data.local.RecordingEntity
import com.syntaxerror.readingstamp.data.local.ReviewEntity
import com.syntaxerror.readingstamp.data.local.SessionEntity
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.data.model.TitleKey
import java.util.UUID

/** 옛(v2) `child_profiles` 한 줄. */
data class LegacyProfile(
    val id: Long,
    val name: String,
    val dailyGoalMin: Int,
    val weeklyGoalDays: Int,
    val createdAt: Long
)

/**
 * 옛(v2) `reading_sessions` 한 줄. 소리·사진·확인이 한 줄에 다 들어 있던 모양 그대로 받는다.
 * 파일은 이름만 담고, [category]·[stickerType]은 enum 이름이다.
 */
data class LegacySession(
    val id: Long,
    val profileId: Long,
    /** YYYY-MM-DD */
    val date: String,
    /** ReadingCategory 이름 */
    val category: String,
    val title: String,
    val audioPath: String?,
    val durationSec: Int,
    val photoPaths: List<String>,
    val extractedText: String?,
    val parentChecked: Boolean,
    /** StickerType 이름 */
    val stickerType: String,
    val parentNote: String?,
    val checkedAt: Long?,
    val selfRating: Int,
    val createdAt: Long,
    val updatedAt: Long
)

/** 변환 결과: 새 표 여섯 개에 넣을 행 모음. */
data class RowSet(
    val children: List<ChildEntity>,
    val books: List<BookEntity>,
    val sessions: List<SessionEntity>,
    val recordings: List<RecordingEntity>,
    val photos: List<PhotoEntity>,
    val reviews: List<ReviewEntity>
)

/**
 * 옛 기록에 붙이는 이름 기반 UUID. **아래 키 문자열은 바꾸지 않는다.**
 * 마이그레이션과 옛(v1.2) ZIP 가져오기가 같은 기록에서 같은 id를 내야 두 번 들어와도 기록이 늘지 않는다.
 *
 * 키가 겹치는 아이(같은 만든 때)와 기록(같은 때·날짜·제목)은 [LegacyConversion]이 정한 순서로
 * 1, 2, 3… 번(`occurrence`)을 받는다. 1번은 겹치지 않을 때와 같은 키이고, 2번부터 키 끝에 `|#순번`이 붙는다.
 */
object LegacyIds {

    fun child(createdAt: Long, occurrence: Int = 1): String =
        of("child", "$createdAt${occurrenceSuffix(occurrence)}")

    fun session(createdAt: Long, date: String, title: String, occurrence: Int = 1): String =
        of("session", "$createdAt|$date|$title${occurrenceSuffix(occurrence)}")

    fun recording(sessionId: String): String = of("recording", "$sessionId|1")

    fun review(sessionId: String): String = of("review", sessionId)

    fun photo(sessionId: String, index: Int): String = of("photo", "$sessionId|$index")

    fun book(childId: String, normalizedTitle: String): String =
        of("book", "$childId|$normalizedTitle")

    /** 1번은 덧붙일 것이 없어 옛 키 그대로이고, 2번부터 `|#순번`을 붙인다. */
    private fun occurrenceSuffix(occurrence: Int): String {
        require(occurrence >= 1) { "순번은 1부터다: $occurrence" }
        return if (occurrence == 1) "" else "|#$occurrence"
    }

    private fun of(kind: String, key: String): String =
        UUID.nameUUIDFromBytes("ttobak-legacy:$kind:$key".toByteArray(Charsets.UTF_8)).toString()
}

/**
 * v2 모양의 옛 아이·기록을 v3 행으로 바꾼다. 마이그레이션(2→3)과 옛 ZIP 가져오기가 같은 규칙을 쓴다.
 *
 * 기록을 한 줄도 버리지 않는다. 난수를 쓰지 않으므로 같은 입력은 입력 순서와 상관없이 언제나 같은 id를 만든다.
 * 같은 때·날짜·제목의 기록이 둘 이상이면(같은 ZIP을 두 번 불러와 생긴 사본) 확인된 것, 나중에 고친 것,
 * 녹음 이름(없는 것은 맨 끝), 사진 이름, 작은 id 순으로 1, 2, 3… 번을 받고 번호가 id 키에 들어간다.
 * 만든 때가 같은 아이도 만든 때, 이름, 옛 id 순으로 번호를 받는다.
 */
object LegacyConversion {

    private const val DEFAULT_CHILD_NAME = "우리 아이"
    private const val DEFAULT_DAILY_GOAL_MIN = 10
    private const val DEFAULT_WEEKLY_GOAL_DAYS = 5

    /**
     * 아이는 만든 때(같으면 이름, 그것도 같으면 옛 id) 순서로, 기록과 거기서 나온 행은 위 번호 받는 순서로 돌려준다.
     * 아이가 하나도 없으면 '우리 아이'를 만들고, 주인 없는 기록은 가장 먼저 만든 아이에게 붙인다.
     */
    fun convert(profiles: List<LegacyProfile>, sessions: List<LegacySession>): RowSet {
        // 아이: 만든 때, 이름, 옛 id 순서로 처리한다. 만든 때가 같은 아이는 이 순서대로 1, 2, 3… 번을 받는다.
        val childCounts = HashMap<Long, Int>()
        val children = ArrayList<ChildEntity>()
        val childIdByProfileId = HashMap<Long, String>()
        for (profile in profiles.sortedWith(compareBy({ it.createdAt }, { it.name }, { it.id }))) {
            val id = LegacyIds.child(profile.createdAt, childCounts.countOccurrence(profile.createdAt))
            children += ChildEntity(
                id = id,
                name = profile.name,
                dailyGoalMin = profile.dailyGoalMin,
                weeklyGoalDays = profile.weeklyGoalDays,
                createdAt = profile.createdAt,
                updatedAt = profile.createdAt
            )
            childIdByProfileId[profile.id] = id
        }
        if (sessions.isEmpty()) {
            return RowSet(children, emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        }
        if (children.isEmpty()) {
            // 아이가 하나도 없으면 가장 이른 기록 때에 '우리 아이'를 만들어 모든 기록을 붙인다.
            val firstAt = sessions.minOf { it.createdAt }
            children += ChildEntity(
                id = LegacyIds.child(firstAt),
                name = DEFAULT_CHILD_NAME,
                dailyGoalMin = DEFAULT_DAILY_GOAL_MIN,
                weeklyGoalDays = DEFAULT_WEEKLY_GOAL_DAYS,
                createdAt = firstAt,
                updatedAt = firstAt
            )
        }
        // 주인 없는 기록이 갈 곳: 가장 먼저 만든 아이.
        val firstChildId = children.first().id

        val sessionCounts = HashMap<Triple<Long, String, String>, Int>()
        val books = LinkedHashMap<Pair<String, String>, BookEntity>()
        val sessionRows = ArrayList<SessionEntity>()
        val recordings = ArrayList<RecordingEntity>()
        val photos = ArrayList<PhotoEntity>()
        val reviews = ArrayList<ReviewEntity>()

        // 같은 때·날짜·제목의 기록은 이 순서대로 1, 2, 3… 번을 받는다. 번호가 곧 id 키의 일부다.
        val ordered = sessions.sortedWith(
            compareByDescending<LegacySession> { it.parentChecked }
                .thenByDescending { it.updatedAt }
                .thenBy(nullsLast<String>()) { it.audioPath }
                .thenBy { it.photoPaths.joinToString("|") }
                .thenBy { it.id }
        )
        for (legacy in ordered) {
            val occurrence = sessionCounts.countOccurrence(Triple(legacy.createdAt, legacy.date, legacy.title))
            val sessionId = LegacyIds.session(legacy.createdAt, legacy.date, legacy.title, occurrence)
            val childId = childIdByProfileId[legacy.profileId] ?: firstChildId
            val category = categoryOf(legacy.category)

            // 책: (아이, 정리한 제목)마다 하나. 제목·종류는 만든 때가 가장 이른 기록 것이다.
            val normalizedTitle = TitleKey.normalize(legacy.title)
            val bookId = LegacyIds.book(childId, normalizedTitle)
            val bookKey = childId to normalizedTitle
            val book = books[bookKey]
            if (book == null || legacy.createdAt < book.createdAt) {
                books[bookKey] = BookEntity(
                    id = bookId,
                    childId = childId,
                    title = legacy.title,
                    normalizedTitle = normalizedTitle,
                    category = category,
                    createdAt = legacy.createdAt,
                    updatedAt = legacy.createdAt
                )
            }

            sessionRows += SessionEntity(
                id = sessionId,
                childId = childId,
                bookId = bookId,
                date = legacy.date,
                category = category,
                selfRating = legacy.selfRating.coerceIn(0, 3),
                extractedText = legacy.extractedText,
                createdAt = legacy.createdAt,
                updatedAt = legacy.updatedAt
            )

            // 녹음 파일이 없는 기록도 기록은 남기고 녹음 판만 만들지 않는다.
            val recording = legacy.audioPath?.takeIf { it.isNotBlank() }?.let { fileName ->
                RecordingEntity(
                    id = LegacyIds.recording(sessionId),
                    sessionId = sessionId,
                    version = 1,
                    fileName = fileName,
                    durationMs = legacy.durationSec * 1000L,
                    sizeBytes = null,
                    sha256 = null,
                    createdAt = legacy.createdAt,
                    updatedAt = legacy.updatedAt
                )
            }
            if (recording != null) recordings += recording

            legacy.photoPaths.forEachIndexed { index, fileName ->
                photos += PhotoEntity(
                    id = LegacyIds.photo(sessionId, index),
                    sessionId = sessionId,
                    position = index,
                    fileName = fileName,
                    originalFileName = null,
                    createdAt = legacy.createdAt,
                    updatedAt = legacy.updatedAt
                )
            }

            // 확인은 parentChecked일 때만. 확인 시각이 없던 옛 확인은 고친 시각으로 대신한다.
            if (legacy.parentChecked) {
                reviews += ReviewEntity(
                    id = LegacyIds.review(sessionId),
                    sessionId = sessionId,
                    recordingId = recording?.id,
                    sticker = stickerOf(legacy.stickerType),
                    memo = legacy.parentNote,
                    reviewedAt = legacy.checkedAt ?: legacy.updatedAt,
                    createdAt = legacy.createdAt,
                    updatedAt = legacy.updatedAt
                )
            }
        }

        return RowSet(children, books.values.toList(), sessionRows, recordings, photos, reviews)
    }

    /** [key]가 지금까지 몇 번 나왔는지 세어, 이번이 몇 번째인지(1부터) 돌려준다. */
    private fun <K> MutableMap<K, Int>.countOccurrence(key: K): Int {
        val count = (this[key] ?: 0) + 1
        this[key] = count
        return count
    }

    private fun categoryOf(name: String): ReadingCategory =
        runCatching { ReadingCategory.valueOf(name) }.getOrDefault(ReadingCategory.ETC)

    private fun stickerOf(name: String): StickerType =
        runCatching { StickerType.valueOf(name) }.getOrDefault(StickerType.NONE)
}
