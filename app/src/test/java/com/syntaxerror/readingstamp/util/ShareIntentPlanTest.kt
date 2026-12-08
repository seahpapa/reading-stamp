package com.syntaxerror.readingstamp.util

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 공유에 무엇을 어떤 방식으로 담을지(추가 설계 5.1·9.1). 붙일 파일이 없으면 글만, 1개면 하나로(ACTION_SEND),
 * 2개 이상이면 여러 개로(ACTION_SEND_MULTIPLE) 보낸다. 여러 개일 때는 녹음이 먼저이고 사진은 기록의 차례 그대로다.
 */
class ShareIntentPlanTest {

    private val audio = File("share/또박리딩_2026-12-07_The Spider That.m4a")
    private val photo1 = File("photos/photo_1.jpg")
    private val photo2 = File("photos/photo_2.jpg")

    @Test
    fun `녹음도 사진도 없으면 글만 보낸다`() {
        assertEquals(
            ShareIntentPlan.Plan(ShareKind.TEXT_ONLY, "text/plain", emptyList()),
            ShareIntentPlan.plan(null, emptyList())
        )
    }

    @Test
    fun `녹음만 있으면 하나로 보낸다`() {
        assertEquals(
            ShareIntentPlan.Plan(ShareKind.SINGLE, "audio/mp4", listOf(audio)),
            ShareIntentPlan.plan(audio, emptyList())
        )
    }

    @Test
    fun `m4a로 담지 못해 원래 녹음(aac)을 보낼 때는 그 형식으로 알린다`() {
        val original = File("audio/reading_1765000000000.aac")

        assertEquals(
            ShareIntentPlan.Plan(ShareKind.SINGLE, "audio/aac", listOf(original)),
            ShareIntentPlan.plan(original, emptyList())
        )
    }

    @Test
    fun `사진 한 장만 있으면 하나로 보낸다`() {
        assertEquals(
            ShareIntentPlan.Plan(ShareKind.SINGLE, "image/jpeg", listOf(photo1)),
            ShareIntentPlan.plan(null, listOf(photo1))
        )
    }

    @Test
    fun `녹음과 사진은 함께 여러 개로 보낸다`() {
        assertEquals(
            ShareIntentPlan.Plan(ShareKind.MULTIPLE, "*/*", listOf(audio, photo1, photo2)),
            ShareIntentPlan.plan(audio, listOf(photo1, photo2))
        )
    }

    @Test
    fun `녹음 없이 사진이 여러 장이면 사진만 여러 개로 보낸다`() {
        // 녹음이 없는 기록이나 녹음을 .m4a로 바꾸지 못한 때다. 사진과 글은 그대로 간다.
        assertEquals(
            ShareIntentPlan.Plan(ShareKind.MULTIPLE, "*/*", listOf(photo1, photo2)),
            ShareIntentPlan.plan(null, listOf(photo1, photo2))
        )
    }
}
