package com.syntaxerror.readingstamp.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.syntaxerror.readingstamp.data.model.NewSession
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.SavedAudio
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import com.syntaxerror.readingstamp.util.FileStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 오늘 읽기의 '최근 제목' 질의. 읽기 질의는 지움 표시가 없는 행만 본다(전역 규칙, Ruling R12). */
@RunWith(RobolectricTestRunner::class)
class RecentTitlesTest {

    private lateinit var db: AppDatabase
    private lateinit var repository: ReadingRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ReadingRepository(db, FileStore(context))
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `지움 표시된 책의 제목은 최근 제목에 나오지 않는다`() = runTest {
        val childId = repository.ensureDefaultChild()
        repository.createSession(newSession(childId, "The Little Fox", "fox.aac"))
        repository.createSession(newSession(childId, "Kids Times", "news.aac"))
        // 책을 지우는 길은 아직 없지만 지움 표시된 책은 읽기 질의에 나오면 안 된다.
        db.openHelper.writableDatabase.execSQL("UPDATE books SET deletedAt = 1 WHERE title = 'Kids Times'")

        assertEquals(listOf("The Little Fox"), repository.observeRecentTitles(childId, 8).first())
    }

    private fun newSession(childId: String, title: String, audioName: String) = NewSession(
        childId = childId,
        date = "2026-12-07",
        category = ReadingCategory.BOOK,
        title = title,
        audio = SavedAudio(fileName = audioName, durationSec = 30),
        photoNames = emptyList(),
        extractedText = null
    )
}
