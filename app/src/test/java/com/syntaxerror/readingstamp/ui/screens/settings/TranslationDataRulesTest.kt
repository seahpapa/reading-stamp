package com.syntaxerror.readingstamp.ui.screens.settings

import com.syntaxerror.readingstamp.translate.Failure
import com.syntaxerror.readingstamp.translate.ModelState
import org.junit.Assert.assertEquals
import org.junit.Test

/** 설정의 '번역 데이터' 줄 규칙: 상태 글자와, 줄을 눌렀을 때 할 일. */
class TranslationDataRulesTest {

    @Test
    fun `상태 글자는 번역 데이터의 상태를 말한다`() {
        assertEquals("받음", TranslationDataRules.statusLabel(ModelState.Ready))
        assertEquals("받는 중…", TranslationDataRules.statusLabel(ModelState.Downloading))
        assertEquals("받지 않음", TranslationDataRules.statusLabel(ModelState.Missing))
        assertEquals("받지 못함", TranslationDataRules.statusLabel(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED)))
        assertEquals("받지 못함", TranslationDataRules.statusLabel(ModelState.Failed(Failure.OTHER)))
        assertEquals("쓸 수 없음", TranslationDataRules.statusLabel(ModelState.Unavailable))
    }

    @Test
    fun `부제는 기본 설명이고 받는 중이거나 받지 못했거나 쓸 수 없으면 그 까닭을 보인다`() {
        val plain = "한국어 뜻·번역에 쓰는 기기 안 데이터 (약 40MB)"
        assertEquals(plain, TranslationDataRules.SUBTITLE)
        for (state in listOf(ModelState.Ready, ModelState.Missing, ModelState.Unknown, ModelState.Checking)) {
            assertEquals(plain, TranslationDataRules.subtitle(state))
        }
        assertEquals(
            "한국어 번역 데이터를 받고 있어요 (약 40MB, 한 번만)",
            TranslationDataRules.subtitle(ModelState.Downloading)
        )
        assertEquals(
            "인터넷에 연결되면 번역 데이터를 한 번 받아요",
            TranslationDataRules.subtitle(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED))
        )
        assertEquals("번역 데이터를 받지 못했어요", TranslationDataRules.subtitle(ModelState.Failed(Failure.OTHER)))
        assertEquals("이 기기에서는 번역을 쓸 수 없어요", TranslationDataRules.subtitle(ModelState.Unavailable))
    }

    @Test
    fun `아직 확인하지 못한 동안은 확인 중이라고 보인다`() {
        assertEquals("확인 중…", TranslationDataRules.statusLabel(ModelState.Unknown))
        assertEquals("확인 중…", TranslationDataRules.statusLabel(ModelState.Checking))
    }

    @Test
    fun `없거나 받지 못했으면 눌러서 받고 있으면 눌러서 지울지 묻는다`() {
        assertEquals(TranslationDataRules.Action.DOWNLOAD, TranslationDataRules.action(ModelState.Missing))
        assertEquals(TranslationDataRules.Action.DOWNLOAD, TranslationDataRules.action(ModelState.Failed(Failure.OFFLINE_OR_BLOCKED)))
        assertEquals(TranslationDataRules.Action.DOWNLOAD, TranslationDataRules.action(ModelState.Failed(Failure.OTHER)))
        assertEquals(TranslationDataRules.Action.ASK_DELETE, TranslationDataRules.action(ModelState.Ready))
    }

    @Test
    fun `받는 중이거나 확인 중이거나 쓸 수 없으면 눌러도 할 일이 없다`() {
        for (state in listOf(ModelState.Unknown, ModelState.Checking, ModelState.Downloading, ModelState.Unavailable)) {
            assertEquals(TranslationDataRules.Action.NONE, TranslationDataRules.action(state))
        }
    }
}
