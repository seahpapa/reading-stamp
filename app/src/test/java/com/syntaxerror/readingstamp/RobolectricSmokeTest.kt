package com.syntaxerror.readingstamp

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.syntaxerror.readingstamp.data.local.AppDatabase
import com.syntaxerror.readingstamp.data.local.ChildEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Robolectric 시험 기반 확인.
 *
 * JVM 시험에서 Context를 얻고 Room을 진짜 SQLite로 열 수 있는지만 본다.
 * 앱 클래스(`ReadingStampApp`)는 `robolectric.properties`에서 `android.app.Application`으로 바꿔 둬서
 * 시험 중에 WorkManager·DB를 건드리지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
class RobolectricSmokeTest {

    @Test
    fun `Robolectric에서 Room DB가 열린다`() = runTest {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        try {
            val dao = db.readingDao()

            dao.insertChild(
                ChildEntity(
                    id = "c1",
                    name = "우리 아이",
                    dailyGoalMin = 10,
                    weeklyGoalDays = 5,
                    createdAt = 1_000,
                    updatedAt = 1_000
                )
            )

            assertEquals("우리 아이", dao.getChildren().single().name)
        } finally {
            db.close()
        }
    }
}
