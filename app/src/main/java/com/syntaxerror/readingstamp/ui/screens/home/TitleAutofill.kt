package com.syntaxerror.readingstamp.ui.screens.home

/**
 * 제목 칸 자동 채우기(추가 설계 5.2·9.2).
 *
 * 사진에서 찾은 제목 후보([com.syntaxerror.readingstamp.media.ExtractedText.titleCandidate])는 칸이 비었거나 앞서
 * 자동으로 넣은 제목일 때만 넣는다. 아이가 한 글자라도 고치면(최근 제목 칩을 누른 것도) 그때부터는 후보가 칸을 바꾸지 않는다.
 * 제목은 60자까지다.
 */
object TitleAutofill {

    /** 제목 칸에 넣을 수 있는 글자 수. */
    const val MAX_LENGTH = 60

    /** 제목 칸. [auto]는 [text]가 사진의 제목 후보로 넣은 것이고 아이가 아직 손대지 않았다는 뜻이다. */
    data class TitleState(val text: String = "", val auto: Boolean = false)

    /**
     * 새 제목 후보([candidate], 없으면 null)를 받았다.
     * - 칸이 비었거나 자동 제목이면 후보로 바꾼다(60자까지).
     * - 후보가 없으면 자동 제목은 비우고, 아이가 친 제목은 그대로 둔다.
     */
    fun onCandidate(state: TitleState, candidate: String?): TitleState {
        if (!state.auto && state.text.isNotBlank()) return state
        val title = candidate?.take(MAX_LENGTH)?.takeIf { it.isNotBlank() }
        return when {
            title != null -> TitleState(title, auto = true)
            state.auto -> TitleState()
            else -> state
        }
    }

    /**
     * 아이가 제목을 고쳤다(최근 제목 칩을 누른 것도). 그 뒤로는 후보가 칸을 바꾸지 않는다.
     * 앞 상태와 상관없이 고친 글이 새 제목이다([state]는 [onCandidate]와 짝을 맞춘 자리다).
     */
    fun onUserEdit(state: TitleState, text: String): TitleState = TitleState(text.take(MAX_LENGTH), auto = false)
}
