package com.syntaxerror.readingstamp.ui.parent

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import com.syntaxerror.readingstamp.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.syntaxerror.readingstamp.data.model.ChildProfile
import com.syntaxerror.readingstamp.data.repository.ReadingRepository
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import com.syntaxerror.readingstamp.security.ParentLock
import com.syntaxerror.readingstamp.security.PinRules
import com.syntaxerror.readingstamp.security.RecoveryCodes
import com.syntaxerror.readingstamp.ui.theme.Blue
import com.syntaxerror.readingstamp.ui.theme.BlueSoft
import com.syntaxerror.readingstamp.ui.theme.Canvas
import com.syntaxerror.readingstamp.ui.theme.CardBorder
import com.syntaxerror.readingstamp.ui.theme.CardWhite
import com.syntaxerror.readingstamp.ui.theme.Dimens
import com.syntaxerror.readingstamp.ui.theme.TextMain
import com.syntaxerror.readingstamp.ui.theme.TextSub
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** 처음 시작 줄기의 단계(설계 6.1 '한 기기에서 같이 쓰기'). */
sealed interface PinSetupStep {
    /** 부모 PIN이 이미 있는지 보는 중. */
    data object Checking : PinSetupStep

    /** 1. 부모 PIN 만들기(두 번 넣기). */
    data object CreatePin : PinSetupStep

    /** 2. 방금 만든 복구 코드를 보인다. 다음 단계로 넘어가면 코드는 어디에도 남지 않는다. */
    class ShowRecoveryCode(val code: String) : PinSetupStep {
        override fun toString(): String = "ShowRecoveryCode(code=****)"
    }

    /** 3. 아이 등록(별명·하루 목표·주간 목표). 부모 문이 꺼져 있으면 PIN 없이 이것 하나뿐이다. */
    data object RegisterChild : PinSetupStep

    /** 끝났거나 PIN이 이미 있어(부모 문이 꺼져 있으면 아이 등록을 이미 마쳤을 때도) 건너뛰었다. 아이 홈으로 간다. */
    data object Done : PinSetupStep
}

data class PinSetupUiState(
    val step: PinSetupStep = PinSetupStep.Checking,
    /** PIN이나 아이를 저장하는 중. */
    val busy: Boolean = false,
    val error: String? = null,
    /** 등록할 아이(지금 아이). 아이 등록 단계에서 불러오고, 못 불러오면 null인 채로 [error]가 있다. */
    val child: ChildProfile? = null,
    val name: String = "",
    val dailyGoalMin: Int = 10,
    val weeklyGoalDays: Int = 5
)

/**
 * 처음 시작 줄기: 부모 PIN 만들기 → 복구 코드 → 아이 등록 → 아이 홈(설계 6.1, 6.11).
 *
 * 부모 PIN이 없으면 언제나 이 줄기부터다. 1.2에서 올린 사람도 같다. 아이 등록은 지금 아이의 값으로 미리 채운다.
 * 화면이 돌아가도 단계와 복구 코드가 남도록 ViewModel에 둔다. 복구 코드는 메모리에만 있고, [적어 두었어요]를 누르면
 * 버린다. 앱이 그 전에 끝나면 코드는 다시 볼 수 없다(PIN을 다시 만들려면 복구 코드가 필요하다).
 *
 * [parentGate]가 false면(무료 시험판 1.3.1) PIN과 복구 코드 단계가 없다. 아이 등록 하나로 시작하고, 마치면 설정의
 * familySetupDone에 적어 다시 켜도 묻지 않는다. 1.3.0에서 올려 PIN이 이미 있는 기기는 이 줄기를 건너뛴다.
 * true면 위의 1.3.0 줄기 그대로다.
 */
class PinSetupViewModel(
    private val parentLock: ParentLock,
    private val repository: ReadingRepository,
    private val settings: SettingsRepository,
    /** 부모 문을 쓰는지(AppFeatures.PARENT_GATE). 화면이 단계 번호를 정할 때도 읽는다. */
    val parentGate: Boolean,
    private val io: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    private val _uiState = MutableStateFlow(PinSetupUiState())
    val uiState: StateFlow<PinSetupUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val pinSet = withContext(io) { parentLock.isPinSet() }
            when {
                // 부모 문을 쓰면 1.3.0 그대로: PIN이 있으면 건너뛰고, 없으면 PIN 만들기부터.
                parentGate -> _uiState.update {
                    it.copy(step = if (pinSet) PinSetupStep.Done else PinSetupStep.CreatePin)
                }
                // 부모 문이 꺼져 있으면 PIN이 이미 있거나(1.3.0에서 올림) 아이 등록을 이미 마쳤을 때 건너뛴다.
                pinSet || settings.current().familySetupDone -> _uiState.update { it.copy(step = PinSetupStep.Done) }
                // 처음이면 PIN 없이 바로 아이 등록.
                else -> startRegisterChild()
            }
        }
    }

    /** 1단계: 두 번 넣은 PIN이 같고 규칙에 맞으면 PIN을 만들고 복구 코드를 보인다. */
    fun createPin(pin: String, again: String) {
        val state = _uiState.value
        if (state.step != PinSetupStep.CreatePin || state.busy) return
        val problem = PinTexts.newPinProblem(pin, again)
        if (problem != null) {
            _uiState.update { it.copy(error = problem) }
            return
        }
        _uiState.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val code = try {
                withContext(io) { parentLock.createPin(pin) }
            } catch (e: IOException) {
                null
            }
            _uiState.update {
                if (code == null) {
                    it.copy(busy = false, error = PinTexts.SAVE_FAILED)
                } else {
                    it.copy(step = PinSetupStep.ShowRecoveryCode(code), busy = false, error = null)
                }
            }
        }
    }

    /** 2단계 [적어 두었어요]: 복구 코드를 버리고 아이 등록으로 간다. 지금 아이의 값으로 칸을 채운다. */
    fun recoveryCodeWritten() {
        if (_uiState.value.step !is PinSetupStep.ShowRecoveryCode) return
        startRegisterChild()
    }

    /** 아이 등록 단계로 가서 지금 아이를 불러와 칸을 채운다. 못 불러오면 [CHILD_LOAD_FAILED]를 보인다. */
    private fun startRegisterChild() {
        _uiState.update { it.copy(step = PinSetupStep.RegisterChild, error = null) }
        viewModelScope.launch {
            val child = try {
                withContext(io) { currentChild() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            _uiState.update { state ->
                if (child == null) {
                    state.copy(error = CHILD_LOAD_FAILED)
                } else {
                    state.copy(
                        child = child,
                        name = child.name,
                        dailyGoalMin = child.dailyGoalMin,
                        weeklyGoalDays = child.weeklyGoalDays
                    )
                }
            }
        }
    }

    fun updateName(name: String) {
        _uiState.update { it.copy(name = name.take(NAME_MAX_LENGTH)) }
    }

    fun setDailyGoal(minutes: Int) {
        _uiState.update { it.copy(dailyGoalMin = minutes) }
    }

    fun setWeeklyGoal(days: Int) {
        _uiState.update { it.copy(weeklyGoalDays = days) }
    }

    /**
     * 3단계 [시작하기]: 아이를 저장하고 끝낸다. 아이를 못 불러왔으면 저장 없이 끝낸다(설정에서 고칠 수 있다).
     * 끝나는 두 길 모두 설정에 아이 등록을 마쳤다고 적는다. 저장하지 못해 이 단계에 머무는 길에서는 적지 않는다.
     */
    fun finish() {
        val state = _uiState.value
        if (state.step != PinSetupStep.RegisterChild || state.busy) return
        val child = state.child
        if (child == null) {
            if (state.error != null) {
                // 못 불러온 오류는 끝날 때까지 그대로 둔다(칸이 비어 있어 화면이 깜박이지 않게).
                _uiState.update { it.copy(busy = true) }
                viewModelScope.launch {
                    withContext(io) { settings.markFamilySetupDone() }
                    _uiState.update { it.copy(step = PinSetupStep.Done, busy = false, error = null) }
                }
            }
            return
        }
        val edited = child.copy(
            name = state.name.trim().ifBlank { child.name },
            dailyGoalMin = state.dailyGoalMin,
            weeklyGoalDays = state.weeklyGoalDays
        )
        _uiState.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val saved = try {
                withContext(io) { repository.saveChild(edited) }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (saved) withContext(io) { settings.markFamilySetupDone() }
            _uiState.update {
                if (saved) {
                    it.copy(step = PinSetupStep.Done, busy = false)
                } else {
                    it.copy(busy = false, error = CHILD_SAVE_FAILED)
                }
            }
        }
    }

    /**
     * 지금 아이: 설정이 가리키는 아이, 없으면 기록이 가장 최근인 아이([ReadingRepository.resolveActiveChild]). 아이가 하나도
     * 없으면 '우리 아이'를 만든다.
     */
    private suspend fun currentChild(): ChildProfile? {
        val id = repository.resolveActiveChild(settings.current().activeChildId)
        return repository.getChildren().firstOrNull { it.id == id }
    }

    companion object {
        /** 설정 화면의 아이 이름과 같은 길이 제한. */
        private const val NAME_MAX_LENGTH = 20
        private const val CHILD_LOAD_FAILED = "아이 정보를 불러오지 못했어요. 시작한 뒤 설정에서 고칠 수 있어요."
        private const val CHILD_SAVE_FAILED = "아이 정보를 저장하지 못했어요. 다시 눌러 주세요."

        fun factory(
            parentLock: ParentLock,
            repository: ReadingRepository,
            settings: SettingsRepository,
            parentGate: Boolean
        ) = viewModelFactory {
            initializer { PinSetupViewModel(parentLock, repository, settings, parentGate) }
        }
    }
}

/** 처음 시작 줄기 전체 화면. [PinSetupStep.Checking]·[PinSetupStep.Done]에는 아무것도 그리지 않는다. */
@Composable
fun PinSetupScreen(viewModel: PinSetupViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val step = state.step

    // PIN을 만드는 중(busy)과 복구 코드를 보인 뒤로는 뒤로 가기로 줄기를 벗어나지 않는다. 만드는 중에 벗어나면(API 26-30은
    // 액티비티가 끝난다) PIN은 그대로 저장되는데 복구 코드는 한 번도 보이지 못하고, 다음에 켜면 이 줄기를 건너뛴다.
    // 아이 등록 단계는 부모 문을 쓸 때만 막는다(그때는 PIN을 이미 만든 뒤라 벗어나면 등록 없이 줄기를 건너뛴다). 부모 문이
    // 꺼져 있으면 이 단계가 첫 화면이고 [시작하기]를 누르기 전에는 아무것도 저장하지 않으니, 뒤로 가기로 앱을 떠나도 된다.
    BackHandler(
        enabled = state.busy || step is PinSetupStep.ShowRecoveryCode ||
            (step == PinSetupStep.RegisterChild && viewModel.parentGate)
    ) {}
    // 복구 코드가 보이는 동안은 스크린숏·화면 녹화·최근 앱 미리보기에 남지 않게 한다. 아이가 사진으로 코드를 보고
    // PIN을 다시 만들 수 있다.
    if (step is PinSetupStep.ShowRecoveryCode) SecureWindow()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 28.dp)
    ) {
        Text(text = "또박리딩", style = MaterialTheme.typography.labelLarge, color = Blue)
        Spacer(Modifier.height(10.dp))
        when (step) {
            PinSetupStep.CreatePin -> CreatePinStep(state = state, onSubmit = viewModel::createPin)
            is PinSetupStep.ShowRecoveryCode -> RecoveryCodeStep(
                code = step.code,
                onWritten = viewModel::recoveryCodeWritten
            )
            PinSetupStep.RegisterChild -> RegisterChildStep(state = state, viewModel = viewModel)
            PinSetupStep.Checking, PinSetupStep.Done -> Unit
        }
    }
}

@Composable
private fun CreatePinStep(state: PinSetupUiState, onSubmit: (String, String) -> Unit) {
    // PIN은 이 화면에서만 기억한다(저장 상태에 남기지 않는다). 넣고 나면 비운다.
    var pin by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val canSubmit = !state.busy && pin.isNotEmpty() && again.isNotEmpty()
    val submit: () -> Unit = {
        if (canSubmit) {
            onSubmit(pin, again)
            pin = ""
            again = ""
        }
    }

    StepHeader(
        number = 1,
        title = "부모 PIN 만들기",
        description = "부모 화면은 이 PIN을 넣어야 열려요.\n아이가 모르는 숫자 4~6자리로 정해 주세요."
    )
    SecretNumberField(
        value = pin,
        onValueChange = { pin = it },
        label = "PIN (숫자 4~6자리)",
        maxLength = PinRules.MAX_LENGTH,
        enabled = !state.busy,
        imeAction = ImeAction.Next
    )
    Spacer(Modifier.height(10.dp))
    SecretNumberField(
        value = again,
        onValueChange = { again = it },
        label = "PIN 한 번 더",
        maxLength = PinRules.MAX_LENGTH,
        enabled = !state.busy,
        onDone = submit
    )
    PinNotice(state.error)
    Spacer(Modifier.height(24.dp))
    SetupButton(text = "다음", enabled = canSubmit, busy = state.busy, onClick = submit)
}

@Composable
private fun RecoveryCodeStep(code: String, onWritten: () -> Unit) {
    StepHeader(number = 2, title = "복구 코드")
    RecoveryCodeNotice(code = code)
    Spacer(Modifier.height(28.dp))
    SetupButton(text = "적어 두었어요", onClick = onWritten)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RegisterChildStep(state: PinSetupUiState, viewModel: PinSetupViewModel) {
    // 이 단계가 마지막이다. 부모 문이 꺼져 있으면 PIN·복구 코드 단계가 없어 이것 하나뿐이다(단계 표시는 숨긴다).
    val stepCount = if (viewModel.parentGate) 3 else 1
    StepHeader(
        number = stepCount,
        title = "아이 등록",
        description = "아이를 부를 별명과 읽기 목표를 정해 주세요.\n나중에 설정에서 바꿀 수 있어요.",
        totalSteps = stepCount
    )
    if (state.child == null && state.error == null) {
        Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Blue)
        }
        return
    }
    if (state.child != null) {
        OutlinedTextField(
            value = state.name,
            onValueChange = viewModel::updateName,
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.busy,
            singleLine = true,
            label = { Text("별명") },
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Blue,
                unfocusedBorderColor = CardBorder,
                cursorColor = Blue
            )
        )
        Spacer(Modifier.height(18.dp))
        Text("하루 목표", style = MaterialTheme.typography.labelMedium, color = TextSub)
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            choicesWith(DAILY_GOAL_MINUTES, state.dailyGoalMin).forEach { minutes ->
                GoalChoice(
                    label = "${minutes}분",
                    selected = state.dailyGoalMin == minutes,
                    enabled = !state.busy,
                    onClick = { viewModel.setDailyGoal(minutes) }
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("주간 목표", style = MaterialTheme.typography.labelMedium, color = TextSub)
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            choicesWith(WEEKLY_GOAL_DAYS, state.weeklyGoalDays).forEach { days ->
                GoalChoice(
                    label = "주 ${days}회",
                    selected = state.weeklyGoalDays == days,
                    enabled = !state.busy,
                    onClick = { viewModel.setWeeklyGoal(days) }
                )
            }
        }
    }
    PinNotice(state.error)
    Spacer(Modifier.height(24.dp))
    SetupButton(text = "시작하기", enabled = !state.busy, busy = state.busy, onClick = viewModel::finish)
}

/**
 * 새 복구 코드를 크게 보이고, 한 번만 보인다는 안내를 붙인다. 처음 시작과 PIN 다시 만들기가 같이 쓴다.
 * 글자는 고르거나 복사할 수 없다(복사하면 클립보드에 남는다).
 */
@Composable
internal fun RecoveryCodeNotice(code: String) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(shape = RoundedCornerShape(16.dp), color = BlueSoft) {
            Text(
                text = RecoveryCodes.format(code),
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                style = MaterialTheme.typography.headlineMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp,
                color = TextMain
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = "이 코드는 지금 한 번만 보여요. PIN을 잊었을 때 필요해요. 아이 손이 닿지 않는 곳에 적어 두세요.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMain
        )
    }
}

/**
 * 이것이 화면에 있는 동안 액티비티 창에 FLAG_SECURE를 단다(스크린숏·화면 녹화·최근 앱 미리보기를 막는다). 화면에서
 * 사라지면 뗀다. 대화 창은 따로 된 창이라 `DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)`을 쓴다.
 */
@Composable
private fun SecureWindow() {
    val window = LocalContext.current.findActivity()?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

@Composable
private fun StepHeader(number: Int, title: String, description: String? = null, totalSteps: Int = 3) {
    if (totalSteps > 1) {
        Text(text = "$number / $totalSteps", style = MaterialTheme.typography.labelMedium, color = TextSub)
        Spacer(Modifier.height(4.dp))
    }
    Text(text = title, style = MaterialTheme.typography.headlineMedium, color = TextMain)
    if (description != null) {
        Spacer(Modifier.height(8.dp))
        Text(text = description, style = MaterialTheme.typography.bodyMedium, color = TextSub)
    }
    Spacer(Modifier.height(24.dp))
}

@Composable
private fun SetupButton(text: String, onClick: () -> Unit, enabled: Boolean = true, busy: Boolean = false) {
    Button(
        onClick = onClick,
        enabled = enabled && !busy,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.buttonHeight),
        shape = RoundedCornerShape(Dimens.buttonCorner),
        colors = ButtonDefaults.buttonColors(containerColor = Blue)
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun GoalChoice(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        color = if (selected) Blue else CardWhite,
        border = if (selected) null else BorderStroke(1.dp, CardBorder)
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color.White else TextMain
        )
    }
}

private val DAILY_GOAL_MINUTES = listOf(5, 10, 15, 20)
private val WEEKLY_GOAL_DAYS = (3..7).toList()

/** 고를 수 있는 값. 지금 값이 목록에 없으면(1.2에서 고른 30분 등) 그 값도 넣어 보인다. */
private fun choicesWith(options: List<Int>, current: Int): List<Int> = (options + current).distinct().sorted()
