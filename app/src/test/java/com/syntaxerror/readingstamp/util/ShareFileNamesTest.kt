package com.syntaxerror.readingstamp.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 공유하는 녹음의 파일 이름(추가 설계 5.1). 받는 쪽에서 읽을 수 있게 `또박리딩_<날짜>_<제목 앞부분>.m4a`로 짓는다.
 * 제목 앞부분은 20자를 넘지 않는 데까지 낱말 단위로 붙이고, 파일 이름에 못 쓰는 글자는 뺀다.
 * 요약 그림 카드의 이름(`또박리딩_<날짜>_<제목 앞부분>_요약.png`)도 같은 규칙이다.
 */
class ShareFileNamesTest {

    @Test
    fun `파일 이름에 날짜와 제목 앞부분이 낱말 단위로 들어간다`() {
        assertEquals(
            "또박리딩_2026-12-07_The Spider That.m4a",
            ShareFileNames.audioName("2026-12-07", "The Spider That Lives Underwater")
        )
    }

    @Test
    fun `띄어쓰기 없는 긴 제목은 20자에서 자른다`() {
        assertEquals(
            "또박리딩_2026-12-07_가나다라마바사아자차카타파하가나다라마바.m4a",
            ShareFileNames.audioName("2026-12-07", "가나다라마바사아자차카타파하가나다라마바사아")
        )
    }

    @Test
    fun `파일 이름에 못 쓰는 글자는 뺀다`() {
        assertEquals("또박리딩_2026-12-07_AB C.m4a", ShareFileNames.audioName("2026-12-07", "A/B: C?"))
    }

    @Test
    fun `제목이 비면 날짜만 쓴다`() {
        assertEquals("또박리딩_2026-12-07.m4a", ShareFileNames.audioName("2026-12-07", " .."))
    }

    @Test
    fun `못 쓰는 글자 아홉 가지와 제어 문자를 모두 뺀다`() {
        assertEquals(
            "또박리딩_2026-12-07_abcdefghij.m4a",
            ShareFileNames.audioName("2026-12-07", "a\\b/c:d*e?f\"g<h>i|j")
        )
        assertEquals(
            "또박리딩_2026-12-07_Bear Hunt.m4a",
            ShareFileNames.audioName("2026-12-07", "\u0007Bear\u0000 Hunt\u007F")
        )
    }

    @Test
    fun `자른 끝에 남은 점은 떼서 확장자 앞에 점이 겹치지 않는다`() {
        // 낱말 단위로 자른 끝이 말줄임표다. 떼지 않으면 "It....m4a"가 된다.
        assertEquals(
            "또박리딩_2026-12-07_Wait for It.m4a",
            ShareFileNames.audioName("2026-12-07", "Wait for It... Something Big")
        )
        // 띄어쓰기 없는 긴 낱말을 20자에서 잘랐는데 20번째 글자가 점이다.
        assertEquals(
            "또박리딩_2026-12-07_가나다라마바사아자차카타파하가나다라마.m4a",
            ShareFileNames.audioName("2026-12-07", "가나다라마바사아자차카타파하가나다라마.바사")
        )
    }

    @Test
    fun `약어의 점은 이름 가운데에 남고 확장자 앞에는 점이 겹치지 않는다`() {
        val name = ShareFileNames.audioName("2026-12-07", "Mr. Kim and the Big Red Ball")

        assertEquals("또박리딩_2026-12-07_Mr. Kim and the Big.m4a", name)
        assertFalse(name.contains(".."))
        assertTrue(name.endsWith(".m4a"))
    }

    @Test
    fun `20자는 글자 수로 세고 긴 낱말을 자를 때 이모지를 반으로 가르지 않는다`() {
        // 이모지 하나는 자바 문자열로 두 칸이다. 칸 수로 자르면 21번째 칸에서 이모지가 반으로 갈린다.
        assertEquals(
            "또박리딩_2026-12-07_가" + "🦖".repeat(19) + ".m4a",
            ShareFileNames.audioName("2026-12-07", "가" + "🦖".repeat(20))
        )
    }

    // ---------------------------------------------------------------- 요약 그림 카드

    @Test
    fun `요약 그림 카드 이름은 날짜와 제목 앞부분 뒤에 요약을 붙인 png다`() {
        // "The Spider That"이 15자이고 "Lives"를 붙이면 21자라 거기서 끊는다.
        assertEquals(
            "또박리딩_2026-12-08_The Spider That_요약.png",
            ShareFileNames.cardName("2026-12-08", "The Spider That Lives Underwater")
        )
    }

    @Test
    fun `카드 이름도 제목이 비면 날짜만 쓴다`() {
        assertEquals("또박리딩_2026-12-08_요약.png", ShareFileNames.cardName("2026-12-08", ""))
        assertEquals("또박리딩_2026-12-08_요약.png", ShareFileNames.cardName("2026-12-08", " .."))
    }

    @Test
    fun `카드 이름에서도 못 쓰는 글자는 빠지고 자른 끝의 점은 떼어진다`() {
        assertEquals("또박리딩_2026-12-08_AB C_요약.png", ShareFileNames.cardName("2026-12-08", "A/B: C"))
        assertEquals(
            "또박리딩_2026-12-08_Wait for It_요약.png",
            ShareFileNames.cardName("2026-12-08", "Wait for It... Something Big")
        )
    }

    @Test
    fun `카드 이름은 녹음 이름과 같은 제목 앞부분을 쓴다`() {
        listOf(
            "Mr. Kim and the Big Red Ball",
            "가나다라마바사아자차카타파하가나다라마바사아",
            "가" + "🦖".repeat(20),
            "\u0007Bear\u0000 Hunt\u007F",
            ""
        ).forEach { title ->
            val audioStem = ShareFileNames.audioName("2026-12-08", title).removeSuffix(".m4a")
            assertEquals(title, "${audioStem}_요약.png", ShareFileNames.cardName("2026-12-08", title))
        }
    }
}
