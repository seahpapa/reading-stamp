package com.syntaxerror.readingstamp.ui.parent

import android.os.SystemClock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import com.syntaxerror.readingstamp.ui.components.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.syntaxerror.readingstamp.security.ParentLock
import com.syntaxerror.readingstamp.security.PinRules
import com.syntaxerror.readingstamp.security.VerifyResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

data class PinChangeUiState(
    val isOpen: Boolean = false,
    /** PIN을 확인하고 바꾸는 중. 이때는 단추를 막고 창도 닫지 않는다. */
    val busy: Boolean = false,
    val error: String? = null,
    /** 여러 번 틀려 잠긴 동안 남은 시간(ms). 0보다 크면 입력을 막는다. */
    val lockedMs: Long = 0L,
    /** 창을 닫은 뒤 설정 화면 아래에 잠깐 보일 알림. */
    val message: String? = null
) {
    val inputEnabled: Boolean get() = !busy && lockedMs == 0L

    /** 입력칸 아래 안내. 잠긴 동안은 남은 시간이다. */
    val notice: String? get() = if (lockedMs > 0L) PinTexts.locked(lockedMs) else error
}

/**
 * 설정의 '부모 PIN 바꾸기' 창. 지금 PIN과 새 PIN 두 번을 받아 [ParentLock.changePin]을 부른다. 복구 코드는 그대로다.
 *
 * 지금 PIN이 틀리면 부모님 확인 창과 같은 횟수를 세고, 잠기면 남은 시간을 받은 대기에서 줄여 보이며 입력을 막는다.
 * [ParentLock]은 모두 [io]에서 부르고, 쓰기에 실패하면([IOException]) 바뀐 것이 없으니 안내만 한다.
 */
class PinChangeViewModel(
    private val parentLock: ParentLock,
    private val elapsedMs: () -> Long = SystemClock::elapsedRealtime,
    private val io: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    private val _uiState = MutableStateFlow(PinChangeUiState())
    val uiState: StateFlow<PinChangeUiState> = _uiState.asStateFlow()

    private var countdown: Job? = null

    /** 창을 연다. 이미 잠겨 있으면 남은 시간을 보이고 입력을 막는다. */
    fun open() {
        if (_uiState.value.isOpen) return
        _uiState.update { PinChangeUiState(isOpen = true, message = it.message) }
        viewModelScope.launch {
            val remaining = withContext(io) { parentLock.lockRemainingMs() }
            if (remaining > 0L && _uiState.value.isOpen) startLock(remaining)
        }
    }

    /** 바깥을 누르거나 [취소]. 바꾸는 중에는 닫지 않는다. */
    fun dismiss() {
        if (_uiState.value.busy) return
        countdown?.cancel()
        _uiState.update { PinChangeUiState(message = it.message) }
    }

    fun submit(currentPin: String, newPin: String, again: String) {
        val state = _uiState.value
        if (!state.isOpen || !state.inputEnabled) return
        val problem = if (PinRules.isValidPin(currentPin)) PinTexts.newPinProblem(newPin, again) else PinTexts.PIN_RULE
        if (problem != null) {
            _uiState.update { it.copy(error = problem) }
            return
        }
        _uiState.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val result = try {
                withContext(io) { parentLock.changePin(currentPin, newPin) }
            } catch (e: IOException) {
                null
            }
            when (result) {
                VerifyResult.Ok -> {
                    countdown?.cancel()
                    _uiState.value = PinChangeUiState(message = CHANGED)
                }
                is VerifyResult.Wrong -> _uiState.update {
                    it.copy(busy = false, error = PinTexts.wrongPin(result.attemptsBeforeLock))
                }
                is VerifyResult.Locked -> {
                    _uiState.update { it.copy(busy = false) }
                    startLock(result.waitMs)
                }
                null -> _uiState.update { it.copy(busy = false, error = PinTexts.SAVE_FAILED) }
            }
        }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private fun startLock(waitMs: Long) {
        countdown?.cancel()
        _uiState.update { it.copy(error = null) }
        countdown = viewModelScope.launchLockCountdown(waitMs, elapsedMs) { remaining ->
            _uiState.update { it.copy(lockedMs = remaining) }
        }
    }

    companion object {
        private const val CHANGED = "부모 PIN을 바꿨어요."

        fun factory(parentLock: ParentLock) = viewModelFactory {
            initializer { PinChangeViewModel(parentLock) }
        }
    }
}

/** '부모 PIN 바꾸기' 창(지금 PIN, 새 PIN 두 번). [viewModel]이 창을 열었을 때만 그린다. */
@Composable
fun PinChangeDialog(viewModel: PinChangeViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (!state.isOpen) return

    // 입력값은 이 창에서만 기억한다(저장 상태에 남기지 않는다). 넣고 나면 비운다.
    var current by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val canSubmit = state.inputEnabled && PinRules.isValidPin(current) &&
        newPin.isNotEmpty() && again.isNotEmpty()
    val submit: () -> Unit = {
        if (canSubmit) {
            viewModel.submit(current, newPin, again)
            current = ""
            newPin = ""
            again = ""
        }
    }

    AlertDialog(
        onDismissRequest = viewModel::dismiss,
        title = { Text("부모 PIN 바꾸기", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                PinGuide("지금 PIN과 새 PIN을 넣어 주세요. 복구 코드는 그대로예요.")
                SecretNumberField(
                    value = current,
                    onValueChange = { current = it },
                    label = "지금 PIN",
                    maxLength = PinRules.MAX_LENGTH,
                    enabled = state.inputEnabled,
                    imeAction = ImeAction.Next
                )
                Spacer(Modifier.height(8.dp))
                SecretNumberField(
                    value = newPin,
                    onValueChange = { newPin = it },
                    label = "새 PIN (숫자 4~6자리)",
                    maxLength = PinRules.MAX_LENGTH,
                    enabled = state.inputEnabled,
                    imeAction = ImeAction.Next
                )
                Spacer(Modifier.height(8.dp))
                SecretNumberField(
                    value = again,
                    onValueChange = { again = it },
                    label = "새 PIN 한 번 더",
                    maxLength = PinRules.MAX_LENGTH,
                    enabled = state.inputEnabled,
                    onDone = submit
                )
                PinNotice(state.notice)
            }
        },
        confirmButton = {
            PinConfirmButton(text = "바꾸기", enabled = canSubmit, busy = state.busy, onClick = submit)
        },
        dismissButton = {
            TextButton(onClick = viewModel::dismiss, enabled = !state.busy) { Text("취소") }
        }
    )
}
