package com.syntaxerror.readingstamp.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.syntaxerror.readingstamp.data.local.AppDatabase
import com.syntaxerror.readingstamp.data.migration.LegacyProfile
import com.syntaxerror.readingstamp.data.migration.LegacySession
import com.syntaxerror.readingstamp.data.model.NewSession
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.SavedAudio
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.util.FileStore
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 저장소 약속 시험.
 *
 * 화면이 기대는 저장소 공개 API와 [FileStore]로 확인한다. 공개 API로는 보이지 않는 것
 * (녹음 판·확인 행이 표에 어떻게 남는지)만 DAO로 읽는다.
 * 작업 4에서 저장을 Room v3로 바꿔도 이 시험은 그대로 통과해야 한다.
 */
@RunWith(RobolectricTestRunner::class)
class ReadingRepositoryTest {

    private lateinit var db: AppDatabase
    private lateinit var files: FileStore
    private lateinit var repository: ReadingRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        files = FileStore(context)
        repository = ReadingRepository(db, files)
    }

    @After
    fun tearDown() {
        db.close()
        files.audioDir.listFiles()?.forEach { it.delete() }
        files.photoDir.listFiles()?.forEach { it.delete() }
        files.originalPhotoDir.listFiles()?.forEach { it.delete() }
    }

    @Test
    fun `기록을 만들면 목록에 문자열 id로 나온다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val audio = audioFile("reading_1.m4a")
        val photos = listOf(photoFile("photo_1.jpg"), photoFile("photo_2.jpg"))

        val id = repository.createSession(
            NewSession(
                childId = childId,
                date = "2026-12-07",
                category = ReadingCategory.NEWS,
                title = "Kids Times",
                audio = SavedAudio(fileName = audio.name, durationSec = 95),
                photoNames = photos.map { it.name },
                extractedText = "Hello, world."
            )
        )

        assertEquals(listOf(id), repository.observeSessions(childId).first().map { it.id })
        val saved = repository.observeSession(id).first()
        assertNotNull(saved)
        saved!!
        assertEquals(id, saved.id)
        assertEquals(childId, saved.childId)
        assertEquals("2026-12-07", saved.date)
        assertEquals("Kids Times", saved.title)
        assertEquals(ReadingCategory.NEWS, saved.category)
        assertEquals("reading_1.m4a", saved.audioPath)
        assertEquals(listOf("photo_1.jpg", "photo_2.jpg"), saved.photoPaths)
        assertEquals(95, saved.durationSec)
        assertEquals("Hello, world.", saved.extractedText)
        assertFalse(saved.parentChecked)
    }

    @Test
    fun `확인을 저장하면 확인 대기에서 빠진다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val reviewed = repository.createSession(newSession(childId, "The Little Fox", "fox.m4a"))
        val waiting = repository.createSession(newSession(childId, "Kids Times", "news.m4a"))
        assertEquals(setOf(reviewed, waiting), repository.observePending(childId).first().map { it.id }.toSet())
        assertEquals(2, repository.observePendingCount(childId).first())

        repository.saveReview(reviewed, StickerType.STAR, "또박또박 잘 읽었어")

        assertEquals(listOf(waiting), repository.observePending(childId).first().map { it.id })
        assertEquals(1, repository.observePendingCount(childId).first())
        val confirmed = repository.observeSession(reviewed).first()!!
        assertTrue(confirmed.parentChecked)
        assertEquals(StickerType.STAR, confirmed.stickerType)
        assertEquals("또박또박 잘 읽었어", confirmed.parentNote)
        assertNotNull(confirmed.checkedAt)
    }

    @Test
    fun `기록을 지우면 목록과 파일에서 사라진다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val audio = audioFile("gone.m4a")
        val photos = listOf(photoFile("gone_1.jpg"), photoFile("gone_2.jpg"))
        val keptAudio = audioFile("kept.m4a")
        val keptPhoto = photoFile("kept.jpg")
        val gone = repository.createSession(newSession(childId, "Gone", audio.name, photos.map { it.name }))
        val kept = repository.createSession(newSession(childId, "Kept", keptAudio.name, listOf(keptPhoto.name)))

        assertEquals(DeleteResult.DELETED, repository.deleteSession(gone, byParent = true))

        assertNull(repository.observeSession(gone).first())
        assertEquals(listOf(kept), repository.observeSessions(childId).first().map { it.id })
        assertFalse(audio.exists())
        photos.forEach { assertFalse(it.name, it.exists()) }
        assertTrue(keptAudio.exists())
        assertTrue(keptPhoto.exists())
    }

    @Test
    fun `옛 형식 가져오기가 기록을 더한다`() = runTest {
        val childId = repository.ensureDefaultChild()
        repository.createSession(newSession(childId, "Already Here", "here.m4a"))
        val profile = LegacyProfile(id = 7, name = "지우", dailyGoalMin = 15, weeklyGoalDays = 4, createdAt = 1_000)
        val fox = LegacySession(
            id = 0,
            profileId = 7,
            date = "2026-11-01",
            category = "BOOK",
            title = "The Little Fox",
            audioPath = "reading_1.m4a",
            durationSec = 120,
            photoPaths = listOf("photo_1.jpg"),
            extractedText = null,
            parentChecked = true,
            stickerType = "STAR",
            parentNote = "잘했어",
            checkedAt = 5_000,
            selfRating = 2,
            createdAt = 3_000,
            updatedAt = 5_000
        )
        val news = LegacySession(
            id = 1,
            profileId = 7,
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
            createdAt = 4_000,
            updatedAt = 4_000
        )

        val counts = repository.importLegacy(listOf(profile), listOf(fox, news))

        assertEquals(ImportCounts(added = 2, skipped = 0), counts)
        val all = repository.getChildren().flatMap { repository.observeSessions(it.id).first() }
        assertEquals(listOf("Already Here", "Kids Times", "The Little Fox"), all.map { it.title }.sorted())
        val importedFox = all.single { it.title == "The Little Fox" }
        assertEquals(ReadingCategory.BOOK, importedFox.category)
        assertEquals("reading_1.m4a", importedFox.audioPath)
        assertEquals(listOf("photo_1.jpg"), importedFox.photoPaths)
        assertEquals(120, importedFox.durationSec)
        assertTrue(importedFox.parentChecked)
        assertEquals(StickerType.STAR, importedFox.stickerType)
        assertEquals("잘했어", importedFox.parentNote)
        assertEquals(5_000L, importedFox.checkedAt)
        assertEquals(2, importedFox.selfRating)
        val importedNews = all.single { it.title == "Kids Times" }
        assertEquals(ReadingCategory.NEWS, importedNews.category)
        assertNull(importedNews.audioPath)
        assertFalse(importedNews.parentChecked)
    }

    @Test
    fun `같은 옛 기록을 두 번 가져와도 한 번만 들어간다`() = runTest {
        val profile = LegacyProfile(id = 7, name = "지우", dailyGoalMin = 15, weeklyGoalDays = 4, createdAt = 1_000)
        val fox = LegacySession(
            id = 1,
            profileId = 7,
            date = "2026-11-01",
            category = "BOOK",
            title = "The Little Fox",
            audioPath = "reading_1.m4a",
            durationSec = 120,
            photoPaths = listOf("photo_1.jpg"),
            extractedText = null,
            parentChecked = true,
            stickerType = "STAR",
            parentNote = "잘했어",
            checkedAt = 5_000,
            selfRating = 2,
            createdAt = 3_000,
            updatedAt = 5_000
        )
        val news = fox.copy(
            id = 2,
            date = "2026-11-02",
            category = "NEWS",
            title = "Kids Times",
            audioPath = null,
            durationSec = 0,
            photoPaths = emptyList(),
            parentChecked = false,
            stickerType = "NONE",
            parentNote = null,
            checkedAt = null,
            selfRating = 0,
            createdAt = 4_000,
            updatedAt = 4_000
        )
        assertEquals(ImportCounts(added = 2, skipped = 0), repository.importLegacy(listOf(profile), listOf(fox, news)))
        val afterFirst = repository.getChildren().flatMap { repository.observeSessions(it.id).first() }

        val again = repository.importLegacy(listOf(profile), listOf(fox, news))

        assertEquals(ImportCounts(added = 0, skipped = 2), again)
        assertEquals(1, repository.getChildren().size)
        assertEquals(afterFirst, repository.getChildren().flatMap { repository.observeSessions(it.id).first() })
    }

    @Test
    fun `기록을 지워도 다른 기록이 쓰는 파일은 남긴다`() = runTest {
        // 1.2에서 같은 ZIP을 두 번 불러와 생긴 사본 쌍처럼, 두 기록이 같은 소리·사진 파일을 가리킨다.
        val audio = audioFile("reading_1.m4a")
        val photo = photoFile("photo_1.jpg")
        val profile = LegacyProfile(id = 7, name = "지우", dailyGoalMin = 15, weeklyGoalDays = 4, createdAt = 1_000)
        val original = LegacySession(
            id = 1,
            profileId = 7,
            date = "2026-11-01",
            category = "BOOK",
            title = "The Little Fox",
            audioPath = audio.name,
            durationSec = 120,
            photoPaths = listOf(photo.name),
            extractedText = null,
            parentChecked = true,
            stickerType = "STAR",
            parentNote = "잘했어",
            checkedAt = 5_000,
            selfRating = 2,
            createdAt = 3_000,
            updatedAt = 5_000
        )
        val copy = original.copy(id = 2, parentChecked = false, stickerType = "NONE", parentNote = null, checkedAt = null)
        assertEquals(ImportCounts(added = 2, skipped = 0), repository.importLegacy(listOf(profile), listOf(original, copy)))
        val sessions = repository.observeSessions(repository.getChildren().single().id).first()
        val first = sessions.single { it.parentChecked }.id
        val second = sessions.single { !it.parentChecked }.id

        assertEquals(DeleteResult.DELETED, repository.deleteSession(first, byParent = true))

        assertTrue(audio.exists())
        assertTrue(photo.exists())
        val survivor = repository.observeSession(second).first()!!
        assertEquals(audio.name, survivor.audioPath)
        assertEquals(listOf(photo.name), survivor.photoPaths)

        assertEquals(DeleteResult.DELETED, repository.deleteSession(second, byParent = true))

        assertFalse(audio.exists())
        assertFalse(photo.exists())
    }

    // ---------------------------------------------------------------- 녹음 판과 확인 규칙(설계 6.9)

    @Test
    fun `확인 전 다시 녹음하면 판 2가 생기고 판 1은 남는다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val take1 = audioFile("take_1.m4a")
        val id = repository.createSession(newSession(childId, "The Little Fox", take1.name))
        val take2 = audioFile("take_2.m4a")

        val result = repository.addRecordingVersion(id, SavedAudio(fileName = take2.name, durationSec = 42))

        assertEquals(AddVersionResult.ADDED, result)
        val session = repository.observeSession(id).first()!!
        assertEquals(2, session.recordingVersion)
        assertEquals("take_2.m4a", session.audioPath)
        assertEquals(42, session.durationSec)
        assertFalse(session.parentChecked)
        // 판 1의 파일은 디스크에, 행은 녹음 표에 그대로 남는다.
        assertTrue(take1.exists())
        assertTrue(take2.exists())
        val rows = recordingsOf(id)
        assertEquals(listOf(1, 2), rows.map { it.version })
        assertEquals(listOf("take_1.m4a", "take_2.m4a"), rows.map { it.fileName })
        assertTrue(rows.all { it.deletedAt == null })
        // 아직 확인 전이라 확인 대기에 그대로 있다.
        assertEquals(listOf(id), repository.observePending(childId).first().map { it.id })
    }

    @Test
    fun `다시 녹음한 소리가 0초여도 1초로 남긴다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val id = repository.createSession(newSession(childId, "The Little Fox", audioFile("take_1.m4a").name))

        repository.addRecordingVersion(id, SavedAudio(fileName = "take_2.m4a", durationSec = 0))

        assertEquals(1, repository.observeSession(id).first()!!.durationSec)
    }

    @Test
    fun `확인 뒤 다시 녹음은 거절된다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val id = repository.createSession(newSession(childId, "The Little Fox", audioFile("take_1.m4a").name))
        repository.saveReview(id, StickerType.STAR, "또박또박 잘 읽었어")

        val result = repository.addRecordingVersion(id, SavedAudio(fileName = "take_2.m4a", durationSec = 42))

        assertEquals(AddVersionResult.ALREADY_REVIEWED, result)
        // 판은 늘지 않고 소리와 확인은 그대로다.
        assertEquals(listOf(1), recordingsOf(id).map { it.version })
        val session = repository.observeSession(id).first()!!
        assertEquals(1, session.recordingVersion)
        assertEquals("take_1.m4a", session.audioPath)
        assertTrue(session.parentChecked)
        assertEquals(StickerType.STAR, session.stickerType)
        assertEquals("또박또박 잘 읽었어", session.parentNote)
    }

    @Test
    fun `다음 판 번호는 지운 판까지 세어 정한다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val id = repository.createSession(newSession(childId, "The Little Fox", audioFile("take_1.m4a").name))
        assertEquals(
            AddVersionResult.ADDED,
            repository.addRecordingVersion(id, SavedAudio(fileName = "take_2.m4a", durationSec = 20))
        )
        // 최신 판(2)에 지움 표시를 한다. 행은 남아서 (기록, 판) 열쇠를 계속 차지한다.
        softDeleteRecording(id, version = 2)
        assertEquals(1, repository.observeSession(id).first()!!.recordingVersion)

        val result = repository.addRecordingVersion(id, SavedAudio(fileName = "take_3.m4a", durationSec = 30))

        // 지운 판 2를 건너뛰어 3이 된다. 지운 판을 세지 않으면 2가 겹쳐 저장이 UNIQUE 위반으로 실패한다.
        assertEquals(AddVersionResult.ADDED, result)
        val session = repository.observeSession(id).first()!!
        assertEquals(3, session.recordingVersion)
        assertEquals("take_3.m4a", session.audioPath)
        assertEquals(listOf(1, 2, 3), recordingsOf(id).map { it.version })
    }

    @Test
    fun `소리 없이 옮겨 온 기록에 처음 녹음하면 판 1이 된다`() = runTest {
        val id = importRecordless()
        assertNull(repository.observeSession(id).first()!!.audioPath)

        val result = repository.addRecordingVersion(id, SavedAudio(fileName = "first.m4a", durationSec = 12))

        assertEquals(AddVersionResult.ADDED, result)
        val session = repository.observeSession(id).first()!!
        assertEquals(1, session.recordingVersion)
        assertEquals("first.m4a", session.audioPath)
        assertEquals(listOf(1), recordingsOf(id).map { it.version })
    }

    @Test
    fun `확인을 저장하면 최신 판에 묶인 확인이 생긴다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val id = repository.createSession(newSession(childId, "The Little Fox", audioFile("take_1.m4a").name))
        repository.addRecordingVersion(id, SavedAudio(fileName = "take_2.m4a", durationSec = 42))

        repository.saveReview(id, StickerType.CLAP, null)

        val latest = recordingsOf(id).last()
        assertEquals(2, latest.version)
        assertEquals(latest.id, reviewsOf(id).single().recordingId)
    }

    @Test
    fun `소리 없이 옮겨 온 기록의 확인은 판에 묶이지 않는다`() = runTest {
        val id = importRecordless()

        repository.saveReview(id, StickerType.STAR, "잘했어")

        assertTrue(repository.observeSession(id).first()!!.parentChecked)
        assertNull(reviewsOf(id).single().recordingId)
    }

    @Test
    fun `확인을 다시 저장하면 같은 확인을 고친다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val id = repository.createSession(newSession(childId, "The Little Fox", audioFile("take_1.m4a").name))
        repository.saveReview(id, StickerType.THUMBS_UP, "첫 메모")
        val first = reviewsOf(id).single()

        repository.saveReview(id, StickerType.STAR, "고친 메모")

        val review = reviewsOf(id).single()
        assertEquals(first.id, review.id)
        assertEquals(2, review.rev)
        assertEquals(StickerType.STAR, review.sticker)
        assertEquals("고친 메모", review.memo)
    }

    @Test
    fun `확인을 취소하면 확인 표시가 사라진다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val id = repository.createSession(newSession(childId, "The Little Fox", audioFile("fox.m4a").name))
        repository.saveReview(id, StickerType.STAR, "또박또박 잘 읽었어")
        assertTrue(repository.observeSession(id).first()!!.parentChecked)
        assertEquals(0, repository.observePendingCount(childId).first())

        repository.cancelReview(id)

        val session = repository.observeSession(id).first()!!
        assertFalse(session.parentChecked)
        assertEquals(StickerType.NONE, session.stickerType)
        assertNull(session.parentNote)
        assertNull(session.checkedAt)
        // 다시 확인 대기가 된다.
        assertEquals(listOf(id), repository.observePending(childId).first().map { it.id })
        // 확인 행은 지우지 않고 지움 표시만 한다(rev +1).
        val review = reviewsOf(id).single()
        assertNotNull(review.deletedAt)
        assertEquals(2, review.rev)
    }

    @Test
    fun `확인을 취소한 기록을 다시 확인하면 새 확인이 된다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val id = repository.createSession(newSession(childId, "The Little Fox", audioFile("fox.m4a").name))
        repository.saveReview(id, StickerType.STAR, "처음")
        repository.cancelReview(id)

        repository.saveReview(id, StickerType.CLAP, "다시")

        val session = repository.observeSession(id).first()!!
        assertTrue(session.parentChecked)
        assertEquals(StickerType.CLAP, session.stickerType)
        assertEquals("다시", session.parentNote)
        // 취소한 확인은 되살리지 않는다. 지움 표시가 된 행 하나와 새 행 하나다.
        val reviews = reviewsOf(id)
        assertEquals(2, reviews.size)
        assertEquals(1, reviews.count { it.deletedAt == null })
    }

    @Test
    fun `같은 판에 확인이 여럿이어도 취소하면 모두 풀린다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val id = repository.createSession(newSession(childId, "The Little Fox", audioFile("fox.m4a").name))
        repository.saveReview(id, StickerType.STAR, "먼저")
        // 행 단위로 합치면 같은 판에 지워지지 않은 확인이 둘이 될 수 있다. 가장 나중 확인이 확인이다.
        val first = reviewsOf(id).single()
        db.readingDao().insertReview(
            first.copy(id = "second-review", sticker = StickerType.CLAP, memo = "나중", reviewedAt = first.reviewedAt + 1_000)
        )
        assertEquals("나중", repository.observeSession(id).first()!!.parentNote)

        repository.cancelReview(id)

        assertFalse(repository.observeSession(id).first()!!.parentChecked)
        assertTrue(reviewsOf(id).all { it.deletedAt != null })
    }

    @Test
    fun `메모는 100자로 자른다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val id = repository.createSession(newSession(childId, "The Little Fox", audioFile("fox.m4a").name))

        repository.saveReview(id, StickerType.CLAP, "  " + "가".repeat(150) + "  ")

        assertEquals("가".repeat(100), repository.observeSession(id).first()!!.parentNote)
        // 고쳐 저장할 때도 같다. 공백뿐인 메모는 남기지 않는다.
        repository.saveReview(id, StickerType.CLAP, "나".repeat(101))
        assertEquals("나".repeat(100), repository.observeSession(id).first()!!.parentNote)
        repository.saveReview(id, StickerType.CLAP, "   ")
        assertNull(repository.observeSession(id).first()!!.parentNote)
    }

    @Test
    fun `아이는 확인된 기록을 지울 수 없다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val audio = audioFile("reviewed.m4a")
        val id = repository.createSession(newSession(childId, "Reviewed", audio.name))
        repository.saveReview(id, StickerType.STAR, "잘했어")

        assertEquals(DeleteResult.NOT_ALLOWED, repository.deleteSession(id, byParent = false))

        // 아무것도 지워지지 않았다.
        assertNotNull(repository.observeSession(id).first())
        assertTrue(audio.exists())
        assertTrue(recordingsOf(id).all { it.deletedAt == null })
        assertTrue(reviewsOf(id).all { it.deletedAt == null })
        // 부모는 지울 수 있다.
        assertEquals(DeleteResult.DELETED, repository.deleteSession(id, byParent = true))
        assertNull(repository.observeSession(id).first())
        assertFalse(audio.exists())
    }

    @Test
    fun `아이는 확인 전 기록은 지울 수 있다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val audio = audioFile("waiting.m4a")
        val photo = photoFile("waiting.jpg")
        val id = repository.createSession(newSession(childId, "Waiting", audio.name, listOf(photo.name)))

        assertEquals(DeleteResult.DELETED, repository.deleteSession(id, byParent = false))

        assertNull(repository.observeSession(id).first())
        assertFalse(audio.exists())
        assertFalse(photo.exists())
        assertEquals(0, repository.observePendingCount(childId).first())
    }

    @Test
    fun `기록을 지우면 모든 판의 소리 파일이 지워진다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val take1 = audioFile("take_1.m4a")
        val id = repository.createSession(newSession(childId, "The Little Fox", take1.name))
        val take2 = audioFile("take_2.m4a")
        repository.addRecordingVersion(id, SavedAudio(fileName = take2.name, durationSec = 42))
        val other = audioFile("other.m4a")
        repository.createSession(newSession(childId, "Other", other.name))

        assertEquals(DeleteResult.DELETED, repository.deleteSession(id, byParent = false))

        assertFalse(take1.exists())
        assertFalse(take2.exists())
        assertTrue(other.exists())
    }

    @Test
    fun `없는 기록과 이미 지운 기록은 NOT_FOUND다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val id = repository.createSession(newSession(childId, "Gone", audioFile("gone.m4a").name))
        assertEquals(DeleteResult.DELETED, repository.deleteSession(id, byParent = true))
        val audio = SavedAudio(fileName = "late.m4a", durationSec = 5)

        for (missing in listOf("no-such-session", id)) {
            assertEquals(AddVersionResult.NOT_FOUND, repository.addRecordingVersion(missing, audio))
            assertEquals(DeleteResult.NOT_FOUND, repository.deleteSession(missing, byParent = true))
            assertEquals(DeleteResult.NOT_FOUND, repository.deleteSession(missing, byParent = false))
        }
    }

    @Test
    fun `없는 기록에 확인을 저장하거나 취소해도 아무 일도 없다`() = runTest {
        repository.saveReview("no-such-session", StickerType.STAR, "잘했어")
        repository.cancelReview("no-such-session")

        assertNull(repository.observeSession("no-such-session").first())
    }

    @Test
    fun `정리는 저장 전 녹음 묶음과 그 사진을 남긴다`() = runTest {
        val childId = repository.ensureDefaultChild()
        repository.createSession(
            newSession(childId, "Saved", audioFile("saved.aac").name, listOf(photoFile("saved.jpg").name))
        )
        val orphanAudio = audioFile("orphan.aac").makeOld()
        val orphanPhoto = photoFile("orphan.jpg").makeOld()
        val draftPhoto = photoFile("draft.jpg").makeOld()
        val segment = File(files.takesDir, "take-1/seg_000.aac").apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(7, 8, 9))
        }.makeOld()
        try {
            repository.cleanupOrphanFiles(takePhotoNames = setOf("draft.jpg"), takeAudioNames = emptySet())

            assertFalse(orphanAudio.exists())
            assertFalse(orphanPhoto.exists())
            // 녹음 묶음의 초안이 쓰는 사진과 녹음 묶음 폴더는 그대로다.
            assertTrue(draftPhoto.exists())
            assertTrue(segment.exists())
            assertTrue(File(files.audioDir, "saved.aac").exists())
            assertTrue(File(files.photoDir, "saved.jpg").exists())
        } finally {
            files.takesDir.deleteRecursively()
        }
    }

    @Test
    fun `녹음 묶음이 어떤 사진을 쓰는지 모르면 사진은 하나도 지우지 않는다`() = runTest {
        repository.ensureDefaultChild()
        val orphanAudio = audioFile("orphan.aac").makeOld()
        val orphanPhoto = photoFile("orphan.jpg").makeOld()

        // 읽을 수 없는 take.json이 있어 녹음 묶음 저장소가 null을 돌려준 경우.
        repository.cleanupOrphanFiles(takePhotoNames = null, takeAudioNames = emptySet())

        assertTrue(orphanPhoto.exists())
        // 녹음 정리는 사진과 상관없이 한다.
        assertFalse(orphanAudio.exists())
    }

    @Test
    fun `정리는 녹음 묶음이 저장하려고 둔 녹음을 남긴다`() = runTest {
        repository.ensureDefaultChild()
        val orphanAudio = audioFile("orphan.aac").makeOld()
        // 기록을 만들기 전에 앱이 죽어, 녹음 묶음만 이 녹음을 가리킨다.
        val committedAudio = audioFile("committed.aac").makeOld()

        repository.cleanupOrphanFiles(takePhotoNames = emptySet(), takeAudioNames = setOf("committed.aac"))

        assertFalse(orphanAudio.exists())
        assertTrue(committedAudio.exists())
    }

    @Test
    fun `녹음 묶음이 어떤 녹음을 두었는지 모르면 녹음은 하나도 지우지 않는다`() = runTest {
        repository.ensureDefaultChild()
        val orphanAudio = audioFile("orphan.aac").makeOld()
        val orphanPhoto = photoFile("orphan.jpg").makeOld()

        // 읽을 수 없는 take.json이 있어 녹음 묶음 저장소가 null을 돌려준 경우.
        repository.cleanupOrphanFiles(takePhotoNames = emptySet(), takeAudioNames = null)

        assertTrue(orphanAudio.exists())
        // 사진 정리는 녹음과 상관없이 한다.
        assertFalse(orphanPhoto.exists())
    }

    // ---------------------------------------------------------------- 원본 사진(이 기기에만, 90일)

    @Test
    fun `새 기록의 사진 행에 이 기기의 원본 이름을 적는다`() = runTest {
        val childId = repository.ensureDefaultChild()
        originalFile("page_1.heic")
        // page_2는 원본이 없는 사진이다(백업에서 온 사진처럼).
        val photos = listOf(photoFile("page_1.jpg").name, photoFile("page_2.jpg").name)

        val id = repository.createSession(newSession(childId, "The Little Fox", audioFile("fox.aac").name, photos))

        assertEquals(listOf("page_1.heic", null), photoRowsOf(id).map { it.originalFileName })
    }

    @Test
    fun `90일 지난 원본만 지운다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val oldOriginal = originalFile("old.heic")
        val recentOriginal = originalFile("recent.jpg")
        val old = repository.createSession(newSession(childId, "Old", audioFile("old.aac").name, listOf(photoFile("old.jpg").name)))
        val recent = repository.createSession(
            newSession(childId, "Recent", audioFile("recent.aac").name, listOf(photoFile("recent.jpg").name))
        )
        val now = System.currentTimeMillis()
        setPhotoCreatedAt(old, now - 91 * DAY_MS)
        setPhotoCreatedAt(recent, now - 89 * DAY_MS)

        val deleted = repository.deleteOldOriginals(nowMs = now)

        assertEquals(1, deleted)
        assertFalse(oldOriginal.exists())
        assertTrue(recentOriginal.exists())
        // 원본을 지운 행은 원본 이름을 비우고 rev를 올린다. 다른 행은 그대로다.
        val oldRow = photoRowsOf(old).single()
        assertNull(oldRow.originalFileName)
        assertEquals(2, oldRow.rev)
        assertEquals(now, oldRow.updatedAt)
        val recentRow = photoRowsOf(recent).single()
        assertEquals("recent.jpg", recentRow.originalFileName)
        assertEquals(1, recentRow.rev)
        // 줄인 사진은 둘 다 남는다.
        assertTrue(File(files.photoDir, "old.jpg").exists())
        assertTrue(File(files.photoDir, "recent.jpg").exists())
    }

    @Test
    fun `90일이 안 된 다른 사진이 같은 원본을 쓰면 원본 파일은 남긴다`() = runTest {
        // 저장한 뒤 되살아난 초안으로 한 번 더 저장하면 두 기록이 같은 사진·원본을 가리킨다.
        val childId = repository.ensureDefaultChild()
        val original = originalFile("shared.heic")
        val photo = photoFile("shared.jpg")
        val first = repository.createSession(newSession(childId, "First", audioFile("first.aac").name, listOf(photo.name)))
        val second = repository.createSession(newSession(childId, "Second", audioFile("second.aac").name, listOf(photo.name)))
        val now = System.currentTimeMillis()
        setPhotoCreatedAt(first, now - 91 * DAY_MS)

        assertEquals(0, repository.deleteOldOriginals(nowMs = now))

        assertTrue(original.exists())
        assertNull(photoRowsOf(first).single().originalFileName)
        assertEquals("shared.heic", photoRowsOf(second).single().originalFileName)

        // 둘째 사진도 90일이 지나면 그때 지운다.
        assertEquals(1, repository.deleteOldOriginals(nowMs = now + 91 * DAY_MS))
        assertFalse(original.exists())
        assertNull(photoRowsOf(second).single().originalFileName)
    }

    @Test
    fun `기록을 지우면 원본도 지우고 다른 기록이 쓰는 원본은 남긴다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val sharedOriginal = originalFile("shared.heic")
        val ownOriginal = originalFile("own.png")
        val shared = photoFile("shared.jpg")
        val own = photoFile("own.jpg")
        val first = repository.createSession(
            newSession(childId, "First", audioFile("first.aac").name, listOf(shared.name, own.name))
        )
        val second = repository.createSession(newSession(childId, "Second", audioFile("second.aac").name, listOf(shared.name)))

        assertEquals(DeleteResult.DELETED, repository.deleteSession(first, byParent = true))

        assertFalse(own.exists())
        assertFalse(ownOriginal.exists())
        assertTrue(shared.exists())
        assertTrue(sharedOriginal.exists())

        assertEquals(DeleteResult.DELETED, repository.deleteSession(second, byParent = true))

        assertFalse(shared.exists())
        assertFalse(sharedOriginal.exists())
    }

    @Test
    fun `정리는 기록과 녹음 묶음이 쓰는 원본을 남기고 고아 원본을 지운다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val savedOriginal = originalFile("saved.heic").makeOld()
        repository.createSession(newSession(childId, "Saved", audioFile("saved.aac").name, listOf(photoFile("saved.jpg").name)))
        // 저장하기 전 녹음 묶음의 초안이 쓰는 사진 draft.jpg의 원본. 이름은 바탕(draft)만 같다.
        val draftOriginal = originalFile("draft.png").makeOld()
        val orphan = originalFile("orphan.heic").makeOld()
        // 방금 넣은 사진의 원본일 수 있어 하루가 안 된 파일은 남긴다.
        val fresh = originalFile("fresh.jpg")

        repository.cleanupOrphanFiles(takePhotoNames = setOf("draft.jpg"), takeAudioNames = emptySet())

        assertTrue(savedOriginal.exists())
        assertTrue(draftOriginal.exists())
        assertFalse(orphan.exists())
        assertTrue(fresh.exists())
    }

    @Test
    fun `녹음 묶음이 어떤 사진을 쓰는지 모르면 원본도 하나도 지우지 않는다`() = runTest {
        repository.ensureDefaultChild()
        val orphan = originalFile("orphan.heic").makeOld()

        // 읽을 수 없는 take.json이 있어 녹음 묶음 저장소가 null을 돌려준 경우.
        repository.cleanupOrphanFiles(takePhotoNames = null, takeAudioNames = emptySet())

        assertTrue(orphan.exists())
    }

    @Test
    fun `초안에서 뺀 사진은 원본까지 지우고 기록이 쓰는 사진은 남긴다`() = runTest {
        val childId = repository.ensureDefaultChild()
        val savedPhoto = photoFile("saved.jpg")
        val savedOriginal = originalFile("saved.heic")
        repository.createSession(newSession(childId, "Saved", audioFile("saved.aac").name, listOf(savedPhoto.name)))
        val draftPhoto = photoFile("draft.jpg")
        val draftOriginal = originalFile("draft.png")

        repository.deleteDraftPhoto(draftPhoto.name)

        assertFalse(draftPhoto.exists())
        assertFalse(draftOriginal.exists())

        // 저장한 뒤 되살아난 초안에서 빼도 기록이 쓰는 사진과 원본은 지우지 않는다.
        repository.deleteDraftPhoto(savedPhoto.name)

        assertTrue(savedPhoto.exists())
        assertTrue(savedOriginal.exists())
    }

    private fun newSession(
        childId: String,
        title: String,
        audioName: String,
        photoNames: List<String> = emptyList()
    ) = NewSession(
        childId = childId,
        date = "2026-12-07",
        category = ReadingCategory.BOOK,
        title = title,
        audio = SavedAudio(fileName = audioName, durationSec = 30),
        photoNames = photoNames,
        extractedText = null
    )

    /** 녹음 보관 폴더에 진짜 파일을 만든다. */
    private fun audioFile(name: String): File =
        File(files.audioDir, name).apply { writeBytes(byteArrayOf(1, 2, 3)) }

    /** 사진 보관 폴더에 진짜 파일을 만든다. */
    private fun photoFile(name: String): File =
        File(files.photoDir, name).apply { writeBytes(byteArrayOf(4, 5, 6)) }

    /** 원본 사진 폴더에 진짜 파일을 만든다. 줄인 사진 `<바탕>.jpg`의 원본은 `<바탕>.<확장자>`다. */
    private fun originalFile(name: String): File =
        File(files.originalPhotoDir, name).apply { writeBytes(byteArrayOf(7, 8, 9)) }

    /** 고아 파일 정리가 보는 하루보다 오래된 파일로 만든다. */
    private fun File.makeOld(): File = apply {
        assertTrue(setLastModified(System.currentTimeMillis() - 2 * 24 * 60 * 60 * 1000L))
    }

    /** 기록의 모든 사진 행(지운 사진 포함)을 순서대로. */
    private suspend fun photoRowsOf(sessionId: String) =
        db.readingDao().getBundle(sessionId)!!.photos.sortedBy { it.position }

    /** 기록의 사진 행이 만들어진 때를 바꾼다. 저장소에는 그 길이 없어 표를 직접 고친다. */
    private fun setPhotoCreatedAt(sessionId: String, createdAt: Long) {
        db.openHelper.writableDatabase.execSQL(
            "UPDATE photos SET createdAt = ? WHERE sessionId = ?",
            arrayOf<Any>(createdAt, sessionId)
        )
    }

    /** 기록의 모든 녹음 판 행(지운 판 포함)을 판 번호 순서로. */
    private suspend fun recordingsOf(sessionId: String) =
        db.readingDao().getBundle(sessionId)!!.recordings.sortedBy { it.version }

    /** 기록의 모든 확인 행(지운 확인 포함). */
    private suspend fun reviewsOf(sessionId: String) =
        db.readingDao().getBundle(sessionId)!!.reviews

    /** 녹음 판 하나에 지움 표시를 한다. 저장소에는 판 하나만 지우는 길이 없어 표를 직접 고친다. */
    private fun softDeleteRecording(sessionId: String, version: Int) {
        db.openHelper.writableDatabase.execSQL(
            "UPDATE recordings SET deletedAt = ?, updatedAt = ?, rev = rev + 1 WHERE sessionId = ? AND version = ?",
            arrayOf<Any>(9_000L, 9_000L, sessionId, version)
        )
    }

    /** 1.2에서 소리 없이 남은 기록 하나를 옮겨 오고 그 id를 돌려준다. */
    private suspend fun importRecordless(): String {
        val profile = LegacyProfile(id = 7, name = "지우", dailyGoalMin = 15, weeklyGoalDays = 4, createdAt = 1_000)
        val recordless = LegacySession(
            id = 1,
            profileId = 7,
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
            createdAt = 4_000,
            updatedAt = 4_000
        )
        repository.importLegacy(listOf(profile), listOf(recordless))
        return repository.observeSessions(repository.getChildren().single().id).first().single().id
    }

    private companion object {
        const val DAY_MS = 24 * 60 * 60 * 1000L
    }
}
