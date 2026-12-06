package com.syntaxerror.readingstamp.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/**
 * 부모 모드 곱셈 퀴즈.
 * 아이가 설정을 바꾸거나 기록을 지우지 못하도록 간단한 확인 절차를 둔다.
 */
@Composable
fun ParentQuizDialog(
    onDismiss: () -> Unit,
    onSuccess: () -> Unit,
    title: String = "부모님 확인",
    message: String = "아이 오조작을 막기 위해 곱셈 문제를 풀어 주세요."
) {
    val left = remember { (3..9).random() }
    val right = remember { (3..9).random() }
    var input by remember { mutableStateOf("") }
    var hasError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(message, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "$left × $right = ?",
                    style = MaterialTheme.typography.headlineMedium
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it.filter(Char::isDigit).take(3)
                        hasError = false
                    },
                    singleLine = true,
                    isError = hasError,
                    label = { Text("정답") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = if (hasError) {
                        { Text("다시 계산해 볼까요?") }
                    } else {
                        null
                    }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (input.toIntOrNull() == left * right) onSuccess() else hasError = true
            }) { Text("확인") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}
