package com.syntaxerror.readingstamp.ui.screens.detail

import android.Manifest
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.syntaxerror.readingstamp.data.local.AppDatabase
import com.syntaxerror.readingstamp.data.model.NewSession
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.ReadingSession
import com.syntaxerror.readingstamp.data.model.SavedAudio
import com.syntaxerror.readingstamp.data.model.StickerType
import com.syntaxerror.readingstamp.data.model.toDbDate
import com.syntaxerror.readingstamp.data.repository.DeleteResult
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import com.syntaxerror.readingstamp.media.recording.RecorderHub
import com.syntaxerror.readingstamp.media.recording.RecorderTestApp
import com.syntaxerror.readingstamp.media.recording.RecordingPhase
import com.syntaxerror.readingstamp.media.recording.Take
import com.syntaxerror.readingstamp.media.recording.TakeDraft
import com.syntaxerror.readingstamp.media.recording.TakePurpose
import com.syntaxerror.readingstamp.media.recording.TakeStore
import com.syntaxerror.readingstamp.media.recording.adtsFrames
import com.syntaxerror.readingstamp.media.recording.awaitValue
import com.syntaxerror.readingstamp.media.recording.awaitValueOnMain
import com.syntaxerror.readingstamp.util.FileStore
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 기록 상세의 '녹음 다시 올리기' 저장(Robolectric, 메모리 DB, 진짜 녹음 허브). 다시 녹음하는 사이 부모님이 그 기록을
 * 확인했거나 지웠어도 아이의 녹음은 버리지 않고 오늘 새 기록으로 남는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = RecorderTestApp::class)
class DetailViewModelTest {

    private lateinit var app: RecorderTestApp
    private lateinit var db: AppDatabase
    private lateinit var files: FileStore
    private lateinit var settings: SettingsRepository
    private lateinit var repository: ReadingRepository
    private lateinit var takes: TakeStore
    private lateinit var hub: RecorderHub
    private lateinit var childId: String
    private val viewModels = ViewModelStore()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        files = FileStore(app)
        settings = SettingsRepository(app)
        repository = ReadingRepository(db, files)
        takes = TakeStore(File(app.filesDir, "takes"))
        hub = RecorderHub(app, takes, liveAudioNames = { emptySet() })
        app.recorder = hub
        childId = runBlocking { repository.ensureDefaultChild() }
        settings.setActiveChild(childId)
    }

    @After
    fun tearDown() {
        viewModels.clear()
        db.close()
        File(app.filesDir, "takes").deleteRecursively()
        files.audioDir.deleteRecursively()
    }

    @Test
    fun `다시 녹음하는 사이 부모님이 확인한 기록에 저장하면 녹음을 지우지 않고 오늘 새 기록으로 저장한다`() {
        val original = createSession("Kids Times", ReadingCategory.NEWS, "orig.aac")
        val viewModel = detailViewModel(original)
        awaitValueOnMain { viewModel.uiState.value.session }
        // 아이가 이 기록에 다시 녹음하고 멈췄다(미리 듣기).
        val take = stoppedRerecord(original, TakeDraft(title = "Kids Times", category = "NEWS"))
        // 그 사이 부모님이 이 기록을 확인했다.
        runBlocking { repository.saveReview(original, StickerType.STAR, "잘했어") }

        viewModel.saveRerecord()

        assertEquals("확인된 기록이라 새 기록으로 저장했어요", awaitValueOnMain { viewModel.uiState.value.message })
        val sessions = sessions()
        val added = sessions.single { it.id != original }
        assertEquals("Kids Times", added.title)
        assertEquals(ReadingCategory.NEWS, added.category)
        assertEquals(LocalDate.now().toDbDate(), added.date)
        assertNotNull(files.resolveAudio(added.audioPath))
        // 확인된 기록은 그대로다(판 1, 확인됨, 원래 녹음).
        val kept = sessions.single { it.id == original }
        assertTrue(kept.parentChecked)
        assertEquals(1, kept.recordingVersion)
        assertEquals("orig.aac", kept.audioPath)
        // 녹음 묶음은 새 기록이 녹음을 가리킨 뒤에 지운다.
        awaitValue { takes.dirOf(take.id).exists().not().takeIf { it } }
        assertEquals(RecordingPhase.IDLE, hub.state.value.phase)
    }

    @Test
    fun `지워진 기록에 다시 녹음한 것을 저장하면 그 녹음의 제목으로 오늘 새 기록이 된다`() {
        val original = createSession("The Little Fox", ReadingCategory.BOOK, "fox.aac")
        // 다시 녹음하다 앱이 죽었고, 그 사이 부모님이 기록을 지웠다. 다시 켜서 [저장하기]로 그 녹음을 열었다.
        val take = stoppedRerecord(original, TakeDraft(title = "The Little Fox", category = "BOOK"))
        assertEquals(DeleteResult.DELETED, runBlocking { repository.deleteSession(original, byParent = true) })
        val viewModel = detailViewModel(original)
        awaitValueOnMain { viewModel.uiState.value.takeIf { !it.isLoading } }

        viewModel.saveRerecord()

        assertEquals("기록이 지워져서 새 기록으로 저장했어요", awaitValueOnMain { viewModel.uiState.value.message })
        val added = sessions().single()
        assertEquals("The Little Fox", added.title)
        assertEquals(ReadingCategory.BOOK, added.category)
        assertEquals(LocalDate.now().toDbDate(), added.date)
        assertNotNull(files.resolveAudio(added.audioPath))
        awaitValue { takes.dirOf(take.id).exists().not().takeIf { it } }
    }

    private fun detailViewModel(sessionId: String): DetailViewModel = ViewModelProvider(
        viewModels,
        DetailViewModel.factory(repository, sessionId, app, hub, settings)
    )[DetailViewModel::class.java]

    private fun createSession(title: String, category: ReadingCategory, audioName: String): String {
        files.audioDir.mkdirs()
        File(files.audioDir, audioName).writeBytes(adtsFrames(50))
        return runBlocking {
            repository.createSession(
                NewSession(
                    childId = childId,
                    date = "2026-12-01",
                    category = category,
                    title = title,
                    audio = SavedAudio(fileName = audioName, durationSec = 30),
                    photoNames = emptyList(),
                    extractedText = null
                )
            )
        }
    }

    /** 기록 [sessionId]에 다시 녹음하고 멈춘 녹음(미리 듣기). 허브가 그 녹음을 쥐고 있다. */
    private fun stoppedRerecord(sessionId: String, draft: TakeDraft): Take {
        val take = takes.create(TakePurpose.RERECORD, sessionId, draft)
        val (_, segment) = takes.newSegment(take)!!
        segment.writeBytes(adtsFrames(200))
        hub.openRecovered(take.id)
        awaitValueOnMain { hub.state.value.takeIf { it.phase == RecordingPhase.STOPPED && it.takeId == take.id } }
        return take
    }

    private fun sessions(): List<ReadingSession> = runBlocking { repository.observeSessions(childId).first() }
}
