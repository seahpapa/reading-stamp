package com.syntaxerror.readingstamp.ui.screens.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.syntaxerror.readingstamp.data.local.AppDatabase
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import com.syntaxerror.readingstamp.util.FileStore
import com.syntaxerror.readingstamp.util.ZipBackupManager
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 설정 화면 ViewModel 시험(Robolectric, 메모리 DB).
 *
 * viewModelScope는 Dispatchers.Main을 쓰므로 시험 디스패처로 바꾼다. ViewModel은 [ViewModelStore]에 두고 시험이
 * 끝나면 지워서(onCleared) 그 안의 수집도 멈춘다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SettingsViewModelTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var files: FileStore
    private lateinit var settings: SettingsRepository
    private lateinit var repository: ReadingRepository
    private val viewModels = ViewModelStore()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        files = FileStore(context)
        settings = SettingsRepository(context)
        repository = ReadingRepository(db, files)
    }

    @After
    fun tearDown() {
        viewModels.clear()
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `불러오기가 아이 이름과 목표를 바꾸면 입력칸도 바뀌고 저장해도 남는다`() = runTest {
        // 1.3을 새로 깐 기기: '우리 아이'(10·5)만 있고 기록은 없다. 설정 화면을 연다.
        val childId = repository.ensureDefaultChild()
        settings.setActiveChild(childId)
        val viewModel = settingsViewModel()
        viewModel.uiState.first { it.profile != null }

        // 1.2 폰에서 만든 ZIP(지우 15·4)을 골라 확인 창에서 [불러오기]를 누른다.
        viewModel.requestImport(Uri.fromFile(oldPhoneZip()))
        viewModel.confirmImport()
        val done = viewModel.uiState.first { !it.isBusy && it.message != null }

        // 지금 아이가 가져온 이름·목표를 받았으므로, 카드와 프로필 창이 쓰는 입력칸도 그 값이다.
        assertEquals("기록 1개를 더했어요. 이미 있던 0개는 건너뛰었어요.", done.message)
        assertEquals("지우", done.name)
        assertEquals(15, done.dailyGoalMin)
        assertEquals(4, done.weeklyGoalDays)

        // 프로필 창을 열어 그대로 [저장]을 눌러도 가져온 값이 남는다.
        viewModel.consumeMessage()
        viewModel.saveProfile()
        viewModel.uiState.first { it.message != null }
        val child = repository.getChildren().single()
        assertEquals("지우", child.name)
        assertEquals(15, child.dailyGoalMin)
        assertEquals(4, child.weeklyGoalDays)
    }

    private fun settingsViewModel(): SettingsViewModel = ViewModelProvider(
        viewModels,
        SettingsViewModel.factory(
            repository = repository,
            settingsRepository = settings,
            backupManager = ZipBackupManager(context, repository, files, settings),
            appContext = context
        )
    )[SettingsViewModel::class.java]

    /** 1.2 폰에서 만든 백업 ZIP: 아이 '지우'(15·4)와 녹음 없는 기록 하나. manifest는 1.2의 JSON 모양이다. */
    private fun oldPhoneZip(): File {
        val manifest = """
            {"schemaVersion": 1, "appVersion": "1.2.0", "exportedAt": 20000,
             "profiles": [{"id": 1, "name": "지우", "dailyGoalMin": 15, "weeklyGoalDays": 4, "createdAt": 1000}],
             "sessions": [{"profileId": 1, "date": "2026-11-01", "category": "BOOK", "title": "The Little Fox",
                           "createdAt": 3000, "updatedAt": 3000}]}
        """.trimIndent()
        val file = File(context.cacheDir, "old-phone.zip")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry(ZipBackupManager.MANIFEST_NAME))
            zip.write(manifest.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        return file
    }
}
