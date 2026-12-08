package com.syntaxerror.readingstamp.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.syntaxerror.readingstamp.data.local.AppDatabase
import com.syntaxerror.readingstamp.data.local.ChildEntity
import com.syntaxerror.readingstamp.data.local.DatabaseMigrations
import com.syntaxerror.readingstamp.data.local.LegacyDbFixture
import com.syntaxerror.readingstamp.data.local.SessionEntity
import com.syntaxerror.readingstamp.data.migration.LegacyProfile
import com.syntaxerror.readingstamp.data.migration.LegacySession
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.util.FileStore
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 지금 아이를 정하는 규칙(작업 끝 검토 I12). 지금 아이가 정해지지 않았으면(1.3으로 올리면 1.2의 키를 지운다) 지워지지 않은
 * 기록이 가장 최근인 아이를 고른다. 기록이 없으면 먼저 만든 아이, 아이가 없으면 '우리 아이'를 만든다.
 */
@RunWith(RobolectricTestRunner::class)
class ActiveChildTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: ReadingRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ReadingRepository(db, FileStore(context))
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(LEGACY_DB)
    }

    @Test
    fun `지금 아이가 없으면 지워지지 않은 기록이 가장 최근인 아이를 고른다`() = runTest {
        // 다른 기기 백업에서 온, 먼저 만든 아이(옛 기록)와 이 기기에서 날마다 읽는 아이(최근 기록).
        child("imported", createdAt = 1_000)
        child("device", createdAt = 5_000)
        session("old", childId = "imported", createdAt = 2_000)
        session("recent", childId = "device", createdAt = 9_000)
        // 지운 기록과 지운 아이의 기록은 세지 않는다.
        session("deleted", childId = "imported", createdAt = 20_000, deletedAt = 21_000)
        child("gone", createdAt = 500, deletedAt = 600)
        session("of-gone", childId = "gone", createdAt = 30_000)

        assertEquals("device", repository.resolveActiveChild(null))
        // 가리키던 아이가 없거나 지워졌어도 같다.
        assertEquals("device", repository.resolveActiveChild("gone"))
        assertEquals("device", repository.resolveActiveChild("nobody"))
        // 지금 아이가 지워지지 않은 아이면 그대로다.
        assertEquals("imported", repository.resolveActiveChild("imported"))
    }

    @Test
    fun `기록이 없으면 먼저 만든 아이를, 아이가 없으면 우리 아이를 만들어 고른다`() = runTest {
        val created = repository.resolveActiveChild(null)
        assertEquals("우리 아이", repository.getChildren().single().name)
        assertEquals(created, repository.getChildren().single().id)

        child("earlier", createdAt = 1_000)
        assertEquals("earlier", repository.resolveActiveChild(null))
    }

    @Test
    fun `1점2에서 다른 기기 백업으로 먼저 만든 아이가 있어도 올린 뒤 이 기기에서 읽던 아이를 보인다`() = runTest {
        // 1.2: 설치 때 만든 '우리 아이'가 이 기기에서 날마다 읽었다. 다른 기기의 백업을 불러와 더 먼저 만든 '지우'가 생겼지만
        // 1.2는 계속 '우리 아이'를 보였다.
        val device = LegacyProfile(id = 1, name = "우리 아이", dailyGoalMin = 10, weeklyGoalDays = 5, createdAt = 5_000)
        val imported = LegacyProfile(id = 2, name = "지우", dailyGoalMin = 15, weeklyGoalDays = 4, createdAt = 1_000)
        LegacyDbFixture.create(
            context,
            LEGACY_DB,
            profiles = listOf(device, imported),
            sessions = listOf(
                legacySession(id = 1, profileId = 2, title = "The Little Fox", createdAt = 2_000),
                legacySession(id = 2, profileId = 1, title = "Kids Times", createdAt = 9_000)
            )
        )
        val upgraded = Room.databaseBuilder(context, AppDatabase::class.java, LEGACY_DB)
            .addMigrations(*DatabaseMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            val upgradedRepository = ReadingRepository(upgraded, FileStore(context))
            val deviceChild = upgradedRepository.getChildren().single { it.name == "우리 아이" }.id

            // 1.3은 1.2의 '지금 아이' 키를 지운다(아이 id가 바뀌었다). 지금 아이를 다시 정해도 이 기기의 아이다.
            assertEquals(deviceChild, upgradedRepository.resolveActiveChild(null))
        } finally {
            upgraded.close()
        }
    }

    private suspend fun child(id: String, createdAt: Long, deletedAt: Long? = null) {
        db.readingDao().insertChild(
            ChildEntity(
                id = id,
                name = id,
                dailyGoalMin = 10,
                weeklyGoalDays = 5,
                createdAt = createdAt,
                updatedAt = createdAt,
                deletedAt = deletedAt
            )
        )
    }

    private suspend fun session(id: String, childId: String, createdAt: Long, deletedAt: Long? = null) {
        db.readingDao().insertSession(
            SessionEntity(
                id = id,
                childId = childId,
                bookId = "book-$id",
                date = "2026-12-01",
                category = ReadingCategory.BOOK,
                selfRating = 0,
                extractedText = null,
                createdAt = createdAt,
                updatedAt = createdAt,
                deletedAt = deletedAt
            )
        )
    }

    private fun legacySession(id: Long, profileId: Long, title: String, createdAt: Long) = LegacySession(
        id = id,
        profileId = profileId,
        date = "2026-11-01",
        category = "BOOK",
        title = title,
        audioPath = null,
        durationSec = 0,
        photoPaths = emptyList(),
        extractedText = null,
        parentChecked = false,
        stickerType = "NONE",
        parentNote = null,
        checkedAt = null,
        selfRating = 0,
        createdAt = createdAt,
        updatedAt = createdAt
    )

    private companion object {
        const val LEGACY_DB = "active-child-v12.db"
    }
}
