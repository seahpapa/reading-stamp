package com.syntaxerror.readingstamp.ui.screens.home

import com.syntaxerror.readingstamp.ui.screens.home.TitleAutofill.TitleState
import org.junit.Assert.assertEquals
import org.junit.Test

/** 제목 칸 자동 채우기(추가 설계 5.2·9.2): 사진의 제목 후보는 아이가 친 제목을 덮지 않는다. */
class TitleAutofillTest {

    @Test
    fun `비어 있는 제목에 후보가 들어간다`() {
        assertEquals(TitleState("The Spider", auto = true), TitleAutofill.onCandidate(TitleState(), "The Spider"))
    }

    @Test
    fun `아이가 친 제목은 후보가 덮지 않는다`() {
        assertEquals(TitleState("우리 책", false), TitleAutofill.onCandidate(TitleState("우리 책", false), "The Spider"))
        // 후보가 없어져도(사진을 모두 뺐다) 아이가 친 제목은 남는다.
        assertEquals(TitleState("우리 책", false), TitleAutofill.onCandidate(TitleState("우리 책", false), null))
    }

    @Test
    fun `손대지 않은 자동 제목은 새 후보로 바뀐다`() {
        assertEquals(TitleState("B", true), TitleAutofill.onCandidate(TitleState("A", true), "B"))
    }

    @Test
    fun `자동 제목은 후보가 없어지면 비운다`() {
        assertEquals(TitleState(), TitleAutofill.onCandidate(TitleState("A", true), null))
    }

    @Test
    fun `한 글자라도 고치면 그 뒤 후보는 들어가지 않는다`() {
        val edited = TitleAutofill.onUserEdit(TitleState("A", true), "AB")

        assertEquals(TitleState("AB", false), TitleAutofill.onCandidate(edited, "C"))
    }

    @Test
    fun `제목 칸은 60자까지다`() {
        val long = "A".repeat(61)

        assertEquals(TitleState("A".repeat(60), auto = true), TitleAutofill.onCandidate(TitleState(), long))
        assertEquals(TitleState("A".repeat(60), auto = false), TitleAutofill.onUserEdit(TitleState(), long))
    }
}
