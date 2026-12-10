package com.syntaxerror.readingstamp.ui.words

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import com.syntaxerror.readingstamp.ui.components.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syntaxerror.readingstamp.data.model.formatFriendlyDate
import com.syntaxerror.readingstamp.data.model.toDbDate
import com.syntaxerror.readingstamp.data.repository.LookedUpWord
import com.syntaxerror.readingstamp.data.repository.SettingsRepository
import com.syntaxerror.readingstamp.data.repository.WordHistoryRepository
import com.syntaxerror.readingstamp.translate.WordTranslator
import com.syntaxerror.readingstamp.ui.components.SectionCard
import com.syntaxerror.readingstamp.ui.theme.Blue
import com.syntaxerror.readingstamp.ui.theme.CardBorder
import com.syntaxerror.readingstamp.ui.theme.CardWhite
import com.syntaxerror.readingstamp.ui.theme.Dimens
import com.syntaxerror.readingstamp.ui.theme.TextMain
import com.syntaxerror.readingstamp.ui.theme.TextSub
import java.time.Instant
import java.time.ZoneId

/**
 * 단어 찾기와 찾아본 단어(추가 설계 5.5). 아이 홈의 '단어 찾기' 입구로 여는 아이 화면이다. 부모 화면으로 가는 길은 없다.
 *
 * - 영어 단어를 치고 [찾기]를 누르면 단어 창이 뜨고 뜻이 저절로 나온다(기기 안 번역, [translator]). 문장이 없으므로
 *   [이 문장 번역 보기]는 없다. 영어 글자가 없으면 "영어 단어를 넣어 주세요".
 * - 그 아래 찾아본 단어 목록(최근 것부터): 단어 아래에 남은 뜻, 누르면 단어 창, 하나씩 지우기, [모두 지우기](확인 창).
 */
@Composable
fun WordSearchScreen(
    history: WordHistoryRepository,
    settings: SettingsRepository,
    translator: WordTranslator,
    onBack: () -> Unit
) {
    val words by history.words.collectAsStateWithLifecycle()
    val wordSheet = rememberWordSheetState(history)
    val speakWord = rememberWordSpeaker(settings)
    val keyboard = LocalSoftwareKeyboardController.current

    var query by rememberSaveable { mutableStateOf("") }
    var showError by rememberSaveable { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    val search: () -> Unit = {
        val word = WordTokens.normalize(query)
        if (word == null) {
            showError = true
        } else {
            showError = false
            keyboard?.hide()
            wordSheet.open(word)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
            }
            Text(
                text = "단어 찾기",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextMain
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(
                start = Dimens.screenPadding,
                end = Dimens.screenPadding,
                bottom = Dimens.screenBottom
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                SearchCard(
                    query = query,
                    showError = showError,
                    onQueryChange = {
                        query = it
                        showError = false
                    },
                    onSearch = search
                )
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "찾아본 단어",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextMain,
                        modifier = Modifier.weight(1f)
                    )
                    if (words.isNotEmpty()) {
                        TextButton(
                            onClick = { confirmClear = true },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("모두 지우기", color = TextSub)
                        }
                    }
                }
            }

            if (words.isEmpty()) {
                item {
                    Text(
                        text = "아직 찾아본 단어가 없어요. 단어 창을 열면 여기에 남아요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSub,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                    )
                }
            } else {
                items(words, key = { it.word }) { entry ->
                    LookedUpWordRow(
                        entry = entry,
                        onOpen = { wordSheet.open(entry.word) },
                        onRemove = { history.remove(entry.word) }
                    )
                }
            }
        }
    }

    WordSheet(state = wordSheet, translator = translator, onSpeak = speakWord)

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("찾아본 단어를 모두 지울까요?") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmClear = false
                        history.clear()
                    }
                ) { Text("지우기") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("취소") }
            }
        )
    }
}

/** 영어 단어 입력칸과 [찾기]. 자판은 영어(ASCII)로 연다. */
@Composable
private fun SearchCard(
    query: String,
    showError: Boolean,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit
) {
    SectionCard {
        Text(
            text = "모르는 영어 단어를 넣어 보세요",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = TextMain
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("예: spider", color = TextSub) },
            isError = showError,
            supportingText = if (showError) {
                { Text("영어 단어를 넣어 주세요") }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            shape = RoundedCornerShape(Dimens.fieldCorner),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = CardWhite,
                unfocusedContainerColor = CardWhite,
                focusedBorderColor = Blue,
                unfocusedBorderColor = CardBorder,
                focusedTextColor = TextMain,
                unfocusedTextColor = TextMain,
                cursorColor = Blue
            )
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onSearch,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            shape = RoundedCornerShape(Dimens.buttonCorner),
            colors = ButtonDefaults.buttonColors(containerColor = Blue)
        ) {
            Text("찾기", fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * 찾아본 단어 한 줄: 단어, 남은 뜻(있으면 한 줄), 찾은 횟수와 마지막으로 찾은 날. 누르면 단어 창, 끝의 X는 이 단어만 지운다.
 * 뜻은 단어 창이 번역해 보였을 때 남는다. 옛 목록의 단어는 다시 찾아 단어 창을 열 때까지 뜻이 없다.
 */
@Composable
private fun LookedUpWordRow(entry: LookedUpWord, onOpen: () -> Unit, onRemove: () -> Unit) {
    Surface(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = CardWhite,
        border = BorderStroke(1.dp, CardBorder)
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = entry.word,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextMain
                )
                entry.meaning?.takeIf { it.isNotBlank() }?.let { meaning ->
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = meaning,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMain,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${entry.count}번 찾아봤어요 · ${lookedUpDay(entry.lastAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSub
                )
            }
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = onRemove) {
                Icon(Icons.Rounded.Close, contentDescription = "${entry.word} 지우기", tint = TextSub)
            }
        }
    }
}

/** 마지막으로 찾은 날: "12월 6일 (토)". */
private fun lookedUpDay(lastAt: Long): String =
    formatFriendlyDate(Instant.ofEpochMilli(lastAt).atZone(ZoneId.systemDefault()).toLocalDate().toDbDate())
