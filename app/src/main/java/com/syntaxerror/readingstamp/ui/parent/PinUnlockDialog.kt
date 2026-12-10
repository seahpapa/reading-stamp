package com.syntaxerror.readingstamp.ui.parent

import android.os.SystemClock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import com.syntaxerror.readingstamp.ui.components.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.syntaxerror.readingstamp.security.ParentLock
import com.syntaxerror.readingstamp.security.PinRules
import com.syntaxerror.readingstamp.security.RecoveryCodes
import com.syntaxerror.readingstamp.security.RecoveryResult
import com.syntaxerror.readingstamp.security.VerifyResult
import com.syntaxerror.readingstamp.ui.theme.Blue
import com.syntaxerror.readingstamp.ui.theme.CardBorder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** 부모님 확인 창의 단계. */
sealed interface PinUnlockStage {
    /** 부모 PIN을 넣는다. */
    data object EnterPin : PinUnlockStage

    /** [PIN을 잊었어요] 뒤: 적어 둔 복구 코드를 넣는다. */
    data object EnterRecoveryCode : PinUnlockStage

    /** 새 PIN을 두 번 넣는다. 복구 코드가 맞는지는 이때 새 PIN과 함께 확인한다. */
    data object NewPin : PinUnlockStage

    /** 새 복구 코드를 한 번 보인다. [적어 두었어요]를 누르기 전에는 창이 닫히지 않는다. */
    class NewRecoveryCode(val code: String) : PinUnlockStage {
        override fun toString(): String = "NewRecoveryCode(code=****)"
    }
}

/** 부모님 확인 창의 상태. [stage]가 null이면 창이 닫혀 있다. */
data class PinUnlockUiState(
    val stage: PinUnlockStage? = null,
    /** PIN을 확인하거나 저장하는 중. 이때는 단추를 막고 창도 닫지 않는다. */
    val busy: Boolean = false,
    /** 입력칸 아래에 보일 마지막 안내(틀림, 저장 실패 등). */
    val error: String? = null,
    /** 여러 번 틀려 잠긴 동안 남은 시간(ms). 0보다 크면 입력을 막는다. */
    val lockedMs: Long = 0L
) {
    val inputEnabled: Boolean get() = !busy && lockedMs == 0L

    /** 입력칸 아래 안내. 잠긴 동안은 남은 시간이다. */
    val notice: String? get() = if (lockedMs > 0L) PinTexts.locked(lockedMs) else error
}

/**
 * 아이 홈의 '부모 모드' 입구가 여는 부모님 확인 창(설계 6.11).
 *
 * - 맞는 PIN을 받았을 때만 창을 닫고 [ParentModeController.unlock]으로 부모 화면을 연다.
 * - [VerifyResult.Wrong]이면 남은 횟수를, [VerifyResult.Locked]면 남은 시간을 보이고 그동안 입력을 막는다. 남은 시간은
 *   받은 대기에서 1초마다 줄여 보이며 [ParentLock]에 다시 묻지 않는다. 창을 열 때는 한 번 물어서 이미 잠겨 있으면 바로 막는다.
 * - [PIN을 잊었어요] → 복구 코드 → 새 PIN 두 번 → 새 복구 코드를 한 번 보인다. [적어 두었어요]를 누르면 부모 화면을 연다.
 * - [ParentLock]은 PBKDF2 계산과 디스크 쓰기를 하므로 모두 [io]에서 부른다. 쓰기에 실패하면([IOException]) 아무것도
 *   바뀌지 않았으니 안내만 하고 다시 해 보게 한다. 성공으로 보지 않는다.
 * - 화면이 돌아가도 단계와 새 복구 코드가 남도록 ViewModel에 둔다. PIN과 복구 코드는 메모리에만 두고 저장하거나 찍지 않는다.
 */
class PinUnlockViewModel(
    private val parentLock: ParentLock,
    private val parentMode: ParentModeController,
    private val elapsedMs: () -> Long = SystemClock::elapsedRealtime,
    private val io: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    private val _uiState = MutableStateFlow(PinUnlockUiState())
    val uiState: StateFlow<PinUnlockUiState> = _uiState.asStateFlow()

    /** 넣은 복구 코드(숫자 8자리). 새 PIN과 함께 확인할 때까지만 둔다. */
    private var recoveryCode: String? = null

    private var countdown: Job? = null

    /** 창을 연다. 이미 잠겨 있으면 남은 시간을 보이고 입력을 막는다. */
    fun open() {
        if (_uiState.value.stage != null) return
        _uiState.value = PinUnlockUiState(stage = PinUnlockStage.EnterPin)
        viewModelScope.launch {
            val remaining = withContext(io) { parentLock.lockRemainingMs() }
            if (remaining > 0L && _uiState.value.stage != null) startLock(remaining)
        }
    }

    /** 바깥을 누르거나 [취소]. 확인·저장 중이거나 새 복구 코드를 보이는 동안은 닫지 않는다. */
    fun dismiss() {
        val state = _uiState.value
        if (state.busy || state.stage is PinUnlockStage.NewRecoveryCode) return
        close()
    }

    fun submitPin(pin: String) {
        val state = _uiState.value
        if (state.stage != PinUnlockStage.EnterPin || !state.inputEnabled) return
        if (!PinRules.isValidPin(pin)) {
            _uiState.update { it.copy(error = PinTexts.PIN_RULE) }
            return
        }
        _uiState.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val result = try {
                withContext(io) { parentLock.verifyPin(pin) }
            } catch (e: IOException) {
                null
            }
            when (result) {
                VerifyResult.Ok -> {
                    close()
                    parentMode.unlock()
                }
                is VerifyResult.Wrong -> _uiState.update {
                    it.copy(busy = false, error = PinTexts.wrongPin(result.attemptsBeforeLock))
                }
                is VerifyResult.Locked -> {
                    _uiState.update { it.copy(busy = false) }
                    startLock(result.waitMs)
                }
                null -> _uiState.update { it.copy(busy = false, error = PinTexts.CHECK_FAILED) }
            }
        }
    }

    /** [PIN을 잊었어요]. PIN과 복구 코드는 틀린 횟수를 같이 세므로, 잠겨 있으면 복구 코드 칸도 막힌 채다. */
    fun forgotPin() {
        val state = _uiState.value
        if (state.stage != PinUnlockStage.EnterPin || state.busy) return
        _uiState.update { it.copy(stage = PinUnlockStage.EnterRecoveryCode, error = null) }
    }

    /** 복구 코드를 받아 두고 새 PIN 칸으로 간다. 띄어 쓴 코드("1234 5678")도 받는다. */
    fun submitRecoveryCode(code: String) {
        val state = _uiState.value
        if (state.stage != PinUnlockStage.EnterRecoveryCode || !state.inputEnabled) return
        val digits = PinRules.normalizeRecovery(code)
        if (digits.length != RecoveryCodes.LENGTH) {
            _uiState.update { it.copy(error = PinTexts.RECOVERY_RULE) }
            return
        }
        recoveryCode = digits
        _uiState.update { it.copy(stage = PinUnlockStage.NewPin, error = null) }
    }

    /** 새 PIN 두 칸을 받아 복구 코드와 함께 [ParentLock.resetWithRecovery]를 부른다. */
    fun submitNewPin(pin: String, again: String) {
        val state = _uiState.value
        val code = recoveryCode
        if (state.stage != PinUnlockStage.NewPin || !state.inputEnabled || code == null) return
        val problem = PinTexts.newPinProblem(pin, again)
        if (problem != null) {
            _uiState.update { it.copy(error = problem) }
            return
        }
        _uiState.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val result = try {
                withContext(io) { parentLock.resetWithRecovery(code, pin) }
            } catch (e: IOException) {
                null
            }
            when (result) {
                is RecoveryResult.Ok -> {
                    recoveryCode = null
                    _uiState.update {
                        it.copy(stage = PinUnlockStage.NewRecoveryCode(result.newRecoveryCode), busy = false)
                    }
                }
                RecoveryResult.Wrong -> {
                    recoveryCode = null
                    _uiState.update {
                        it.copy(stage = PinUnlockStage.EnterRecoveryCode, busy = false, error = PinTexts.RECOVERY_WRONG)
                    }
                }
                is RecoveryResult.Locked -> {
                    recoveryCode = null
                    _uiState.update { it.copy(stage = PinUnlockStage.EnterRecoveryCode, busy = false) }
                    startLock(result.waitMs)
                }
                // 아무것도 바뀌지 않았다. 같은 복구 코드로 다시 해 볼 수 있게 이 단계에 남는다.
                null -> _uiState.update { it.copy(busy = false, error = PinTexts.SAVE_FAILED) }
            }
        }
    }

    /** [적어 두었어요]: 창을 닫고 부모 화면을 연다. 새 복구 코드는 더 남지 않는다. */
    fun recoveryCodeWritten() {
        if (_uiState.value.stage !is PinUnlockStage.NewRecoveryCode) return
        close()
        parentMode.unlock()
    }

    private fun startLock(waitMs: Long) {
        countdown?.cancel()
        _uiState.update { it.copy(error = null) }
        countdown = viewModelScope.launchLockCountdown(waitMs, elapsedMs) { remaining ->
            _uiState.update { it.copy(lockedMs = remaining) }
        }
    }

    private fun close() {
        countdown?.cancel()
        countdown = null
        recoveryCode = null
        _uiState.value = PinUnlockUiState()
    }

    companion object {
        fun factory(parentLock: ParentLock, parentMode: ParentModeController) = viewModelFactory {
            initializer { PinUnlockViewModel(parentLock, parentMode) }
        }
    }
}

/** 부모님 확인 창. [viewModel]이 창을 열었을 때만 그린다. */
@Composable
fun PinUnlockDialog(viewModel: PinUnlockViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val stage = state.stage ?: return

    // 입력값은 이 창에서만 기억한다(저장 상태에 남기지 않는다). 단계가 바뀌거나 넣고 나면 비운다.
    var first by remember(stage) { mutableStateOf("") }
    var second by remember(stage) { mutableStateOf("") }

    val canSubmit = state.inputEnabled && when (stage) {
        PinUnlockStage.EnterPin -> PinRules.isValidPin(first)
        PinUnlockStage.EnterRecoveryCode -> first.length == RecoveryCodes.LENGTH
        PinUnlockStage.NewPin -> first.isNotEmpty() && second.isNotEmpty()
        is PinUnlockStage.NewRecoveryCode -> false
    }
    val submit: () -> Unit = {
        if (canSubmit) {
            when (stage) {
                PinUnlockStage.EnterPin -> viewModel.submitPin(first)
                PinUnlockStage.EnterRecoveryCode -> viewModel.submitRecoveryCode(first)
                PinUnlockStage.NewPin -> viewModel.submitNewPin(first, second)
                is PinUnlockStage.NewRecoveryCode -> Unit
            }
            first = ""
            second = ""
        }
    }

    AlertDialog(
        onDismissRequest = viewModel::dismiss,
        title = {
            Text(
                text = when (stage) {
                    PinUnlockStage.EnterPin -> "부모님 확인"
                    PinUnlockStage.EnterRecoveryCode, PinUnlockStage.NewPin -> "PIN 다시 만들기"
                    is PinUnlockStage.NewRecoveryCode -> "새 복구 코드"
                },
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                when (stage) {
                    PinUnlockStage.EnterPin -> {
                        PinGuide("부모 화면을 열려면 부모 PIN을 넣어 주세요.")
                        SecretNumberField(
                            value = first,
                            onValueChange = { first = it },
                            label = "부모 PIN",
                            maxLength = PinRules.MAX_LENGTH,
                            enabled = state.inputEnabled,
                            onDone = submit
                        )
                        PinNotice(state.notice)
                        TextButton(
                            onClick = viewModel::forgotPin,
                            enabled = !state.busy,
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp)
                        ) { Text("PIN을 잊었어요") }
                    }
                    PinUnlockStage.EnterRecoveryCode -> {
                        PinGuide("PIN을 만들 때 적어 둔 복구 코드 8자리를 넣어 주세요.")
                        // 적어 둔 종이와 맞춰 볼 수 있게 가리지 않는다.
                        SecretNumberField(
                            value = first,
                            onValueChange = { first = it },
                            label = "복구 코드",
                            maxLength = RecoveryCodes.LENGTH,
                            enabled = state.inputEnabled,
                            masked = false,
                            onDone = submit
                        )
                        PinNotice(state.notice)
                    }
                    PinUnlockStage.NewPin -> {
                        PinGuide("새 부모 PIN을 두 번 넣어 주세요. 숫자 4~6자리예요.")
                        SecretNumberField(
                            value = first,
                            onValueChange = { first = it },
                            label = "새 PIN",
                            maxLength = PinRules.MAX_LENGTH,
                            enabled = state.inputEnabled,
                            imeAction = ImeAction.Next
                        )
                        Spacer(Modifier.height(8.dp))
                        SecretNumberField(
                            value = second,
                            onValueChange = { second = it },
                            label = "새 PIN 한 번 더",
                            maxLength = PinRules.MAX_LENGTH,
                            enabled = state.inputEnabled,
                            onDone = submit
                        )
                        PinNotice(state.notice)
                    }
                    is PinUnlockStage.NewRecoveryCode -> RecoveryCodeNotice(code = stage.code)
                }
            }
        },
        confirmButton = {
            if (stage is PinUnlockStage.NewRecoveryCode) {
                PinConfirmButton(text = "적어 두었어요", enabled = true, busy = false, onClick = viewModel::recoveryCodeWritten)
            } else {
                PinConfirmButton(
                    text = when (stage) {
                        PinUnlockStage.EnterRecoveryCode -> "다음"
                        PinUnlockStage.NewPin -> "새 PIN 만들기"
                        else -> "확인"
                    },
                    enabled = canSubmit,
                    busy = state.busy,
                    onClick = submit
                )
            }
        },
        dismissButton = if (stage is PinUnlockStage.NewRecoveryCode) {
            null
        } else {
            { TextButton(onClick = viewModel::dismiss, enabled = !state.busy) { Text("취소") } }
        },
        // 복구 코드를 넣거나(가리지 않고 보인다) 새 복구 코드를 보이는 단계에서는 이 창이 스크린숏·화면 녹화·최근 앱
        // 미리보기에 남지 않게 한다. 아이가 사진으로 코드를 보고 PIN을 다시 만들 수 있다.
        properties = DialogProperties(
            securePolicy = if (stage == PinUnlockStage.EnterPin) SecureFlagPolicy.Inherit else SecureFlagPolicy.SecureOn
        )
    )
}

// ------------------------------------------------------------------ PIN 화면들이 같이 쓰는 것

/** 부모 PIN 화면들(처음 만들기·확인·바꾸기)이 같이 쓰는 안내 문구. */
internal object PinTexts {
    const val PIN_RULE = "PIN은 숫자 4~6자리로 넣어 주세요"
    const val PIN_MISMATCH = "두 번 넣은 PIN이 달라요"
    const val RECOVERY_RULE = "복구 코드는 숫자 8자리예요"
    const val RECOVERY_WRONG = "복구 코드가 달라요. 적어 둔 코드를 다시 확인해 주세요."

    /** 틀린 시도를 디스크에 적지 못했다. 아무것도 바뀌지 않았다. */
    const val CHECK_FAILED = "확인하지 못했어요. 저장 공간을 확인하고 다시 해 주세요."

    /** 새 PIN이나 복구 코드를 디스크에 적지 못했다. 아무것도 바뀌지 않았다. */
    const val SAVE_FAILED = "저장하지 못했어요. 저장 공간을 확인하고 다시 해 주세요."

    /** [VerifyResult.Wrong]: [attemptsBeforeLock]번 더 틀리면 잠긴다. */
    fun wrongPin(attemptsBeforeLock: Int): String =
        "PIN이 달라요(${attemptsBeforeLock}번 더 틀리면 잠시 잠겨요)"

    /** 잠긴 동안의 안내. 남은 시간은 초 단위로 올려서 보인다(0초가 보이는 동안 잠겨 있지 않게). */
    fun locked(remainingMs: Long): String {
        val seconds = (remainingMs.coerceAtLeast(0L) + 999L) / 1_000L
        return "여러 번 틀려서 ${seconds / 60}분 ${seconds % 60}초 뒤에 다시 넣을 수 있어요"
    }

    /** 새 PIN 두 칸이 쓸 만한가. 문제가 없으면 null. */
    fun newPinProblem(pin: String, again: String): String? = when {
        !PinRules.isValidPin(pin) -> PIN_RULE
        pin != again -> PIN_MISMATCH
        else -> null
    }
}

/**
 * 잠긴 동안 남은 시간을 [waitMs]부터 줄여 가며 [onTick]에 알리고, 0을 알린 뒤 끝난다. 보이는 초가 바뀔 때마다 깬다.
 * [ParentLock]에 다시 묻지 않는다(묻는 일은 진행 중인 시도를 기다릴 수 있다). 시간은 [elapsedMs]로 잰다.
 */
internal fun CoroutineScope.launchLockCountdown(
    waitMs: Long,
    elapsedMs: () -> Long,
    onTick: (remainingMs: Long) -> Unit
): Job = launch {
    val deadline = elapsedMs() + waitMs
    while (true) {
        val remaining = (deadline - elapsedMs()).coerceAtLeast(0L)
        onTick(remaining)
        if (remaining == 0L) break
        val untilNextSecond = remaining % 1_000L
        delay(if (untilNextSecond == 0L) 1_000L else untilNextSecond)
    }
}

/**
 * 숫자만 받는 PIN·복구 코드 입력칸. 키보드는 숫자 비밀번호용이라 키보드 앱이 입력을 배우지 않는다.
 * [masked]면 점으로 가린다. 값은 부르는 쪽이 remember로만 들고, 저장 상태(rememberSaveable)에 두지 않는다.
 */
@Composable
internal fun SecretNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    maxLength: Int,
    enabled: Boolean,
    masked: Boolean = true,
    imeAction: ImeAction = ImeAction.Done,
    onDone: () -> Unit = {}
) {
    OutlinedTextField(
        value = value,
        onValueChange = { input -> onValueChange(input.filter { it in '0'..'9' }.take(maxLength)) },
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = true,
        label = { Text(label) },
        visualTransformation = if (masked) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Blue,
            unfocusedBorderColor = CardBorder,
            cursorColor = Blue
        )
    )
}

/** 입력칸 위의 한 줄 설명. */
@Composable
internal fun PinGuide(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium)
    Spacer(Modifier.height(12.dp))
}

/** 입력칸 아래 빨간 안내. 화면 읽기 프로그램이 바로 읽도록 알린다. */
@Composable
internal fun PinNotice(text: String?) {
    if (text == null) return
    Spacer(Modifier.height(8.dp))
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
}

/** 창의 확인 단추. 계산·저장 중이면 막고 도는 표시를 붙인다. */
@Composable
internal fun PinConfirmButton(text: String, enabled: Boolean, busy: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled && !busy,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Blue)
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
            Spacer(Modifier.width(8.dp))
        }
        Text(text)
    }
}
