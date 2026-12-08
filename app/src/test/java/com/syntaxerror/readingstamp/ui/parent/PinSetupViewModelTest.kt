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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 처음 시작 줄기(부모 PIN → 복구 코드 → 아이 등록) 시험. Robolectric, 메모리 DB, 메모리 PIN 저장소.
 * 부모 문이 꺼진 판(`parentGate = false`)은 PIN 없이 아이 등록만 한다.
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

    @Test
    fun `부모 문이 꺼져 있으면 PIN 없이 바로 아이 등록으로 시작한다`() = runTest {
        // 1.2에서 올린 기기처럼 아이 '지우'(하루 15분, 주 4회)가 이미 있다.
        val childId = repository.ensureDefaultChild()
        settings.setActiveChild(childId)
        repository.saveChild(
            repository.getChildren().single().copy(name = "지우", dailyGoalMin = 15, weeklyGoalDays = 4)
        )

        val viewModel = setupViewModel(parentGate = false)

        val start = viewModel.uiState.first { it.step != PinSetupStep.Checking }
        assertEquals(PinSetupStep.RegisterChild, start.step)
        val filled = viewModel.uiState.first { it.child != null }
        assertEquals("지우", filled.name)
        assertEquals(15, filled.dailyGoalMin)
        assertEquals(4, filled.weeklyGoalDays)
        assertFalse(parentLock.isPinSet())
        // 끝 표시는 아이 등록을 마칠 때 한다. 등록 화면이 뜬 것만으로는 하지 않는다.
        assertFalse(settings.current().familySetupDone)
    }

    @Test
    fun `아이 등록을 마치면 다시 켜도 등록 화면이 나오지 않는다`() = runTest {
        val viewModel = setupViewModel(parentGate = false)
        viewModel.uiState.first { it.step == PinSetupStep.RegisterChild && it.child != null }

        viewModel.updateName("하린")
        viewModel.finish()
        viewModel.uiState.first { it.step == PinSetupStep.Done }

        assertEquals("하린", repository.getChildren().single().name)
        assertTrue(settings.current().familySetupDone)
        // 앱을 다시 켠다: 새 ViewModelStore로 만든 새 ViewModel은 곧바로 끝난 것으로 본다.
        val relaunched = ViewModelStore()
        val again = setupViewModel(parentGate = false, store = relaunched)
        assertEquals(PinSetupStep.Done, again.uiState.first { it.step != PinSetupStep.Checking }.step)
        relaunched.clear()
    }

    @Test
    fun `PIN이 이미 있는 기기는 부모 문이 꺼져도 시작 줄기를 건너뛴다`() = runTest {
        // 1.3.0에서 올린 기기: PIN이 이미 있다(그 기기는 시작 줄기를 이미 지났다).
        parentLock.createPin("1234")

        val viewModel = setupViewModel(parentGate = false)

        assertEquals(PinSetupStep.Done, viewModel.uiState.first { it.step != PinSetupStep.Checking }.step)
    }

    @Test
    fun `부모 문이 켜져 있으면 옛 판처럼 PIN 만들기부터 시작한다`() = runTest {
        // 부모 문이 꺼진 판에서 아이 등록을 마친 기기라도, 문을 켜면 PIN이 없으니 PIN 만들기부터다.
        settings.markFamilySetupDone()

        val viewModel = setupViewModel(parentGate = true)

        val start = viewModel.uiState.first { it.step != PinSetupStep.Checking }
        assertEquals(PinSetupStep.CreatePin, start.step)
        assertNull(start.child)
        assertFalse(parentLock.isPinSet())
    }

    @Test
    fun `아이를 못 불러와 저장 없이 끝내도 다시 켜면 등록 화면이 나오지 않는다`() = runTest {
        // 아이를 만들 수 없는 DB: 기본 아이를 넣는 순간 실패한다.
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER block_child_insert BEFORE INSERT ON children BEGIN SELECT RAISE(ABORT, '시험'); END"
        )
        val viewModel = setupViewModel(parentGate = false)
        val failed = viewModel.uiState.first { it.step == PinSetupStep.RegisterChild && it.error != null }
        assertNull(failed.child)

        viewModel.finish()
        viewModel.uiState.first { it.step == PinSetupStep.Done }

        assertTrue(settings.current().familySetupDone)
        val relaunched = ViewModelStore()
        val again = setupViewModel(parentGate = false, store = relaunched)
        assertEquals(PinSetupStep.Done, again.uiState.first { it.step != PinSetupStep.Checking }.step)
        relaunched.clear()
    }

    @Test
    fun `아이를 저장하지 못해 등록 화면에 머무는 동안은 끝 표시를 하지 않는다`() = runTest {
        settings.setActiveChild(repository.ensureDefaultChild())
        val viewModel = setupViewModel(parentGate = false)
        viewModel.uiState.first { it.step == PinSetupStep.RegisterChild && it.child != null }
        // 아이를 고치는 순간 실패하는 DB.
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER block_child_update BEFORE UPDATE ON children BEGIN SELECT RAISE(ABORT, '시험'); END"
        )

        viewModel.finish()
        val failed = viewModel.uiState.first { !it.busy && it.error != null }

        assertEquals(PinSetupStep.RegisterChild, failed.step)
        assertFalse(settings.current().familySetupDone)
    }

    private fun setupViewModel(
        parentGate: Boolean = true,
        store: ViewModelStore = viewModels
    ): PinSetupViewModel = ViewModelProvider(
        store,
        PinSetupViewModel.factory(parentLock, repository, settings, parentGate)
    )[PinSetupViewModel::class.java]
}
