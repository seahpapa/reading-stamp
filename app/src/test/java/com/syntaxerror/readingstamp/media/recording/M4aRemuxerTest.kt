package com.syntaxerror.readingstamp.media.recording

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 공유용 .m4a 만들기 중 JVM에서 볼 수 있는 부분. 옛 .m4a는 그대로 복사하고, 실패하면 만들던 파일을 남기지 않는다.
 * ADTS(.aac)를 MPEG-4로 다시 담는 것은 안드로이드 미디어 엔진이 있어야 해서 작업 15에서 기기로 본다.
 */
class M4aRemuxerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `옛 m4a 녹음은 그대로 복사한다`() {
        val bytes = byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte())
        val source = File(tmp.root, "reading_1.m4a").apply { writeBytes(bytes) }
        val target = File(tmp.newFolder("share"), "또박리딩_2026-12-07_The Spider That.m4a")

        assertTrue(M4aRemuxer().toM4a(source, target))

        assertArrayEquals(bytes, target.readBytes())
        assertArrayEquals(bytes, source.readBytes())
    }

    @Test
    fun `담지 못하면 만들던 파일을 지우고 false다`() {
        val missing = File(tmp.root, "reading_1.m4a")
        val target = File(tmp.newFolder("share"), "또박리딩_2026-12-07.m4a").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        assertFalse(M4aRemuxer().toM4a(missing, target))

        assertFalse(target.exists())
    }
}
