package com.syntaxerror.readingstamp.ui.parent

import com.syntaxerror.readingstamp.security.ParentLock
import com.syntaxerror.readingstamp.security.RecoveryResult
import com.syntaxerror.readingstamp.security.VerifyResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 설정의 '부모 PIN 바꾸기' 창 시험. 진짜 [ParentLock]을 메모리 저장소와 가짜 시계로 돌린다. */
@OptIn(ExperimentalCoroutinesApi::class)
class PinChangeViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val now = { dispatcher.scheduler.currentTime }
    private val parentLock = ParentLock(MemoryLockStorage(), FollowingLockClock(now))
    private lateinit var recoveryCode: String
    private lateinit var viewModel: PinChangeViewModel

    private val state get() = viewModel.uiState.value

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        recoveryCode = parentLock.createPin(TEST_PIN)
        viewModel = PinChangeViewModel(parentLock, elapsedMs = now, io = dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `지금 PIN이 맞으면 새 PIN으로 바꾸고 복구 코드는 그대로다`() = runTest(dispatcher) {
        viewModel.open()
        viewModel.submit(currentPin = TEST_PIN, newPin = "2468", again = "2468")
        advanceUntilIdle()

        assertFalse(state.isOpen)
        assertEquals("부모 PIN을 바꿨어요.", state.message)
        assertEquals(VerifyResult.Ok, parentLock.verifyPin("2468"))
        assertTrue(parentLock.resetWithRecovery(recoveryCode, "9753") is RecoveryResult.Ok)
    }

    @Test
    fun `새 PIN 두 번이 다르거나 지금 PIN이 틀리면 바꾸지 않는다`() = runTest(dispatcher) {
        viewModel.open()
        viewModel.submit(currentPin = TEST_PIN, newPin = "2468", again = "2467")
        advanceUntilIdle()
        assertEquals("두 번 넣은 PIN이 달라요", state.notice)

        viewModel.submit(currentPin = "0000", newPin = "2468", again = "2468")
        advanceUntilIdle()
        assertEquals("PIN이 달라요(4번 더 틀리면 잠시 잠겨요)", state.notice)
        assertTrue(state.isOpen)

        assertEquals(VerifyResult.Ok, parentLock.verifyPin(TEST_PIN))
    }
}
