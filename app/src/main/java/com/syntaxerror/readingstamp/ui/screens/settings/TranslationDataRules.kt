package com.syntaxerror.readingstamp.ui.screens.settings

import com.syntaxerror.readingstamp.translate.ModelState
import com.syntaxerror.readingstamp.translate.TranslationTexts

/** 설정의 '번역 데이터' 줄 규칙. 화면 없이 JVM에서 시험한다. */
object TranslationDataRules {

    /** 줄의 기본 부제. */
    const val SUBTITLE = "한국어 뜻·번역에 쓰는 기기 안 데이터 (약 40MB)"

    /**
     * 줄의 부제. 받는 중이거나 받지 못했거나 쓸 수 없을 때는 그 까닭을 알리는 짧은 안내([TranslationTexts.message])를 보인다
     * (연결이 없을 때 눌러도 아무 일이 없어 보이지 않게). 그 밖에는 [SUBTITLE].
     */
    fun subtitle(state: ModelState): String = TranslationTexts.message(state) ?: SUBTITLE

    /** 줄을 눌렀을 때 할 일. */
    enum class Action {
        /** 눌러도 할 일이 없다(확인하는 중, 받는 중, 이 기기에서 쓸 수 없음). */
        NONE,

        /** 번역 데이터를 받는다(없거나 받지 못했을 때). */
        DOWNLOAD,

        /** 지울지 묻는다(받아 둔 데이터가 있을 때). */
        ASK_DELETE
    }

    /** 줄 오른쪽에 보일 상태 글자. */
    fun statusLabel(state: ModelState): String = when (state) {
        ModelState.Ready -> "받음"
        ModelState.Downloading -> "받는 중…"
        ModelState.Missing -> "받지 않음"
        is ModelState.Failed -> "받지 못함"
        ModelState.Unavailable -> "쓸 수 없음"
        ModelState.Unknown, ModelState.Checking -> "확인 중…"
    }

    /** 줄을 누르면 할 일. 받는 일은 한 번에 하나라서 받는 중에는 할 일이 없다. */
    fun action(state: ModelState): Action = when (state) {
        ModelState.Missing, is ModelState.Failed -> Action.DOWNLOAD
        ModelState.Ready -> Action.ASK_DELETE
        ModelState.Unknown, ModelState.Checking, ModelState.Downloading, ModelState.Unavailable -> Action.NONE
    }
}
