package com.syntaxerror.readingstamp.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.syntaxerror.readingstamp.data.migration.LegacyConversion
import com.syntaxerror.readingstamp.data.migration.LegacyIds
import com.syntaxerror.readingstamp.data.migration.LegacyProfile
import com.syntaxerror.readingstamp.data.migration.LegacySession
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import com.syntaxerror.readingstamp.util.FileStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 1.2(v2) DB 파일을 실제로 만들고 앱과 같은 방법(`addMigrations(*DatabaseMigrations.ALL)`)으로 열어
 * 2→3 마이그레이션이 옛 기록을 한 줄도 잃지 않는지 본다.
 */
@RunWith(RobolectricTestRunner::class)
class Migration2To3Test {

    private lateinit var context: Context
    private val opened = mutableListOf<AppDatabase>()

    private val child1 = LegacyProfile(id = 1, name = "지우", dailyGoalMin = 10, weeklyGoalDays = 5, createdAt = 1000)
    private val child2 = LegacyProfile(id = 2, name = "우리 아이", dailyGoalMin = 10, weeklyGoalDays = 5, createdAt = 2000)

    /** a: 작업 2와 같은 기록. 아이1이 읽고 부모가 별 스티커로 확인했다. */
    private val a = LegacySession(
        id = 1,
        profileId = 1,
        date = "2026-11-01",
        category = "BOOK",
        title = "The Little Fox",
        audioPath = "reading_1.m4a",
        durationSec = 120,
        photoPaths = listOf("photo_1.jpg", "photo_2.jpg"),
        extractedText = "Once upon a time",
        parentChecked = true,
        stickerType = "STAR",
        parentNote = "잘했어",
        checkedAt = 5000,
        selfRating = 2,
        createdAt = 3000,
        updatedAt = 5000
    )

    /** b: 같은 ZIP을 두 번 불러와 생긴 a의 사본. 소리·사진까지 같고 확인만 안 됐다. 옛 id가 다르다. */
    private val b = a.copy(id = 2, parentChecked = false, stickerType = "NONE", parentNote = null, checkedAt = null)

    /** c: 없는 아이(99)를 가리키는 녹음 없는 신문 기록. */
    private val c = LegacySession(
        id = 3,
        profileId = 99,
        date = "2026-11-02",
        category = "NEWS",
        title = "Kids Times",
        audioPath = null,
        durationSec = 0,
        photoPaths = emptyList(),
        extractedText = null,
        parentChecked = false,
        stickerType = "NONE",
        parentNote = null,
        checkedAt = null,
        selfRating = 0,
        createdAt = 4000,
        updatedAt = 4000
    )

    /** d: 아이2가 교재로 읽은 `the little fox`. */
    private val d = LegacySession(
        id = 4,
        profileId = 2,
        date = "2026-11-03",
        category = "TEXTBOOK",
        title = "the little fox",
        audioPath = "reading_2.m4a",
        durationSec = 90,
        photoPaths = emptyList(),
        extractedText = null,
        parentChecked = false,
        stickerType = "NONE",
        parentNote = null,
        checkedAt = null,
        selfRating = 1,
        createdAt = 6000,
        updatedAt = 6000
    )

    private val profiles = listOf(child1, child2)
    private val sessions = listOf(a, b, c, d)

    private val child1Id = LegacyIds.child(1000)
    private val aId = LegacyIds.session(3000, "2026-11-01", "The Little Fox")
    private val bId = LegacyIds.session(3000, "2026-11-01", "The Little Fox", occurrence = 2)
    private val cId = LegacyIds.session(4000, "2026-11-02", "Kids Times")
    private val dId = LegacyIds.session(6000, "2026-11-03", "the little fox")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        opened.forEach { it.close() }
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun `v2 DB가 기록을 잃지 않고 v3로 옮겨진다`() = runTest {
        LegacyDbFixture.create(context, DB_NAME, profiles, sessions)

        val db = openMigrated()

        assertEquals(2, db.count("children"))
        assertEquals(4, db.count("sessions"))
        assertEquals(3, db.count("recordings"))
        assertEquals(4, db.count("photos"))
        assertEquals(1, db.count("reviews"))
        val repository = ReadingRepository(db, FileStore(context))
        val migratedA = repository.observeSession(aId).first()
        assertNotNull(migratedA)
        assertTrue(migratedA!!.parentChecked)
        assertEquals(child1Id, repository.observeSession(cId).first()?.childId)
        val pending = repository.getChildren().flatMap { repository.observePending(it.id).first() }
        assertEquals(setOf(bId, cId, dId), pending.map { it.id }.toSet())
    }

    @Test
    fun `옮긴 행은 옛 기록 변환 결과와 같다`() = runTest {
        val expected = LegacyConversion.convert(profiles, sessions)
        LegacyDbFixture.create(context, DB_NAME, profiles, sessions)

        val dao = openMigrated().readingDao()

        val bundles = dao.getAllBundles()
        assertEquals(expected.children, dao.getChildren())
        assertEquals(expected.sessions.toSet(), bundles.map { it.session }.toSet())
        assertEquals(expected.books.toSet(), bundles.mapNotNull { it.book }.toSet())
        assertEquals(expected.recordings.toSet(), bundles.flatMap { it.recordings }.toSet())
        assertEquals(expected.photos.toSet(), bundles.flatMap { it.photos }.toSet())
        assertEquals(expected.reviews.toSet(), bundles.flatMap { it.reviews }.toSet())
    }

    @Test
    fun `옮긴 뒤 옛 표는 없고 Room 검사를 통과한다`() {
        LegacyDbFixture.create(context, DB_NAME, profiles, sessions)

        // 처음 여는 이 질의에서 마이그레이션과 Room의 스키마 검사가 돈다. 어긋나면 여기서 예외가 난다.
        val db = openMigrated()
        val tables = db.query("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }

        assertFalse("reading_sessions" in tables)
        assertFalse("child_profiles" in tables)
        assertTrue(tables.containsAll(listOf("children", "books", "sessions", "recordings", "photos", "reviews")))
        assertEquals(DatabaseMigrations.VERSION_V3, db.openHelper.readableDatabase.version)
    }

    @Test
    fun `기록 없이 아이만 있던 v2 DB도 아이를 남긴다`() = runTest {
        LegacyDbFixture.create(context, DB_NAME, profiles, emptyList())

        val db = openMigrated()

        assertEquals(LegacyConversion.convert(profiles, emptyList()).children, db.readingDao().getChildren())
        listOf("books", "sessions", "recordings", "photos", "reviews").forEach { table ->
            assertEquals(table, 0, db.count(table))
        }
    }

    /** 앱(`AppDatabase.get`)과 같은 마이그레이션 목록으로 연다. */
    private fun openMigrated(): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, DB_NAME)
            .addMigrations(*DatabaseMigrations.ALL)
            .allowMainThreadQueries()
            .build()
            .also { opened += it }

    /** 지움 표시와 상관없이 표의 모든 행을 센다. */
    private fun AppDatabase.count(table: String): Int =
        query("SELECT COUNT(*) FROM $table", null).use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }

    private companion object {
        const val DB_NAME = "migration-2-3-test.db"
    }
}
