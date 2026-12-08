package com.syntaxerror.readingstamp.util

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.syntaxerror.readingstamp.data.local.AppDatabase
import com.syntaxerror.readingstamp.data.local.ChildEntity
import com.syntaxerror.readingstamp.data.local.RecordingEntity
import com.syntaxerror.readingstamp.data.local.ReviewEntity
import com.syntaxerror.readingstamp.data.migration.LegacyProfile
import com.syntaxerror.readingstamp.data.migration.LegacySession
import com.syntaxerror.readingstamp.data.model.ChildProfile
import com.syntaxerror.readingstamp.data.model.NewSession
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.ReadingSession
import com.syntaxerror.readingstamp.data.model.SavedAudio
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.data.repository.AddVersionResult
import com.syntaxerror.readingstamp.data.repository.DeleteResult
import com.syntaxerror.readingstamp.data.repository.ImportCounts
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 백업 v2 시험.
 *
 * Robolectric 메모리 DB와 진짜 [FileStore]로 ZIP을 쓰고 읽는다. 1.2의 v1 ZIP은 1.2 manifest 모양 그대로 시험 안에서
 * 바이트로 만든다. 다른 기기는 DB를 새로 열고 보관 폴더를 비워서 흉내 낸다([newDevice]).
 */
@RunWith(RobolectricTestRunner::class)
class BackupTest {

    private lateinit var context: Context
    private lateinit var files: FileStore
    private lateinit var settings: SettingsRepository
    private lateinit var db: AppDatabase
    private lateinit var repository: ReadingRepository
    private lateinit var backup: ZipBackupManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        files = FileStore(context)
        settings = SettingsRepository(context)
        openDatabase()
    }

    @After
    fun tearDown() {
        db.close()
        clearFolders()
    }

    @Test
    fun `내보낸 ZIP을 빈 DB에 불러오면 같은 기록이 생긴다`() = runTest {
        val childId = currentChild()
        repository.saveChild(ChildProfile(childId, "지우", dailyGoalMin = 15, weeklyGoalDays = 4, createdAt = 0))
        val fox = repository.createSession(
            newSession(childId, "The Little Fox", audioFile("take_1.m4a"), listOf(photoFile("page_1.jpg")))
        )
        assertEquals(
            AddVersionResult.ADDED,
            repository.addRecordingVersion(fox, SavedAudio(fileName = audioFile("take_2.m4a"), durationSec = 42))
        )
        repository.saveReview(fox, StickerType.STAR, "또박또박 잘 읽었어")
        repository.updateSelfRating(fox, 3)
        repository.createSession(newSession(childId, "Kids Times", audioFile("news.m4a")))
        val sessions = allSessions()
        val recordings = recordingsOf(fox)
        val reviews = reviewsOf(fox)
        val zip = export()

        newDevice()
        val report = import(zip)

        assertEquals(ImportReport(added = 2, skipped = 0, missingFiles = 0), report)
        val child = repository.getChildren().single()
        assertEquals(sessions.map { it.copy(childId = child.id) }, allSessions())
        // 판 1·2와 판 2에 묶인 확인이 행 그대로 온다.
        assertEquals(listOf(1, 2), recordingsOf(fox).map { it.version })
        assertEquals(recordings, recordingsOf(fox))
        assertEquals(reviews, reviewsOf(fox))
        assertEquals(recordings.last().id, reviewsOf(fox).single().recordingId)
        val imported = repository.observeSession(fox).first()!!
        assertEquals(2, imported.recordingVersion)
        assertTrue(imported.parentChecked)
        assertEquals(StickerType.STAR, imported.stickerType)
        assertEquals("또박또박 잘 읽었어", imported.parentNote)
        // 파일은 같은 이름, 같은 내용으로 온다.
        for (name in listOf("take_1.m4a", "take_2.m4a", "news.m4a")) {
            assertArrayEquals(name, contentOf(name), File(files.audioDir, name).readBytes())
        }
        assertArrayEquals(contentOf("page_1.jpg"), File(files.photoDir, "page_1.jpg").readBytes())
        // 새 기기의 아이에게는 기록이 없었으므로 아이 이름과 목표도 온다.
        assertEquals("지우", child.name)
        assertEquals(15, child.dailyGoalMin)
        assertEquals(4, child.weeklyGoalDays)
    }

    @Test
    fun `같은 ZIP을 두 번 불러오면 두 번째는 0개를 더한다`() = runTest {
        // 1.3에서 새로 만든(UUID) 기록으로 ZIP을 만든다.
        val childId = currentChild()
        val fox = repository.createSession(
            newSession(childId, "The Little Fox", audioFile("take_1.m4a"), listOf(photoFile("page_1.jpg")))
        )
        repository.addRecordingVersion(fox, SavedAudio(fileName = audioFile("take_2.m4a"), durationSec = 42))
        repository.saveReview(fox, StickerType.CLAP, null)
        repository.createSession(newSession(childId, "Kids Times", audioFile("news.m4a")))
        val zip = export()

        // 만든 기기에 다시 불러와도 늘지 않고, 파일도 복사하지 않는다.
        assertEquals(ImportReport(added = 0, skipped = 2, missingFiles = 0), import(zip))
        assertEquals(setOf("take_1.m4a", "take_2.m4a", "news.m4a"), audioNames())
        assertEquals(setOf("page_1.jpg"), photoNames())

        // 다른 기기에 두 번 불러오면 두 번째는 아무것도 더하지 않는다.
        newDevice()
        assertEquals(ImportReport(added = 2, skipped = 0, missingFiles = 0), import(zip))
        val sessions = allSessions()
        val audio = audioNames()
        val photos = photoNames()

        val second = import(zip)

        assertEquals(0, second.added)
        assertEquals(ImportReport(added = 0, skipped = 2, missingFiles = 0), second)
        assertEquals(3, audio.size)
        assertEquals(audio, audioNames())
        assertEquals(photos, photoNames())
        assertEquals(sessions, allSessions())
        assertEquals(listOf(1, 2), recordingsOf(fox).map { it.version })
        assertEquals(1, reviewsOf(fox).size)
    }

    /** 브리프의 이름은 `v1.2 형식 ZIP을…`이다. JVM 메서드 이름에는 '.'을 쓸 수 없어 'v1_2'로 적었다. */
    @Test
    fun `v1_2 형식 ZIP을 이미 옮겨진 같은 기록 위에 불러오면 0개를 더한다`() = runTest {
        val fox = legacy(1, "The Little Fox", createdAt = 3_000, audio = "reading_1.m4a", photos = listOf("photo_1.jpg"), checked = true)
        // 1.2에서 같은 ZIP을 두 번 불러와 생긴 같은 기록 쌍. 확인 여부·고친 때가 같고 녹음·사진 이름만 다르다.
        // 'news.m4a' < 'news1.m4a'이지만 복사하며 이름을 바꾸면('news_…' > 'news1_…') 순서가 뒤집힌다. 그러면 순번이
        // 서로 바뀌어, 사진이 둘인 기록이 사진이 하나인 기록의 id를 받고 그 기록에 사진이 하나 더 붙는다.
        val pairA = legacy(2, "Kids Times", createdAt = 6_000, audio = "news.m4a", photos = listOf("news_a1.jpg", "news_a2.jpg"))
        val pairB = pairA.copy(id = 3, audioPath = "news1.m4a", photoPaths = listOf("news_b1.jpg"))
        val recordless = legacy(4, "Word Book", createdAt = 7_000, audio = null)
        val sessions = listOf(fox, pairA, pairB, recordless)
        // 옮겨진 기기: 1.2 때의 파일이 그 이름 그대로 보관 폴더에 있고, 기록은 같은 변환으로 들어가 있다.
        sessions.forEach { session ->
            session.audioPath?.let(::audioFile)
            session.photoPaths.forEach(::photoFile)
        }
        assertEquals(ImportCounts(added = 4, skipped = 0), repository.importLegacy(listOf(PROFILE), sessions))
        val before = allSessions()
        val audio = audioNames()
        val photos = photoNames()

        val report = import(v1Zip(listOf(PROFILE), sessions, mediaEntries(sessions)))

        assertEquals(0, report.added)
        assertEquals(ImportReport(added = 0, skipped = 4, missingFiles = 0), report)
        assertEquals(before, allSessions())
        assertEquals(audio, audioNames())
        assertEquals(photos, photoNames())
    }

    @Test
    fun `지금 아이에게 기록이 없으면 가져온 아이 이름과 목표를 받는다`() = runTest {
        // 1.3을 새로 깐 기기: '우리 아이'(10·5)만 있고 기록은 없다. 1.2 폰에서 만든 ZIP을 불러온다.
        val childId = currentChild()
        val fox = legacy(1, "The Little Fox", createdAt = 3_000, audio = "reading_1.m4a", photos = listOf("photo_1.jpg"), checked = true)
        val news = legacy(2, "Kids Times", createdAt = 4_000, audio = "reading_2.m4a")
        // reading_2.m4a는 ZIP에 없다.
        val zip = v1Zip(listOf(PROFILE), listOf(fox, news), mediaEntries(listOf(fox)))

        val report = import(zip)

        assertEquals(ImportReport(added = 2, skipped = 0, missingFiles = 1), report)
        val child = repository.getChildren().single()
        assertEquals(childId, child.id)
        assertEquals("지우", child.name)
        assertEquals(15, child.dailyGoalMin)
        assertEquals(4, child.weeklyGoalDays)
        assertEquals(2, repository.observeSessions(childId).first().size)

        // 기록이 생긴 뒤에는 가져온 아이의 이름과 목표를 받지 않는다.
        val other = LegacyProfile(id = 1, name = "민준", dailyGoalMin = 20, weeklyGoalDays = 7, createdAt = 9_000)
        val later = legacy(1, "Word Book", createdAt = 10_000, audio = null)
        assertEquals(1, import(v1Zip(listOf(other), listOf(later), emptyList())).added)
        val after = repository.getChildren().single()
        assertEquals("지우", after.name)
        assertEquals(15, after.dailyGoalMin)
        assertEquals(4, after.weeklyGoalDays)
    }

    @Test
    fun `가져온 기록은 모두 지금 아이에게 붙는다`() = runTest {
        // 지금 아이(설정이 가리키는 아이)에게는 기록이 하나 있다.
        val current = currentChild()
        repository.createSession(newSession(current, "The Little Fox", audioFile("fox.m4a")))
        // 먼저 만든 다른 아이도 있다(옮겨 온 1.2의 둘째 아이처럼). 만든 순서로는 이 아이가 첫 아이다.
        db.readingDao().insertChild(
            ChildEntity(id = "earlier-child", name = "첫째", dailyGoalMin = 10, weeklyGoalDays = 5, createdAt = 1, updatedAt = 1)
        )
        // 1.2 ZIP: 아이 둘과 주인 없는 기록. 이 기기의 어느 아이와도 id가 다르다.
        // 첫 기록은 이미 있는 책과 제목이 같다(대소문자만 다르다).
        val profiles = listOf(
            PROFILE,
            LegacyProfile(id = 2, name = "민준", dailyGoalMin = 20, weeklyGoalDays = 7, createdAt = 2_000)
        )
        val sessions = listOf(
            legacy(1, "the little fox", createdAt = 3_000, audio = "reading_1.m4a", profileId = 1),
            legacy(2, "Kids Times", createdAt = 4_000, audio = "reading_2.m4a", profileId = 2),
            legacy(3, "Word Book", createdAt = 5_000, audio = null, profileId = 99)
        )

        val report = import(v1Zip(profiles, sessions, mediaEntries(sessions)))

        assertEquals(ImportReport(added = 3, skipped = 0, missingFiles = 0), report)
        val mine = repository.observeSessions(current).first()
        assertEquals(4, mine.size)
        assertTrue(mine.all { it.childId == current })
        // 아이는 늘지 않고, 다른 아이에게 간 기록도 없다.
        assertEquals(setOf(current, "earlier-child"), repository.getChildren().map { it.id }.toSet())
        assertTrue(repository.observeSessions("earlier-child").first().isEmpty())
        // 같은 열쇠의 책은 지금 아이의 책을 쓴다. 가져온 'the little fox'도 'The Little Fox'로 보인다.
        assertEquals(2, mine.count { it.title == "The Little Fox" })
        // 지금 아이에게는 기록이 있었으므로 이름이 그대로다.
        assertEquals("우리 아이", repository.getChildren().single { it.id == current }.name)
    }

    /** 브리프의 이름은 `'../'가 든 항목은 풀지 않는다`이다. JVM 메서드 이름에는 '.'과 '/'를 쓸 수 없어 말로 풀었다. */
    @Test
    fun `상위 폴더로 빠져나가는 항목은 풀지 않는다`() = runTest {
        currentChild()
        // 임시 폴더 밖에 있는 파일. manifest의 파일 이름으로 이것을 읽어 가면 안 된다.
        File(context.cacheDir, "outside.m4a").writeBytes(OUTSIDE)
        File(context.cacheDir, "outside.jpg").writeBytes(OUTSIDE)
        val fox = legacy(1, "The Little Fox", createdAt = 3_000, audio = "fox.m4a", photos = listOf("page.jpg"))
        val sneaky = legacy(2, "Kids Times", createdAt = 4_000, audio = "../../outside.m4a", photos = listOf("../../outside.jpg"))
        val zip = v1Zip(
            profiles = listOf(PROFILE),
            sessions = listOf(fox, sneaky),
            media = mediaEntries(listOf(fox)) + listOf(
                "../escape.txt" to OUTSIDE,
                "audio/../../escape.m4a" to OUTSIDE,
                "photos/../../../escape.jpg" to OUTSIDE,
                "audio\\..\\..\\escape-backslash.m4a" to OUTSIDE
            )
        )

        val report = import(zip)

        // 경로를 벗어나는 항목은 어디에도 풀리지 않는다(임시 폴더는 캐시 폴더 안에 있다).
        assertFalse(File(context.cacheDir, "escape.txt").exists())
        assertFalse(File(context.cacheDir, "escape.m4a").exists())
        assertFalse(File(context.cacheDir.parentFile, "escape.jpg").exists())
        assertFalse(File(context.cacheDir, "escape-backslash.m4a").exists())
        // 보관 폴더에 들어온 것은 제대로 된 기록의 파일뿐이다. 임시 폴더 밖의 파일을 읽어 오지 않았다.
        assertEquals(setOf("fox.m4a"), audioNames())
        assertEquals(setOf("page.jpg"), photoNames())
        assertArrayEquals(contentOf("fox.m4a"), File(files.audioDir, "fox.m4a").readBytes())
        // 경로가 든 manifest 이름은 백업에 없는 파일로 세고, 기록에는 보관 폴더 안의 이름만 남긴다.
        assertEquals(ImportReport(added = 2, skipped = 0, missingFiles = 2), report)
        val stored = allSessions().single { it.title == "Kids Times" }
        val storedNames = listOfNotNull(stored.audioPath) + stored.photoPaths
        assertEquals(2, storedNames.size)
        assertTrue(storedNames.toString(), storedNames.all { '/' !in it && '\\' !in it && it != ".." })
    }

    // ---------------------------------------------------------------- 브리프 규칙을 더 고정하는 시험

    @Test
    fun `더 새로운 형식의 백업은 거절한다`() = runTest {
        val childId = currentChild()
        val zip = zipOf(
            listOf(
                ZipBackupManager.MANIFEST_NAME to """{"schemaVersion": 3, "sessions": []}""".toByteArray(),
                "audio/new.m4a" to contentOf("new.m4a")
            )
        )

        val error = runCatching { import(zip) }.exceptionOrNull()

        assertTrue(error.toString(), error is BackupException)
        assertEquals("더 새로운 버전에서 만든 백업이에요. 앱을 업데이트해 주세요.", error?.message)
        assertTrue(repository.observeSessions(childId).first().isEmpty())
        assertTrue(audioNames().isEmpty())
    }

    @Test
    fun `같은 이름의 파일이 있어도 덮어쓰지 않는다`() = runTest {
        // 다른 기기: take_1.m4a와 page_1.jpg를 쓰는 기록.
        val source = currentChild()
        val imported = repository.createSession(
            newSession(source, "From Other", audioFile("take_1.m4a", OTHER), listOf(photoFile("page_1.jpg", OTHER)))
        )
        val zip = export()
        // 이 기기: 같은 이름의 다른 파일을 쓰는 기록이 있다.
        newDevice()
        val mine = repository.createSession(
            newSession(currentChild(), "Mine", audioFile("take_1.m4a", MINE), listOf(photoFile("page_1.jpg", MINE)))
        )

        assertEquals(ImportReport(added = 1, skipped = 0, missingFiles = 0), import(zip))

        // 있던 파일과 그 기록은 그대로다.
        assertArrayEquals(MINE, File(files.audioDir, "take_1.m4a").readBytes())
        assertArrayEquals(MINE, File(files.photoDir, "page_1.jpg").readBytes())
        val mineAfter = repository.observeSession(mine).first()!!
        assertEquals("take_1.m4a", mineAfter.audioPath)
        assertEquals(listOf("page_1.jpg"), mineAfter.photoPaths)
        // 가져온 기록은 새 이름의 파일을 가리키고, 그 파일에 백업의 내용이 있다.
        val other = repository.observeSession(imported).first()!!
        assertNotEquals("take_1.m4a", other.audioPath)
        assertArrayEquals(OTHER, File(files.audioDir, other.audioPath!!).readBytes())
        val otherPhoto = other.photoPaths.single()
        assertNotEquals("page_1.jpg", otherPhoto)
        assertArrayEquals(OTHER, File(files.photoDir, otherPhoto).readBytes())
    }

    @Test
    fun `불러오기가 실패하면 이번에 복사한 파일만 지운다`() = runTest {
        // 다른 기기의 백업: take_1.m4a와 page_1.jpg를 쓰는 기록.
        val source = currentChild()
        repository.createSession(
            newSession(source, "From Other", audioFile("take_1.m4a", OTHER), listOf(photoFile("page_1.jpg", OTHER)))
        )
        val zip = export()
        // 이 기기: 같은 이름의 녹음이 이미 있다. 사진 폴더 자리에는 파일이 있어서 사진을 옮기다 실패한다.
        newDevice()
        val childId = currentChild()
        val mine = repository.createSession(newSession(childId, "Mine", audioFile("take_1.m4a", MINE)))
        val photoFolder = File(context.filesDir, FileStore.DIR_PHOTOS)
        photoFolder.deleteRecursively()
        photoFolder.writeBytes(MINE)
        try {
            val error = runCatching { import(zip) }.exceptionOrNull()

            assertTrue(error.toString(), error is IOException)
            // DB에는 아무것도 들어가지 않았다(한 트랜잭션).
            assertEquals(listOf(mine), repository.observeSessions(childId).first().map { it.id })
            // 녹음은 사진보다 먼저 옮기므로 새 이름으로 복사됐다가 지워졌다. 원래 있던 take_1.m4a는 그대로다.
            assertEquals(setOf("take_1.m4a"), audioNames())
            assertArrayEquals(MINE, File(files.audioDir, "take_1.m4a").readBytes())
        } finally {
            photoFolder.delete()
        }
    }

    @Test
    fun `이미 있는 기록에는 새 녹음 판을 더하고 지운 기록에는 붙이지 않는다`() = runTest {
        // 다른 기기: 기록 둘로 첫 ZIP을 만들고, 둘 다 다시 녹음해 둘째 ZIP을 만든다.
        val source = currentChild()
        val kept = repository.createSession(newSession(source, "Kept", audioFile("kept_1.m4a")))
        val gone = repository.createSession(newSession(source, "Gone", audioFile("gone_1.m4a")))
        val firstZip = export()
        repository.addRecordingVersion(kept, SavedAudio(fileName = audioFile("kept_2.m4a"), durationSec = 20))
        repository.addRecordingVersion(gone, SavedAudio(fileName = audioFile("gone_2.m4a"), durationSec = 20))
        val secondZip = export()
        // 이 기기: 첫 ZIP을 불러온 뒤 한 기록을 지운다.
        newDevice()
        currentChild()
        assertEquals(2, import(firstZip).added)
        assertEquals(DeleteResult.DELETED, repository.deleteSession(gone, byParent = true))

        val report = import(secondZip)

        // 있는 기록과 지운 기록을 따로 센다. 지운 기록은 되살리지 않았다고 알린다.
        assertEquals(ImportReport(added = 0, skipped = 1, missingFiles = 0, deletedSkipped = 1), report)
        assertEquals(
            "기록 0개를 더했어요. 이미 있던 1개는 건너뛰었어요. 지운 기록 1개는 되살리지 않았어요.",
            ZipBackupManager.importMessage(report)
        )
        // 있는 기록에는 새 판이 붙는다.
        val keptAfter = repository.observeSession(kept).first()!!
        assertEquals(2, keptAfter.recordingVersion)
        assertEquals("kept_2.m4a", keptAfter.audioPath)
        // 지운 기록은 지운 채로 두고, 그 새 판의 행과 파일은 들이지 않는다.
        assertNull(repository.observeSession(gone).first())
        assertEquals(listOf(1), versionsOf(gone))
        assertEquals(setOf("kept_1.m4a", "kept_2.m4a"), audioNames())
    }

    @Test
    fun `같은 파일을 쓰는 기록 쌍도 내보내고 불러온다`() = runTest {
        // 1.2에서 같은 ZIP을 두 번 불러와 생긴 쌍이 옮겨진 모양: 두 기록이 같은 소리·사진 파일을 쓴다.
        val original = legacy(1, "The Little Fox", createdAt = 3_000, audio = "reading_1.m4a", photos = listOf("photo_1.jpg"), checked = true)
        val copy = original.copy(id = 2, parentChecked = false, stickerType = "NONE", parentNote = null, checkedAt = null)
        audioFile("reading_1.m4a")
        photoFile("photo_1.jpg")
        assertEquals(ImportCounts(added = 2, skipped = 0), repository.importLegacy(listOf(PROFILE), listOf(original, copy)))
        val zip = export()

        newDevice()
        assertEquals(ImportReport(added = 2, skipped = 0, missingFiles = 0), import(zip))

        // 파일은 ZIP에 한 번만 담기고 한 번만 복사되어, 두 기록이 같이 쓴다.
        assertEquals(setOf("reading_1.m4a"), audioNames())
        assertEquals(setOf("photo_1.jpg"), photoNames())
        val sessions = allSessions()
        assertEquals(2, sessions.size)
        assertTrue(sessions.all { it.audioPath == "reading_1.m4a" && it.photoPaths == listOf("photo_1.jpg") })
    }

    @Test
    fun `불러오기를 마치면 더한 수와 건너뛴 수를 알린다`() {
        assertEquals(
            "기록 3개를 더했어요. 이미 있던 2개는 건너뛰었어요.",
            ZipBackupManager.importMessage(ImportReport(added = 3, skipped = 2, missingFiles = 0))
        )
        assertEquals(
            "기록 0개를 더했어요. 이미 있던 4개는 건너뛰었어요. 파일 1개는 찾지 못했어요.",
            ZipBackupManager.importMessage(ImportReport(added = 0, skipped = 4, missingFiles = 1))
        )
        assertEquals(
            "기록 2개를 더했어요. 이미 있던 0개는 건너뛰었어요. 지운 기록 3개는 되살리지 않았어요. 파일 1개는 찾지 못했어요.",
            ZipBackupManager.importMessage(ImportReport(added = 2, skipped = 0, missingFiles = 1, deletedSkipped = 3))
        )
    }

    // ---------------------------------------------------------------- 도우미

    /** 빈 DB를 열고 그 DB를 쓰는 저장소와 백업을 만든다. */
    private fun openDatabase() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ReadingRepository(db, files)
        backup = ZipBackupManager(context, repository, files, settings)
    }

    /** 다른 기기로 옮겨 간다. DB를 새로 열고 보관 폴더를 비운다. 설정의 지금 아이는 이 기기에 없는 아이를 가리킨다. */
    private fun newDevice() {
        db.close()
        clearFolders()
        openDatabase()
    }

    private fun clearFolders() {
        files.audioDir.listFiles()?.forEach { it.delete() }
        files.photoDir.listFiles()?.forEach { it.delete() }
    }

    /** 지금 아이를 정해 두고 그 id를 돌려준다. 아이가 없으면 '우리 아이'를 만든다. */
    private suspend fun currentChild(): String =
        repository.ensureDefaultChild().also { settings.setActiveChild(it) }

    private suspend fun export(): ByteArray =
        ByteArrayOutputStream().also { backup.writeBackup(it) }.toByteArray()

    private suspend fun import(zip: ByteArray): ImportReport = backup.readBackup(ByteArrayInputStream(zip))

    /** 모든 아이의 기록을 id 순서로. */
    private suspend fun allSessions(): List<ReadingSession> =
        repository.getChildren().flatMap { repository.observeSessions(it.id).first() }.sortedBy { it.id }

    private fun audioNames(): Set<String> = files.audioDir.list()?.toSet().orEmpty()

    private fun photoNames(): Set<String> = files.photoDir.list()?.toSet().orEmpty()

    /** 파일마다 다른 내용. */
    private fun contentOf(name: String): ByteArray = "content of $name".toByteArray()

    /** 녹음 보관 폴더에 진짜 파일을 만들고 그 이름을 돌려준다. */
    private fun audioFile(name: String, content: ByteArray = contentOf(name)): String {
        File(files.audioDir, name).writeBytes(content)
        return name
    }

    /** 사진 보관 폴더에 진짜 파일을 만들고 그 이름을 돌려준다. */
    private fun photoFile(name: String, content: ByteArray = contentOf(name)): String {
        File(files.photoDir, name).writeBytes(content)
        return name
    }

    private fun newSession(childId: String, title: String, audioName: String, photoNames: List<String> = emptyList()) =
        NewSession(
            childId = childId,
            date = "2026-12-07",
            category = ReadingCategory.BOOK,
            title = title,
            audio = SavedAudio(fileName = audioName, durationSec = 30),
            photoNames = photoNames,
            extractedText = null
        )

    /** 1.2 DB의 기록 한 줄. 확인된 기록은 STAR와 메모를 가진다. */
    private fun legacy(
        id: Long,
        title: String,
        createdAt: Long,
        audio: String?,
        photos: List<String> = emptyList(),
        checked: Boolean = false,
        profileId: Long = PROFILE.id
    ) = LegacySession(
        id = id,
        profileId = profileId,
        date = "2026-11-01",
        category = "BOOK",
        title = title,
        audioPath = audio,
        durationSec = 30,
        photoPaths = photos,
        extractedText = null,
        parentChecked = checked,
        stickerType = if (checked) "STAR" else "NONE",
        parentNote = if (checked) "잘했어" else null,
        checkedAt = if (checked) createdAt + 1_000 else null,
        selfRating = 0,
        createdAt = createdAt,
        updatedAt = createdAt
    )

    /**
     * 1.2가 만들던 v1 ZIP. manifest는 1.2의 JSON 모양 그대로다(기록에 id가 없고, 종류는 코드, 아이는 Long 번호).
     * 녹음·사진은 [media]로 받은 항목 그대로 넣는다.
     */
    private fun v1Zip(
        profiles: List<LegacyProfile>,
        sessions: List<LegacySession>,
        media: List<Pair<String, ByteArray>>
    ): ByteArray {
        val manifest = buildJsonObject {
            put("schemaVersion", 1)
            put("appVersion", "1.2.0")
            put("exportedAt", 20_000L)
            putJsonArray("profiles") {
                profiles.forEach { profile ->
                    addJsonObject {
                        put("id", profile.id)
                        put("name", profile.name)
                        put("dailyGoalMin", profile.dailyGoalMin)
                        put("weeklyGoalDays", profile.weeklyGoalDays)
                        put("createdAt", profile.createdAt)
                    }
                }
            }
            putJsonArray("sessions") {
                sessions.forEach { session ->
                    addJsonObject {
                        put("profileId", session.profileId)
                        put("date", session.date)
                        put("category", session.category)
                        put("title", session.title)
                        put("audioFile", session.audioPath)
                        put("durationSec", session.durationSec)
                        putJsonArray("photoFiles") { session.photoPaths.forEach { add(it) } }
                        put("extractedText", session.extractedText)
                        put("parentChecked", session.parentChecked)
                        put("stickerType", session.stickerType)
                        put("parentNote", session.parentNote)
                        put("checkedAt", session.checkedAt)
                        put("selfRating", session.selfRating)
                        put("createdAt", session.createdAt)
                        put("updatedAt", session.updatedAt)
                    }
                }
            }
        }
        return zipOf(listOf(ZipBackupManager.MANIFEST_NAME to manifest.toString().toByteArray()) + media)
    }

    /** 기록들이 가리키는 녹음·사진의 ZIP 항목. 내용은 [contentOf]라서 [audioFile]·[photoFile]로 만든 파일과 같다. */
    private fun mediaEntries(sessions: List<LegacySession>): List<Pair<String, ByteArray>> =
        sessions
            .flatMap { session ->
                listOfNotNull(session.audioPath).map { "audio/$it" to contentOf(it) } +
                    session.photoPaths.map { "photos/$it" to contentOf(it) }
            }
            .distinctBy { it.first }

    private fun zipOf(entries: List<Pair<String, ByteArray>>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    /** 기록의 모든 녹음 판 행(지운 판 포함)을 판 번호 순서로. */
    private suspend fun recordingsOf(sessionId: String): List<RecordingEntity> =
        db.readingDao().getBundle(sessionId)!!.recordings.sortedBy { it.version }

    /** 기록의 모든 확인 행(지운 확인 포함). */
    private suspend fun reviewsOf(sessionId: String): List<ReviewEntity> =
        db.readingDao().getBundle(sessionId)!!.reviews

    /** 기록(지운 기록이어도)의 녹음 판 번호들. 지운 기록은 저장소 API로 읽을 수 없어 표를 직접 읽는다. */
    private fun versionsOf(sessionId: String): List<Int> =
        db.openHelper.readableDatabase
            .query("SELECT version FROM recordings WHERE sessionId = ? ORDER BY version", arrayOf<Any?>(sessionId))
            .use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getInt(0)) } }

    private companion object {
        val PROFILE = LegacyProfile(id = 1, name = "지우", dailyGoalMin = 15, weeklyGoalDays = 4, createdAt = 1_000)
        val OTHER = "다른 기기의 내용".toByteArray()
        val MINE = "이 기기의 내용".toByteArray()
        val OUTSIDE = "임시 폴더 밖의 내용".toByteArray()
    }
}
