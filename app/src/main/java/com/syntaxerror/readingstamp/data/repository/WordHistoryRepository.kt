package com.syntaxerror.readingstamp.data.repository

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 찾아본 단어 하나: 정리한 단어, 마지막으로 찾은 때(ms), 찾은 횟수. */
@Serializable
data class LookedUpWord(val word: String, val lastAt: Long, val count: Int)

/**
 * 찾아본 단어(추가 설계 5.5). 단어 창을 열 때마다 그 단어를 남긴다.
 *
 * - 최근에 찾은 것부터 둔다. 같은 단어는 하나로 합쳐 횟수를 늘리고 찾은 때를 바꾼 뒤 맨 앞으로 옮긴다.
 * - [MAX]개를 넘으면 가장 오래전에 찾은 것(맨 끝)부터 버린다. 찾은 때마다 맨 앞으로 오므로 맨 끝이 `lastAt`이 가장 오랜
 *   것이다. 기기 시계를 뒤로 돌려도 방금 찾은 단어가 버려지지 않게 `lastAt`을 다시 견주지 않고 찾은 차례를 따른다.
 * - 이 기기의 SharedPreferences 파일 [PREFS]에 JSON으로 둔다. DB 표가 아니고 백업에도 넣지 않는다(1단계).
 *
 * 화면 스레드에서 불러도 된다. 300개의 짧은 JSON이고 파일 쓰기는 apply로 뒤에서 한다.
 */
class WordHistoryRepository(context: Context, private val now: () -> Long = System::currentTimeMillis) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _words = MutableStateFlow(read())

    /** 찾아본 단어, 최근 것부터. */
    val words: StateFlow<List<LookedUpWord>> = _words.asStateFlow()

    /** [word](정리한 단어)를 찾았다. 이미 있으면 횟수를 하나 늘린다. 빈 단어는 남기지 않는다. */
    @Synchronized
    fun record(word: String) {
        if (word.isBlank()) return
        val current = _words.value
        val count = current.firstOrNull { it.word == word }?.count ?: 0
        val others = current.filter { it.word != word }
        save(listOf(LookedUpWord(word, now(), count + 1)) + others.take(MAX - 1))
    }

    /** [word] 하나를 지운다. */
    @Synchronized
    fun remove(word: String) {
        save(_words.value.filter { it.word != word })
    }

    /** 모두 지운다. */
    @Synchronized
    fun clear() {
        save(emptyList())
    }

    private fun save(words: List<LookedUpWord>) {
        _words.value = words
        prefs.edit().putString(KEY_WORDS, json.encodeToString(words)).apply()
    }

    /** 남긴 목록. 없거나 읽을 수 없으면(깨진 글) 빈 목록이다. */
    private fun read(): List<LookedUpWord> {
        val stored = prefs.getString(KEY_WORDS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<LookedUpWord>>(stored) }
            .getOrDefault(emptyList())
            .filter { it.word.isNotBlank() }
            .distinctBy { it.word }
            .take(MAX)
    }

    companion object {
        const val MAX = 300
        const val PREFS = "word_history"

        /** [PREFS] 안에서 목록 JSON을 담는 키. */
        internal const val KEY_WORDS = "words"

        private val json = Json { ignoreUnknownKeys = true }
    }
}
