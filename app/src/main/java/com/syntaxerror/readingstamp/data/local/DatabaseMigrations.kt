package com.syntaxerror.readingstamp.data.local

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.syntaxerror.readingstamp.data.migration.LegacyConversion
import com.syntaxerror.readingstamp.data.migration.LegacyProfile
import com.syntaxerror.readingstamp.data.migration.LegacySession
import com.syntaxerror.readingstamp.data.migration.RowSet

/**
 * Room 스키마 마이그레이션. 기존 기록(녹음·사진·확인 상태)은 그대로 보존하고, 파괴적 마이그레이션은 쓰지 않는다.
 *
 * - v1(1.0/1.1) → v2(1.2, 역할 분리): 확인 시각·동기화 대비 컬럼만 추가한다.
 * - v2(1.2) → v3(1.3): 옛 두 표(child_profiles, reading_sessions)를 새 표 여섯 개(아이·책·기록·녹음 판·사진·확인)로
 *   옮긴다. 옮기는 규칙은 [LegacyConversion]이고 기록을 한 줄도 버리지 않는다. Room이 마이그레이션을 한 트랜잭션
 *   안에서 돌리므로, 중간에 실패하면 아무것도 바뀌지 않고 v2 그대로 남는다.
 */
object DatabaseMigrations {

    const val VERSION_V1 = 1
    const val VERSION_V2 = 2
    const val VERSION_V3 = 3

    const val ADD_CHECKED_AT =
        "ALTER TABLE reading_sessions ADD COLUMN checkedAt INTEGER"
    const val ADD_REMOTE_ID =
        "ALTER TABLE reading_sessions ADD COLUMN remoteId TEXT"
    const val ADD_SYNC_STATE =
        "ALTER TABLE reading_sessions ADD COLUMN syncState TEXT NOT NULL DEFAULT 'NONE'"

    /** v1 → v2에서 실행하는 SQL 목록(테스트에서 컬럼 누락을 검사한다). */
    val SQL_V1_TO_V2: List<String> = listOf(ADD_CHECKED_AT, ADD_REMOTE_ID, ADD_SYNC_STATE)

    val MIGRATION_1_2: Migration = object : Migration(VERSION_V1, VERSION_V2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            SQL_V1_TO_V2.forEach(db::execSQL)
        }
    }

    /**
     * v3 표와 색인을 만드는 SQL. 내보낸 스키마 3.json의 createSql을 표 이름만 채워 그대로 옮겼다.
     * 엔티티가 바뀌어 여기와 어긋나면 Room의 스키마 검사가 마이그레이션을 거부한다(Migration2To3Test).
     */
    val V3_CREATE_SQL: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `children` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
            "`dailyGoalMin` INTEGER NOT NULL, `weeklyGoalDays` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, " +
            "`updatedAt` INTEGER NOT NULL, `rev` INTEGER NOT NULL, `deletedAt` INTEGER, PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `books` (`id` TEXT NOT NULL, `childId` TEXT NOT NULL, `title` TEXT NOT NULL, " +
            "`normalizedTitle` TEXT NOT NULL, `category` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
            "`updatedAt` INTEGER NOT NULL, `rev` INTEGER NOT NULL, `deletedAt` INTEGER, PRIMARY KEY(`id`))",
        "CREATE INDEX IF NOT EXISTS `index_books_childId_normalizedTitle` ON `books` (`childId`, `normalizedTitle`)",
        "CREATE TABLE IF NOT EXISTS `sessions` (`id` TEXT NOT NULL, `childId` TEXT NOT NULL, `bookId` TEXT NOT NULL, " +
            "`date` TEXT NOT NULL, `category` TEXT NOT NULL, `selfRating` INTEGER NOT NULL, `extractedText` TEXT, " +
            "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `rev` INTEGER NOT NULL, `deletedAt` INTEGER, " +
            "PRIMARY KEY(`id`))",
        "CREATE INDEX IF NOT EXISTS `index_sessions_childId_date` ON `sessions` (`childId`, `date`)",
        "CREATE INDEX IF NOT EXISTS `index_sessions_bookId` ON `sessions` (`bookId`)",
        "CREATE TABLE IF NOT EXISTS `recordings` (`id` TEXT NOT NULL, `sessionId` TEXT NOT NULL, " +
            "`version` INTEGER NOT NULL, `fileName` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `sizeBytes` INTEGER, " +
            "`sha256` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `rev` INTEGER NOT NULL, " +
            "`deletedAt` INTEGER, PRIMARY KEY(`id`))",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_recordings_sessionId_version` ON `recordings` (`sessionId`, `version`)",
        "CREATE TABLE IF NOT EXISTS `photos` (`id` TEXT NOT NULL, `sessionId` TEXT NOT NULL, `position` INTEGER NOT NULL, " +
            "`fileName` TEXT NOT NULL, `originalFileName` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
            "`rev` INTEGER NOT NULL, `deletedAt` INTEGER, PRIMARY KEY(`id`))",
        "CREATE INDEX IF NOT EXISTS `index_photos_sessionId` ON `photos` (`sessionId`)",
        "CREATE TABLE IF NOT EXISTS `reviews` (`id` TEXT NOT NULL, `sessionId` TEXT NOT NULL, `recordingId` TEXT, " +
            "`sticker` TEXT NOT NULL, `memo` TEXT, `reviewedAt` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, " +
            "`updatedAt` INTEGER NOT NULL, `rev` INTEGER NOT NULL, `deletedAt` INTEGER, PRIMARY KEY(`id`))",
        "CREATE INDEX IF NOT EXISTS `index_reviews_sessionId` ON `reviews` (`sessionId`)"
    )

    val MIGRATION_2_3: Migration = object : Migration(VERSION_V2, VERSION_V3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 1) 옛 두 표를 그대로 읽는다.
            val converters = Converters()
            val profiles = db.query("SELECT * FROM child_profiles").use { cursor ->
                cursor.readAll { it.toLegacyProfile() }
            }
            val sessions = db.query("SELECT * FROM reading_sessions").use { cursor ->
                cursor.readAll { it.toLegacySession(converters) }
            }
            // 2) 옛 ZIP 가져오기와 같은 규칙으로 바꾼다. 행 id는 이 변환이 정한 것을 그대로 쓴다.
            val rows = LegacyConversion.convert(profiles, sessions)
            // 3) 새 표를 만들고 행을 넣는다. 한 줄이라도 못 넣으면 예외로 멈춰 v2를 그대로 남긴다.
            V3_CREATE_SQL.forEach(db::execSQL)
            insertRows(db, rows)
            // 4) 옛 표를 지운다.
            db.execSQL("DROP TABLE reading_sessions")
            db.execSQL("DROP TABLE child_profiles")
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3)

    // ---------------------------------------------------------------- 2→3: 옛 행 읽기

    private fun <T> Cursor.readAll(read: (Cursor) -> T): List<T> {
        val rows = ArrayList<T>()
        while (moveToNext()) rows += read(this)
        return rows
    }

    private fun Cursor.toLegacyProfile() = LegacyProfile(
        id = long("id"),
        name = string("name"),
        dailyGoalMin = int("dailyGoalMin"),
        weeklyGoalDays = int("weeklyGoalDays"),
        createdAt = long("createdAt")
    )

    /** 사진 이름 목록은 1.2의 Room과 같은 JSON 풀이([Converters.toStringList])를 쓴다. 깨진 값은 빈 목록이다. */
    private fun Cursor.toLegacySession(converters: Converters) = LegacySession(
        id = long("id"),
        profileId = long("profileId"),
        date = string("date"),
        category = string("category"),
        title = string("title"),
        audioPath = stringOrNull("audioPath"),
        durationSec = int("durationSec"),
        photoPaths = converters.toStringList(stringOrNull("photoPaths")),
        extractedText = stringOrNull("extractedText"),
        parentChecked = int("parentChecked") != 0,
        stickerType = string("stickerType"),
        parentNote = stringOrNull("parentNote"),
        checkedAt = longOrNull("checkedAt"),
        selfRating = int("selfRating"),
        createdAt = long("createdAt"),
        updatedAt = long("updatedAt")
    )

    private fun Cursor.string(column: String): String = getString(getColumnIndexOrThrow(column))

    private fun Cursor.stringOrNull(column: String): String? =
        getColumnIndexOrThrow(column).let { index -> if (isNull(index)) null else getString(index) }

    private fun Cursor.int(column: String): Int = getInt(getColumnIndexOrThrow(column))

    private fun Cursor.long(column: String): Long = getLong(getColumnIndexOrThrow(column))

    private fun Cursor.longOrNull(column: String): Long? =
        getColumnIndexOrThrow(column).let { index -> if (isNull(index)) null else getLong(index) }

    // ---------------------------------------------------------------- 2→3: 새 행 넣기
    // 열 이름과 값 모양은 Room이 엔티티를 저장하는 모양과 같다(enum은 이름, 없는 값은 NULL).

    private fun insertRows(db: SupportSQLiteDatabase, rows: RowSet) {
        rows.children.forEach { db.insertRow("children", it.toValues()) }
        rows.books.forEach { db.insertRow("books", it.toValues()) }
        rows.sessions.forEach { db.insertRow("sessions", it.toValues()) }
        rows.recordings.forEach { db.insertRow("recordings", it.toValues()) }
        rows.photos.forEach { db.insertRow("photos", it.toValues()) }
        rows.reviews.forEach { db.insertRow("reviews", it.toValues()) }
    }

    private fun SupportSQLiteDatabase.insertRow(table: String, values: ContentValues) {
        val rowId = insert(table, SQLiteDatabase.CONFLICT_ABORT, values)
        check(rowId != -1L) { "$table 행을 넣지 못했다: ${values.getAsString("id")}" }
    }

    private fun ChildEntity.toValues() = ContentValues().apply {
        put("id", id)
        put("name", name)
        put("dailyGoalMin", dailyGoalMin)
        put("weeklyGoalDays", weeklyGoalDays)
        put("createdAt", createdAt)
        put("updatedAt", updatedAt)
        put("rev", rev)
        put("deletedAt", deletedAt)
    }

    private fun BookEntity.toValues() = ContentValues().apply {
        put("id", id)
        put("childId", childId)
        put("title", title)
        put("normalizedTitle", normalizedTitle)
        put("category", category.name)
        put("createdAt", createdAt)
        put("updatedAt", updatedAt)
        put("rev", rev)
        put("deletedAt", deletedAt)
    }

    private fun SessionEntity.toValues() = ContentValues().apply {
        put("id", id)
        put("childId", childId)
        put("bookId", bookId)
        put("date", date)
        put("category", category.name)
        put("selfRating", selfRating)
        put("extractedText", extractedText)
        put("createdAt", createdAt)
        put("updatedAt", updatedAt)
        put("rev", rev)
        put("deletedAt", deletedAt)
    }

    private fun RecordingEntity.toValues() = ContentValues().apply {
        put("id", id)
        put("sessionId", sessionId)
        put("version", version)
        put("fileName", fileName)
        put("durationMs", durationMs)
        put("sizeBytes", sizeBytes)
        put("sha256", sha256)
        put("createdAt", createdAt)
        put("updatedAt", updatedAt)
        put("rev", rev)
        put("deletedAt", deletedAt)
    }

    private fun PhotoEntity.toValues() = ContentValues().apply {
        put("id", id)
        put("sessionId", sessionId)
        put("position", position)
        put("fileName", fileName)
        put("originalFileName", originalFileName)
        put("createdAt", createdAt)
        put("updatedAt", updatedAt)
        put("rev", rev)
        put("deletedAt", deletedAt)
    }

    private fun ReviewEntity.toValues() = ContentValues().apply {
        put("id", id)
        put("sessionId", sessionId)
        put("recordingId", recordingId)
        put("sticker", sticker.name)
        put("memo", memo)
        put("reviewedAt", reviewedAt)
        put("createdAt", createdAt)
        put("updatedAt", updatedAt)
        put("rev", rev)
        put("deletedAt", deletedAt)
    }
}
