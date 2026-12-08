package com.syntaxerror.readingstamp.ui.parent

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.syntaxerror.readingstamp.data.local.AppDatabase
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import com.syntaxerror.readingstamp.security.ParentLock
import com.syntaxerror.readingstamp.security.RecoveryResult
import com.syntaxerror.readingstamp.util.FileStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 처음 시작 줄기(부모 PIN → 복구 코드 → 아이 등록) 시험. Robolectric, 메모리 DB, 메모리 PIN 저장소.
 *
 * viewModelScope는 Dispatchers.Main을 쓰므로 시험 디스패처로 바꾼다. PIN 계산과 DB는 진짜 백그라운드 스레드에서 돈다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PinSetupViewModelTest {

    private lateinit var db: AppDatabase
    private lateinit var settings: SettingsRepository
    private lateinit var repository: ReadingRepository
    private val parentLock = ParentLock(MemoryLockStorage(), FollowingLockClock { 0L })
    private val viewModels = ViewModelStore()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settings = SettingsRepository(context)
        repository = ReadingRepository(db, FileStore(context))
    }

    @After
    fun tearDown() {
        viewModels.clear()
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `두 번 넣은 PIN이 다르면 PIN을 만들지 않는다`() = runTest {
        val viewModel = setupViewModel()
        val start = viewModel.uiState.first { it.step != PinSetupStep.Checking }
        assertEquals(PinSetupStep.CreatePin, start.step)

        viewModel.createPin("1234", "1243")

        assertEquals("두 번 넣은 PIN이 달라요", viewModel.uiState.value.error)
        assertEquals(PinSetupStep.CreatePin, viewModel.uiState.value.step)
        assertFalse(parentLock.isPinSet())
    }

    @Test
    fun `PIN을 만들면 복구 코드를 보이고 지금 아이 값으로 채운 아이 등록을 거쳐 끝난다`() = runTest {
        // 1.2에서 올린 기기: 아이 '지우'(하루 15분, 주 4회)가 이미 있다.
        val childId = repository.ensureDefaultChild()
        settings.setActiveChild(childId)
        repository.saveChild(
            repository.getChildren().single().copy(name = "지우", dailyGoalMin = 15, weeklyGoalDays = 4)
        )
        val viewModel = setupViewModel()
        viewModel.uiState.first { it.step != PinSetupStep.Checking }

        viewModel.createPin("1234", "1234")
        val shown = viewModel.uiState.first { it.step is PinSetupStep.ShowRecoveryCode }
            .step as PinSetupStep.ShowRecoveryCode
        assertTrue(parentLock.isPinSet())
        assertEquals(8, shown.code.length)

        viewModel.recoveryCodeWritten()
        val filled = viewModel.uiState.first { it.step == PinSetupStep.RegisterChild && it.child != null }
        assertEquals("지우", filled.name)
        assertEquals(15, filled.dailyGoalMin)
        assertEquals(4, filled.weeklyGoalDays)

        viewModel.updateName("하린")
        viewModel.setDailyGoal(20)
        viewModel.setWeeklyGoal(6)
        viewModel.finish()
        viewModel.uiState.first { it.step == PinSetupStep.Done }

        val saved = repository.getChildren().single()
        assertEquals("하린", saved.name)
        assertEquals(20, saved.dailyGoalMin)
        assertEquals(6, saved.weeklyGoalDays)
        // 보여 준 코드가 진짜 복구 코드다.
        assertTrue(parentLock.resetWithRecovery(shown.code, "5678") is RecoveryResult.Ok)
    }

    @Test
    fun `PIN이 이미 있으면 처음 시작 줄기를 건너뛴다`() = runTest {
        parentLock.createPin("1234")

        val viewModel = setupViewModel()

        assertEquals(PinSetupStep.Done, viewModel.uiState.first { it.step != PinSetupStep.Checking }.step)
    }

    private fun setupViewModel(): PinSetupViewModel = ViewModelProvider(
        viewModels,
        PinSetupViewModel.factory(parentLock, repository, settings)
    )[PinSetupViewModel::class.java]
}
