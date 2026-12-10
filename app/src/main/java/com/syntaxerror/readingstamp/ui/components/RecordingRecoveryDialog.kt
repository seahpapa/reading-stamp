package com.syntaxerror.readingstamp.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.syntaxerror.readingstamp.media.recording.Take
import com.syntaxerror.readingstamp.media.recording.TakePurpose
import com.syntaxerror.readingstamp.ui.theme.ErrorRed
import com.syntaxerror.readingstamp.ui.theme.TextMain
import com.syntaxerror.readingstamp.ui.theme.TextSub

/**
 * 앱이 녹음 중에 끝났다가 다시 열렸을 때 남은 녹음 묶음을 어떻게 할지 묻는다(설계 6.2).
 * [이어서 하기]는 새 조각을 열어 이어 녹음하고, [저장하기]는 지금까지 녹음한 것을 미리 듣기로 열고, [버리기]는 한 번 더 물은 뒤
 * 지운다. 아이가 녹음을 잃지 않게 바깥을 눌러도 닫히지 않는다.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecordingRecoveryDialog(
    take: Take,
    onResume: () -> Unit,
    onOpen: () -> Unit,
    onDiscard: () -> Unit
) {
    var confirmDiscard by rememberSaveable(take.id) { mutableStateOf(false) }
    val properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("녹음을 버릴까요?") },
            text = { Text("버린 녹음은 되돌릴 수 없어요.", color = TextSub) },
            confirmButton = {
                TextButton(onClick = onDiscard) { Text("버리기", color = ErrorRed) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text("취소") }
            },
            properties = DialogProperties(dismissOnClickOutside = false)
        )
        return
    }

    AlertDialog(
        onDismissRequest = {},
        title = { Text("저장 안 된 녹음이 있어요") },
        text = {
            Column {
                Text(text = describe(take), style = MaterialTheme.typography.bodyMedium, color = TextMain)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "이어서 녹음하거나, 지금까지 녹음한 것을 들어 보고 저장할 수 있어요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSub
                )
            }
        },
        confirmButton = {
            // 글자 1.3 × 폭 360dp에서는 세 단추가 한 줄에 안 들어가 "이어서 하기"가 두 줄로 꺾였다: 모자라면 다음 줄로 내린다.
            FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { confirmDiscard = true }) { Text("버리기", color = TextSub) }
                TextButton(onClick = onOpen) { Text("저장하기") }
                Button(onClick = onResume) { Text("이어서 하기") }
            }
        },
        properties = properties
    )
}

private fun describe(take: Take): String {
    val title = take.draft.title.trim()
    return when {
        take.purpose == TakePurpose.RERECORD && title.isNotEmpty() -> "‘$title’에 다시 올리던 녹음이 저장되지 않았어요."
        take.purpose == TakePurpose.RERECORD -> "다시 올리던 녹음이 저장되지 않았어요."
        title.isNotEmpty() -> "‘$title’ 녹음이 저장되지 않았어요."
        else -> "오늘 읽기 녹음이 저장되지 않았어요."
    }
}
