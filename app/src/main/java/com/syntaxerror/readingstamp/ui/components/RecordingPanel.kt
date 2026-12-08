package com.syntaxerror.readingstamp.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syntaxerror.readingstamp.media.AudioPlayerManager
import com.syntaxerror.readingstamp.media.recording.RecorderHubOwner
import com.syntaxerror.readingstamp.media.recording.RecordingPhase
import com.syntaxerror.readingstamp.media.recording.RecordingUiState
import com.syntaxerror.readingstamp.ui.theme.AmberSoft
import com.syntaxerror.readingstamp.ui.theme.Blue
import com.syntaxerror.readingstamp.ui.theme.BlueSoft
import com.syntaxerror.readingstamp.ui.theme.CardBorder
import com.syntaxerror.readingstamp.ui.theme.CardWhite
import com.syntaxerror.readingstamp.ui.theme.CompareInk
import com.syntaxerror.readingstamp.ui.theme.Coral
import com.syntaxerror.readingstamp.ui.theme.CoralSoft
import com.syntaxerror.readingstamp.ui.theme.Dimens
import com.syntaxerror.readingstamp.ui.theme.ErrorRed
import com.syntaxerror.readingstamp.ui.theme.Success
import com.syntaxerror.readingstamp.ui.theme.TextMain
import com.syntaxerror.readingstamp.ui.theme.TextSub
import java.io.File

/** 전화나 다른 앱 때문에 녹음이 저절로 멈췄을 때 보이는 말. */
private const val INTERRUPTED_MESSAGE = "전화나 다른 앱 때문에 잠깐 멈췄어요. 이어서 하려면 단추를 눌러요"

/** 원어민 읽기 앞에서 녹음을 일시정지했을 때 잠깐 보이는 말([rememberPauseRecordingForSpeech]). */
private const val PAUSED_FOR_SPEECH_MESSAGE = "녹음을 잠깐 멈췄어요"

/**
 * 녹음 판. 오늘 읽기와 상세의 '녹음 다시 올리기'가 함께 쓴다. 녹음은 녹음 서비스가 하므로, 이 판이 화면에서 사라져도
 * 녹음은 이어지고 다시 그리면 [state]대로 보인다.
 *
 * - 녹음 전(IDLE): 큰 단추로 시작한다. 마지막 녹음이 실패했으면 까닭을 보인다.
 * - 녹음 중·일시정지: 시간과 큰 단추(일시정지·이어서), [끝내기]. 9분부터 "1분 남았어요", 전화·다른 앱 때문에 멈추면 그 안내.
 * - 멈춤(STOPPED): 미리 듣기와 [다시 녹음]·[저장하기]. [다시 녹음]은 지금 녹음을 버리므로 한 번 더 묻는다. [onRetake]가
 *   null이면 [다시 녹음]을 달지 않는다. [onDiscard]가 있으면 한 번 더 물은 뒤 녹음을 버리는 단추도 단다.
 *
 * @param player 미리 듣기 재생기. 미리 듣기가 끝나면(STOPPED가 아니게 되면) 멈춘다.
 * @param saving 저장하는 중이면 단추를 막고 [저장하기]에 도는 표시를 보인다.
 */
@Composable
fun RecordingPanel(
    state: RecordingUiState,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onSave: () -> Unit,
    onRetake: (() -> Unit)?,
    player: AudioPlayerManager,
    modifier: Modifier = Modifier,
    saving: Boolean = false,
    onDiscard: (() -> Unit)? = null
) {
    val preview = state.previewFile.takeIf { state.phase == RecordingPhase.STOPPED }
    LaunchedEffect(preview) {
        if (preview == null) player.stop()
    }
    // 녹음하는 동안은 화면이 꺼지지 않게 한다(꺼져도 녹음은 이어진다).
    KeepScreenOn(state.phase == RecordingPhase.RECORDING)

    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = formatTimer((state.elapsedMs / 1000L).toInt()),
                fontSize = 46.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.SansSerif,
                letterSpacing = 1.sp,
                color = TextMain
            )
            PhaseBadge(state.phase)
        }

        StatusLines(state)

        Spacer(Modifier.height(14.dp))
        when (state.phase) {
            RecordingPhase.IDLE -> IdleControls(onStart = onStart, enabled = !saving)
            RecordingPhase.RECORDING, RecordingPhase.PAUSED -> RecordingControls(
                paused = state.phase == RecordingPhase.PAUSED,
                onPause = onPause,
                onResume = onResume,
                onStop = onStop
            )

            RecordingPhase.STOPPED -> StoppedControls(
                preview = preview,
                player = player,
                saving = saving,
                onSave = onSave,
                onRetake = onRetake,
                onDiscard = onDiscard
            )
        }
    }
}

/**
 * 원어민 읽기(TTS)를 하기 전에 부를 것을 만든다. 원어민 읽기는 오디오 포커스를 잡지 않아서 녹음 중이면 그 소리가 아이
 * 녹음에 들어간다(재생기는 포커스를 잡아 녹음이 저절로 멈춘다). 그래서 녹음 중이면 녹음을 일시정지하고
 * "녹음을 잠깐 멈췄어요"를 잠깐 보인다. 바텀시트 위에서도 보이게 토스트로 알린다. 아이는 녹음 판의 [이어서]로 잇는다.
 * 원어민 읽기를 하는 곳(원어민 듣기, 단어 창의 발음 듣기, 설정의 미리듣기)은 모두 이것을 먼저 부른다.
 */
@Composable
fun rememberPauseRecordingForSpeech(): () -> Unit {
    val context = LocalContext.current
    return remember(context) {
        val recorder = (context.applicationContext as RecorderHubOwner).recorder
        val pauseForSpeech: () -> Unit = {
            if (recorder.pauseIfRecording()) {
                Toast.makeText(context, PAUSED_FOR_SPEECH_MESSAGE, Toast.LENGTH_SHORT).show()
            }
        }
        pauseForSpeech
    }
}

/**
 * 다른 녹음이 진행 중이라 이 판을 쓸 수 없을 때 대신 보이는 안내. [actionLabel]이 있으면 그 녹음으로 가는 단추를 단다.
 */
@Composable
fun RecordingElsewhereNotice(
    text: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: () -> Unit = {}
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(text = text, style = MaterialTheme.typography.bodyMedium, color = TextSub)
        if (actionLabel != null) {
            Spacer(Modifier.height(10.dp))
            PanelButton(text = actionLabel, onClick = onAction, filled = true, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun PhaseBadge(phase: RecordingPhase) {
    val (label, background, ink) = when (phase) {
        RecordingPhase.RECORDING -> Triple("녹음 중", Coral.copy(alpha = 0.12f), Coral)
        RecordingPhase.PAUSED -> Triple("일시정지", CoralSoft, TextSub)
        RecordingPhase.STOPPED -> Triple("미리 듣기", BlueSoft, Blue)
        RecordingPhase.IDLE -> return
    }
    Spacer(Modifier.width(8.dp))
    Surface(shape = RoundedCornerShape(50), color = background) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (phase == RecordingPhase.RECORDING) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(Coral)
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = ink
            )
        }
    }
}

/** 판 가운데에 띄우는 안내 한 줄. */
private class StatusLine(val text: String, val ink: Color, val background: Color)

@Composable
private fun StatusLines(state: RecordingUiState) {
    val lines = buildList {
        when (state.phase) {
            RecordingPhase.IDLE -> state.error?.let { add(StatusLine(it, ErrorRed, CoralSoft)) }
            RecordingPhase.RECORDING, RecordingPhase.PAUSED -> {
                if (state.interrupted != null) add(StatusLine(INTERRUPTED_MESSAGE, CompareInk, AmberSoft))
                if (state.warning) add(StatusLine("1분 남았어요", Coral, CoralSoft))
            }

            RecordingPhase.STOPPED ->
                if (state.limitReached) add(StatusLine("10분이 되어 녹음을 멈췄어요", CompareInk, AmberSoft))
        }
    }
    lines.forEach { line ->
        Spacer(Modifier.height(6.dp))
        Surface(shape = RoundedCornerShape(Dimens.smallCorner), color = line.background) {
            Text(
                text = line.text,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = line.ink,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun IdleControls(onStart: () -> Unit, enabled: Boolean) {
    BigRoundButton(onClick = onStart, enabled = enabled, color = Coral) {
        Icon(Icons.Rounded.Mic, contentDescription = "녹음 시작", tint = Color.White, modifier = Modifier.size(34.dp))
    }
    Spacer(Modifier.height(10.dp))
    Text(
        text = "빨간 단추를 누르면 바로 녹음이 시작돼요 · 최대 10분",
        style = MaterialTheme.typography.labelSmall,
        color = TextSub,
        textAlign = TextAlign.Center
    )
}

@Composable
private fun RecordingControls(
    paused: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BigRoundButton(
                onClick = if (paused) onResume else onPause,
                color = if (paused) Coral else Blue
            ) {
                Icon(
                    imageVector = if (paused) Icons.Rounded.Mic else Icons.Rounded.Pause,
                    contentDescription = if (paused) "이어서 녹음" else "일시정지",
                    tint = Color.White,
                    modifier = Modifier.size(34.dp)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (paused) "이어서" else "일시정지",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextMain
            )
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            PanelButton(text = "끝내기", onClick = onStop, filled = false)
        }
    }
    Spacer(Modifier.height(8.dp))
    Text(
        text = "다 읽었으면 [끝내기]를 눌러 들어 봐요",
        style = MaterialTheme.typography.labelSmall,
        color = TextSub,
        textAlign = TextAlign.Center
    )
}

@Composable
private fun StoppedControls(
    preview: File?,
    player: AudioPlayerManager,
    saving: Boolean,
    onSave: () -> Unit,
    onRetake: (() -> Unit)?,
    onDiscard: (() -> Unit)?
) {
    val playing by player.isPlaying.collectAsStateWithLifecycle()
    val previewPlaying = playing && preview != null && player.isCurrent(preview)
    if (preview != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                onClick = { player.toggle(preview) },
                modifier = Modifier.size(52.dp),
                shape = CircleShape,
                color = Blue
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (previewPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (previewPlaying) "미리 듣기 일시정지" else "미리 듣기",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            AudioScrubber(player = player, file = preview, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
    }
    // [다시 녹음]은 [저장하기] 바로 옆에 같은 크기로 있고 지금 녹음을 되돌릴 수 없게 버린다. 잘못 눌러도 잃지 않게 한 번 더 묻는다.
    var confirmRetake by rememberSaveable { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (onRetake != null) {
            PanelButton(
                text = "다시 녹음",
                onClick = { confirmRetake = true },
                filled = false,
                enabled = !saving,
                modifier = Modifier.weight(1f)
            )
        }
        PanelButton(
            text = "저장하기",
            onClick = onSave,
            filled = true,
            enabled = !saving,
            busy = saving,
            color = Success,
            modifier = Modifier.weight(1f)
        )
    }
    if (confirmRetake && onRetake != null) {
        AlertDialog(
            onDismissRequest = { confirmRetake = false },
            title = { Text("지금 녹음을 버리고 다시 녹음할까요?") },
            text = { Text("버린 녹음은 되돌릴 수 없어요.", color = TextSub) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRetake = false
                        onRetake()
                    }
                ) { Text("다시 녹음", color = ErrorRed) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRetake = false }) { Text("취소") }
            }
        )
    }
    if (onDiscard != null) {
        var confirmDiscard by rememberSaveable { mutableStateOf(false) }
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = { confirmDiscard = true }, enabled = !saving) {
            Text("녹음 버리기", style = MaterialTheme.typography.labelMedium, color = TextSub)
        }
        if (confirmDiscard) {
            AlertDialog(
                onDismissRequest = { confirmDiscard = false },
                title = { Text("녹음을 버릴까요?") },
                text = { Text("버린 녹음은 되돌릴 수 없어요.", color = TextSub) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmDiscard = false
                            onDiscard()
                        }
                    ) { Text("버리기", color = ErrorRed) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDiscard = false }) { Text("취소") }
                }
            )
        }
    }
}

@Composable
private fun BigRoundButton(
    onClick: () -> Unit,
    color: Color,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(76.dp),
        shape = CircleShape,
        color = if (enabled) color else color.copy(alpha = 0.4f)
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
private fun PanelButton(
    text: String,
    onClick: () -> Unit,
    filled: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
    color: Color = Blue
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = if (filled) color else CardWhite,
        border = if (filled) null else BorderStroke(1.dp, CardBorder)
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = if (filled) Color.White else color
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = when {
                    !enabled && !busy -> TextSub.copy(alpha = 0.5f)
                    filled -> Color.White
                    else -> TextMain
                }
            )
        }
    }
}
