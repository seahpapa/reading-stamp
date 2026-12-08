package com.syntaxerror.readingstamp.ui.words

import com.syntaxerror.readingstamp.translate.ModelState
import com.syntaxerror.readingstamp.translate.Outcome
import com.syntaxerror.readingstamp.translate.TranslationTexts
import com.syntaxerror.readingstamp.translate.WordTranslator
import kotlinx.coroutines.flow.first

/** 뜻 줄(그리고 문장 번역 줄)이 지금 그릴 것. */
sealed interface MeaningLine {

    /** 번역을 기다리는 중: 작은 진행 표시. [note]가 있으면 그 곁에 보일 짧은 안내(번역 데이터를 받는 중이라는 것). */
    data class Loading(val note: String?) : MeaningLine

    /** 번역한 한국어 글. */
    data class Text(val text: String) : MeaningLine

    /** 짧은 안내 글. [canRetry]이면 [다시 시도] 단추를 함께 보인다. */
    data class Notice(val message: String, val canRetry: Boolean) : MeaningLine
}

/**
 * 단어 창·원어민 듣기 시트가 번역 줄을 그리고 이어 가는 규칙. 화면 없이 JVM에서 시험한다.
 * 번역 데이터를 받는 일 자체는 [WordTranslator]가 하고 창이 닫혀도 계속된다. 여기서는 창이 무엇을 보이고 언제 다시 묻는지만 정한다.
 */
object WordSheetRules {

    /**
     * 뜻 줄(문장 번역 줄도 같다)이 지금 그릴 것. [outcome]은 마지막으로 받은 번역 답(아직 없으면 null), [state]는 번역 데이터의 지금 상태.
     *
     * - 번역한 글이면 글. 아직 답이 없으면 진행 표시만.
     * - 번역 데이터를 준비하는 중이라는 답([Outcome.Preparing])이면 [state]를 본다: 받는 중이면 그 안내와 진행 표시, 받지 못했으면 안내와
     *   [다시 시도], 이 기기에서 쓸 수 없으면 안내만(다시 해 봐도 같다), 그 밖에는 진행 표시만(곧 받기가 시작되거나 준비가 끝난다).
     * - 번역하지 못했다는 답이면 그 안내(다시 시도는 답이 정한다).
     */
    fun meaningLine(outcome: Outcome?, state: ModelState): MeaningLine = when (outcome) {
        null -> MeaningLine.Loading(null)
        is Outcome.Translated -> MeaningLine.Text(outcome.text)
        is Outcome.Problem -> MeaningLine.Notice(outcome.message, canRetry = outcome.retryable)
        Outcome.Preparing -> when (state) {
            ModelState.Downloading -> MeaningLine.Loading(TranslationTexts.message(state))
            is ModelState.Failed -> MeaningLine.Notice(noticeFor(state), canRetry = true)
            ModelState.Unavailable -> MeaningLine.Notice(noticeFor(state), canRetry = false)
            ModelState.Unknown, ModelState.Checking, ModelState.Missing, ModelState.Ready -> MeaningLine.Loading(null)
        }
    }

    /** [state]의 안내 글. 안내가 있는 상태에서만 부른다. */
    private fun noticeFor(state: ModelState): String = TranslationTexts.message(state) ?: TranslationTexts.TRANSLATE_FAILED

    /**
     * [ask]로 번역을 한 번 묻고 답을 [onAnswer]로 알린다. 번역 데이터를 준비하는 중이라는 답([Outcome.Preparing])이면 [translator]의 상태가
     * Ready가 될 때까지 기다렸다가 **한 번** 다시 묻고 그 답도 알린다. 번역 데이터 상태가 바뀔 때마다 다시 묻지 않는다.
     *
     * - 받기에 실패하거나(Failed) 이 기기에서 쓸 수 없는(Unavailable) 동안에는 다시 묻지 않고 기다리기만 한다. 다시 묻는 것이 받기를
     *   새로 시작시키므로(Failed에서 [WordTranslator.ensureModel]을 부르면 새로 받는다) 실패가 이어질 때 저절로 되풀이하면 끝이 없다.
     *   [다시 시도]는 사용자가 누르는 일이고, 누르면 이 함수를 새로 부른다. 같은 창의 다른 줄이나 설정이 다시 받아 Ready가 되면 이 줄도
     *   이어서 번역한다.
     * - [WordTranslator]는 준비가 안 된 때에만 Preparing을 돌려주므로 다시 물은 답이 Ready인 채로 Preparing일 수는 없다(바쁘게 도는 일이
     *   없다).
     * - 부른 코루틴이 취소되면(창이 닫히면) 멈춘다. 번역 데이터 받기는 번역기의 것이라 멈추지 않는다.
     */
    suspend fun translateWhenReady(
        translator: WordTranslator,
        ask: suspend () -> Outcome,
        onAnswer: (Outcome) -> Unit
    ) {
        var outcome = ask()
        onAnswer(outcome)
        while (outcome == Outcome.Preparing) {
            translator.state.first { it == ModelState.Ready }
            outcome = ask()
            onAnswer(outcome)
        }
    }

    /**
     * [sentences]를 문장마다 차례로 번역해 [onEach]로 알린다(오는 대로, 문장 글과 함께). 번역 데이터를 준비하는 중이라 못 한 문장
     * ([Outcome.Preparing])은 [translateWhenReady]처럼 Ready가 될 때까지 기다렸다가 **그 문장들만** 다시 번역한다. 한 문장이 실패해도
     * 다음 문장으로 가고, 실패한 문장은 다시 묻지 않는다. 취소되면 멈춘다.
     */
    suspend fun translateAllWhenReady(
        translator: WordTranslator,
        sentences: List<String>,
        onEach: (sentence: String, outcome: Outcome) -> Unit
    ) {
        var pending = sentences
        while (pending.isNotEmpty()) {
            val batch = pending
            val waiting = mutableListOf<String>()
            translator.translateAll(batch) { index, outcome ->
                val sentence = batch[index]
                onEach(sentence, outcome)
                if (outcome == Outcome.Preparing) waiting += sentence
            }
            pending = waiting
            if (pending.isNotEmpty()) translator.state.first { it == ModelState.Ready }
        }
    }
}
