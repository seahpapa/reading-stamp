package com.syntaxerror.readingstamp.ui.screens.home

import android.Manifest
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.syntaxerror.readingstamp.data.local.AppDatabase
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import com.syntaxerror.readingstamp.media.OcrTextExtractor
import com.syntaxerror.readingstamp.media.recording.RecorderHub
import com.syntaxerror.readingstamp.media.recording.RecorderTestApp
import com.syntaxerror.readingstamp.media.recording.RecordingPhase
import com.syntaxerror.readingstamp.media.recording.Take
import com.syntaxerror.readingstamp.media.recording.TakeDraft
import com.syntaxerror.readingstamp.media.recording.TakePurpose
import com.syntaxerror.readingstamp.media.recording.TakeStore
import com.syntaxerror.readingstamp.media.recording.adtsFrames
import com.syntaxerror.readingstamp.media.recording.awaitValueOnMain
import com.syntaxerror.readingstamp.util.FileStore
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 오늘 읽기 화면 ViewModel이 녹음 묶음의 초안(제목·사진·문장)을 지키는지 본다(Robolectric, 메모리 DB, 진짜 녹음 허브).
 * 마이크는 쓰지 않는다. 녹음은 미리 써 둔 ADTS 조각을 허브가 여는 '저장 안 된 녹음'으로만 만든다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = RecorderTestApp::class)
class HomeViewModelTest {

    private lateinit var app: RecorderTestApp
    private lateinit var db: AppDatabase
    private lateinit var files: FileStore
    private lateinit var settings: SettingsRepository
    private lateinit var repository: ReadingRepository
    private lateinit var takes: TakeStore
    private lateinit var hub: RecorderHub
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
        val childId = runBlocking { repository.ensureDefaultChild() }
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
    fun `되살린 녹음을 여는 사이 누른 빨간 단추는 그 녹음의 제목과 사진을 덮지 않는다`() {
        // 앱이 죽기 전의 오늘 읽기 녹음. 제목과 사진이 녹음 묶음에 남아 있다.
        val recovered = recordedTake(TakeDraft(title = "Kids Times", photoNames = listOf("photo_1.jpg")))
        // 허브의 일꾼을 잠깐 붙잡는다. 저장하려고 녹음을 둔 다른 묶음이 있어 허브가 켜질 때 기록을 묻는데, 그 답이 늦다.
        committedTake("reading_1.aac")
        val answer = CountDownLatch(1)
        startHub(liveAudio = { answer.await(); emptySet() })
        val viewModel = homeViewModel()

        // [저장하기]로 되살린 녹음을 여는 중(허브가 결과를 기다린다)에 아이가 빨간 단추를 누른다. 허브는 이 시작을 받지 않는다.
        hub.openRecovered(recovered.id)
        viewModel.startRecording()
        answer.countDown()

        // 되살린 녹음이 열리면 화면은 그 녹음의 제목과 사진을 보이고, 녹음 묶음의 초안도 그대로다.
        val draft = awaitValueOnMain { viewModel.uiState.value.draft.takeIf { it.title.text == "Kids Times" } }
        assertEquals(listOf("photo_1.jpg"), draft.photoNames)
        assertEquals("Kids Times", takes.load(recovered.id)?.draft?.title)
        assertEquals(listOf("photo_1.jpg"), takes.load(recovered.id)?.draft?.photoNames)
    }

    @Test
    fun `도장 창이 떠 있는 사이 되살린 녹음이 붙으면 도장을 찍어도 그 녹음의 초안을 비우지 않는다`() {
        startHub()
        val viewModel = homeViewModel()
        awaitValueOnMain { viewModel.uiState.value.childId }
        // 오늘 읽기를 녹음해 저장했다. 도장·별점 창이 떠 있다.
        val first = recordedTake(TakeDraft(title = "The Little Fox"))
        hub.openRecovered(first.id)
        awaitValueOnMain {
            viewModel.uiState.value.takeIf { it.title == "The Little Fox" && hub.state.value.phase == RecordingPhase.STOPPED }
        }
        viewModel.saveRecording()
        awaitValueOnMain { viewModel.uiState.value.justSavedId }

        // 그 사이 앱이 죽기 전의 다른 녹음을 [저장하기]로 열었다. 화면은 그 녹음의 제목과 사진을 보인다.
        val second = recordedTake(TakeDraft(title = "Kids Times", photoNames = listOf("photo_2.jpg")))
        hub.openRecovered(second.id)
        awaitValueOnMain { viewModel.uiState.value.draft.takeIf { it.title.text == "Kids Times" } }

        // 아이가 도장 창의 [나중에]를 누른다.
        viewModel.completeSave(0)
        val done = awaitValueOnMain { viewModel.uiState.value.takeIf { it.justSavedId == null } }

        // 저장한 기록의 초안만 비운다. 되살린 녹음의 제목과 사진은 화면에도, 녹음 묶음에도 남는다.
        assertEquals("Kids Times", done.title)
        assertEquals(listOf("photo_2.jpg"), done.photoNames)
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Kids Times", takes.load(second.id)?.draft?.title)
        assertEquals(listOf("photo_2.jpg"), takes.load(second.id)?.draft?.photoNames)
    }

    @Test
    fun `저장하고 도장을 찍으면 그 기록의 초안을 비우고 종류는 남긴다`() {
        startHub()
        val viewModel = homeViewModel()
        awaitValueOnMain { viewModel.uiState.value.childId }
        val take = recordedTake(TakeDraft(title = "Kids Times", category = "NEWS"))
        hub.openRecovered(take.id)
        awaitValueOnMain {
            viewModel.uiState.value.takeIf { it.title == "Kids Times" && hub.state.value.phase == RecordingPhase.STOPPED }
        }
        viewModel.saveRecording()
        awaitValueOnMain { viewModel.uiState.value.justSavedId }

        viewModel.completeSave(2)

        val done = awaitValueOnMain { viewModel.uiState.value.takeIf { it.justSavedId == null } }
        assertEquals("", done.title)
        assertEquals(ReadingCategory.NEWS, done.category)
        assertEquals("오늘의 리딩을 저장했어요. 부모님 확인을 기다려요.", done.message)
    }

    /** 앱이 켜질 때처럼 허브를 만든다. [liveAudio]는 지워지지 않은 녹음 판(기록)이 가리키는 녹음 파일 이름을 묻는 답이다. */
    private fun startHub(liveAudio: suspend () -> Set<String> = { emptySet() }) {
        hub = RecorderHub(app, takes, liveAudioNames = liveAudio)
        app.recorder = hub
    }

    private fun homeViewModel(): HomeViewModel = ViewModelProvider(
        viewModels,
        viewModelFactory {
            initializer {
                HomeViewModel(
                    repository = repository,
                    settingsRepository = settings,
                    files = files,
                    appContext = app,
                    ocr = OcrTextExtractor(app),
                    recorder = hub,
                    savedState = SavedStateHandle()
                )
            }
        }
    )[HomeViewModel::class.java]

    /** 200프레임을 녹음하고 앱이 죽어 디스크에 남은 오늘 읽기 녹음 묶음. */
    private fun recordedTake(draft: TakeDraft): Take {
        val take = takes.create(TakePurpose.NEW_SESSION, null, draft)
        val (_, segment) = takes.newSegment(take)!!
        segment.writeBytes(adtsFrames(200))
        return take
    }

    /** 녹음을 마치고 녹음 보관 폴더에 [audioName]으로 둔 묶음(기록을 만들기 전 단계까지 한 것). */
    private fun committedTake(audioName: String): Take {
        val take = recordedTake(TakeDraft(title = audioName))
        val merged = takes.finalize(takes.load(take.id)!!)!!
        files.audioDir.mkdirs()
        merged.copyTo(File(files.audioDir, audioName))
        takes.update(take.id) { it.copy(committedAudio = audioName) }
        return take
    }
}
