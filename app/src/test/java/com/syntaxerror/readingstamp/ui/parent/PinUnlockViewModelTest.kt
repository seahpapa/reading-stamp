package com.syntaxerror.readingstamp.ui.parent

import com.syntaxerror.readingstamp.data.model.UserRole
import com.syntaxerror.readingstamp.security.ParentLock
import com.syntaxerror.readingstamp.security.RecoveryCodes
import com.syntaxerror.readingstamp.security.VerifyResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 부모님 확인 창 시험. 진짜 [ParentLock]을 메모리 저장소와 가짜 시계로 돌린다.
 * 화면 스레드(Main)·계산 스레드·시계가 모두 시험 디스패처의 가상 시간을 따른다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PinUnlockViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val now = { dispatcher.scheduler.currentTime }
    private val storage = MemoryLockStorage()
    private val parentLock = ParentLock(storage, FollowingLockClock(now))
    private val parentMode = ParentModeController(elapsedMs = now)
    private lateinit var recoveryCode: String
    private lateinit var viewModel: PinUnlockViewModel

    private val state get() = viewModel.uiState.value

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        recoveryCode = parentLock.createPin(TEST_PIN)
        viewModel = PinUnlockViewModel(parentLock, parentMode, elapsedMs = now, io = dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `맞는 PIN을 넣으면 창이 닫히고 부모 화면이 된다`() = runTest(dispatcher) {
        viewModel.open()
        viewModel.submitPin(TEST_PIN)
        advanceUntilIdle()

        assertNull(state.stage)
        assertEquals(UserRole.PARENT, parentMode.role.value)
    }

    @Test
    fun `틀린 PIN은 남은 횟수를 알리고 아이 화면 그대로다`() = runTest(dispatcher) {
        viewModel.open()
        viewModel.submitPin("0000")
        advanceUntilIdle()

        assertEquals(PinUnlockStage.EnterPin, state.stage)
        assertEquals("PIN이 달라요(4번 더 틀리면 잠시 잠겨요)", state.notice)
        assertEquals(UserRole.CHILD, parentMode.role.value)
    }

    @Test
    fun `5번 틀리면 남은 시간을 보이고 입력을 막았다가 1분 뒤 푼다`() = runTest(dispatcher) {
        viewModel.open()
        repeat(5) {
            viewModel.submitPin("0000")
            runCurrent()
        }

        assertEquals("여러 번 틀려서 1분 0초 뒤에 다시 넣을 수 있어요", state.notice)
        assertFalse(state.inputEnabled)

        // 막힌 동안에는 맞는 PIN도 받지 않는다.
        viewModel.submitPin(TEST_PIN)
        runCurrent()
        assertEquals(UserRole.CHILD, parentMode.role.value)

        // 남은 시간은 1초마다 줄어든다.
        advanceTimeBy(20_500)
        runCurrent()
        assertEquals("여러 번 틀려서 0분 40초 뒤에 다시 넣을 수 있어요", state.notice)

        // 창을 닫았다 다시 열어도 잠긴 채다.
        viewModel.dismiss()
        viewModel.open()
        runCurrent()
        assertEquals("여러 번 틀려서 0분 40초 뒤에 다시 넣을 수 있어요", state.notice)
        assertFalse(state.inputEnabled)

        advanceTimeBy(39_500)
        runCurrent()
        assertTrue(state.inputEnabled)
        assertNull(state.notice)

        viewModel.submitPin(TEST_PIN)
        advanceUntilIdle()
        assertEquals(UserRole.PARENT, parentMode.role.value)
    }

    @Test
    fun `PIN을 잊으면 복구 코드와 새 PIN으로 다시 만들고 새 복구 코드를 보인 뒤 부모 화면이 된다`() =
        runTest(dispatcher) {
            viewModel.open()
            viewModel.forgotPin()
            assertEquals(PinUnlockStage.EnterRecoveryCode, state.stage)

            // 띄어 쓴 그대로 넣어도 된다.
            viewModel.submitRecoveryCode(RecoveryCodes.format(recoveryCode))
            assertEquals(PinUnlockStage.NewPin, state.stage)

            viewModel.submitNewPin("2468", "2469")
            advanceUntilIdle()
            assertEquals(PinUnlockStage.NewPin, state.stage)
            assertEquals("두 번 넣은 PIN이 달라요", state.notice)

            viewModel.submitNewPin("2468", "2468")
            advanceUntilIdle()
            val shown = state.stage as PinUnlockStage.NewRecoveryCode
            assertEquals(8, shown.code.length)
            assertNotEquals(recoveryCode, shown.code)

            // [적어 두었어요]를 누르기 전에는 창이 닫히지 않고 아직 아이 화면이다.
            viewModel.dismiss()
            assertTrue(state.stage is PinUnlockStage.NewRecoveryCode)
            assertEquals(UserRole.CHILD, parentMode.role.value)

            viewModel.recoveryCodeWritten()
            assertNull(state.stage)
            assertEquals(UserRole.PARENT, parentMode.role.value)
            assertEquals(VerifyResult.Ok, parentLock.verifyPin("2468"))
        }

    @Test
    fun `복구 코드가 틀리면 코드 칸으로 돌아가고 PIN은 그대로다`() = runTest(dispatcher) {
        viewModel.open()
        viewModel.forgotPin()
        viewModel.submitRecoveryCode(otherCode(recoveryCode))
        viewModel.submitNewPin("2468", "2468")
        advanceUntilIdle()

        assertEquals(PinUnlockStage.EnterRecoveryCode, state.stage)
        assertEquals("복구 코드가 달라요. 적어 둔 코드를 다시 확인해 주세요.", state.notice)
        assertEquals(UserRole.CHILD, parentMode.role.value)
        assertEquals(VerifyResult.Ok, parentLock.verifyPin(TEST_PIN))
    }

    @Test
    fun `저장하지 못하면 알리고 부모 화면을 열지 않는다`() = runTest(dispatcher) {
        storage.failWrites = true
        viewModel.open()
        viewModel.submitPin("0000")
        advanceUntilIdle()

        assertEquals(PinUnlockStage.EnterPin, state.stage)
        assertEquals("확인하지 못했어요. 저장 공간을 확인하고 다시 해 주세요.", state.notice)
        assertTrue(state.inputEnabled)
        assertEquals(UserRole.CHILD, parentMode.role.value)
    }
}
