package com.syntaxerror.readingstamp.media.recording

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * ADTS 읽기·잇기 시험. 앱이 죽으면 파일 끝 프레임이 반만 남는다. 그 꼬리를 버리고 온전한 앞부분만 살리는지가 핵심이다.
 * 시험 파일은 [adtsFrame]·[adtsFrames]로 만든다(한 프레임 = 몸통 100바이트면 107바이트).
 */
class AdtsAudioTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val nothing = AdtsScan(frames = 0, sampleRateHz = 0, validBytes = 0)

    private fun file(name: String, bytes: ByteArray): File =
        File(tmp.root, name).apply { writeBytes(bytes) }

    @Test
    fun `프레임 수와 길이를 센다`() {
        val file = file("a.aac", adtsFrames(100))

        val scan = AdtsAudio.scan(file)

        assertEquals(100, scan.frames)
        assertEquals(44_100, scan.sampleRateHz)
        assertEquals(file.length(), scan.validBytes)
        // 100 * 1024 * 1000 / 44100 = 2321.99… 에서 소수는 버린다.
        assertEquals(2321L, AdtsAudio.durationMs(scan))
    }

    @Test
    fun `프레임 길이는 13비트를 모두 읽는다`() {
        // 길이 칸은 머리의 b3(2비트)·b4(8비트)·b5(3비트)에 나뉘어 있다. 2048은 b4가 0이 되고 8191은 모두 1이다.
        val payloads = listOf(0, 1, 100, 249, 250, 2041, 4000, 8184)
        val bytes = payloads.map { adtsFrame(it) }.reduce { joined, next -> joined + next }

        val scan = AdtsAudio.scan(file("sizes.aac", bytes))

        assertEquals(payloads.size, scan.frames)
        assertEquals(bytes.size.toLong(), scan.validBytes)
    }

    @Test
    fun `표본율 번호는 표대로 읽고 표 밖이면 프레임으로 보지 않는다`() {
        val table = listOf(96_000, 88_200, 64_000, 48_000, 44_100, 32_000, 24_000, 22_050, 16_000, 12_000, 11_025, 8_000, 7_350)
        table.forEachIndexed { index, hz ->
            val scan = AdtsAudio.scan(file("sf$index.aac", adtsFrames(3, payload = 10, sfIndex = index)))
            assertEquals("번호 $index", AdtsScan(frames = 3, sampleRateHz = hz, validBytes = 3L * 17), scan)
        }
        // 13과 14는 예약값, 15는 표본율이 머리 밖에 따로 있다는 뜻이라 여기서는 읽을 수 없다.
        for (index in 13..15) {
            val scan = AdtsAudio.scan(file("sf$index.aac", adtsFrames(3, payload = 10, sfIndex = index)))
            assertEquals("번호 $index", nothing, scan)
        }
    }

    @Test
    fun `끝이 잘린 프레임은 버린다`() {
        val intact = adtsFrames(99)
        val last = adtsFrame(100)
        // 마지막 프레임의 반만 있다. 머리는 있고 몸통이 모자란다.
        val file = file("cut.aac", intact + last.copyOf(last.size / 2))

        val scan = AdtsAudio.scan(file)

        assertEquals(99, scan.frames)
        assertEquals(intact.size.toLong(), scan.validBytes)
        assertEquals(44_100, scan.sampleRateHz)
    }

    @Test
    fun `어디서 잘려도 마지막 온전한 프레임까지만 센다`() {
        val intact = adtsFrames(9)
        val last = adtsFrame(100)
        val file = File(tmp.root, "cuts.aac")
        // 마지막 프레임을 하나도 안 남긴 데서 한 바이트 모자란 데까지 잘라 본다. 머리 7바이트가 잘린 경우도 든다.
        for (kept in 0 until last.size) {
            file.writeBytes(intact + last.copyOf(kept))
            val scan = AdtsAudio.scan(file)
            assertEquals("남긴 바이트 $kept", 9, scan.frames)
            assertEquals("남긴 바이트 $kept", intact.size.toLong(), scan.validBytes)
        }
        file.writeBytes(intact + last)
        assertEquals(10, AdtsAudio.scan(file).frames)
    }

    @Test
    fun `프레임이 아닌 바이트를 만나면 거기서 멈춘다`() {
        val good = adtsFrames(10)
        // 0으로 채워진 쓰레기 뒤에 온전한 프레임이 또 있어도 건너뛰어 따라가지 않는다. 앞부분만이 validBytes다.
        val file = file("junk.aac", good + ByteArray(20) + adtsFrames(5))

        val scan = AdtsAudio.scan(file)

        assertEquals(10, scan.frames)
        assertEquals(good.size.toLong(), scan.validBytes)
    }

    @Test
    fun `두 조각을 이으면 프레임이 더해진다`() {
        val first = file("first.aac", adtsFrames(60))
        val second = file("second.aac", adtsFrames(40, payload = 150))
        val out = File(tmp.root, "out.aac")

        val joined = AdtsAudio.concat(listOf(first, second), out)

        assertEquals(100, joined.frames)
        assertEquals(44_100, joined.sampleRateHz)
        assertEquals(first.length() + second.length(), joined.validBytes)
        assertArrayEquals(first.readBytes() + second.readBytes(), out.readBytes())
        assertEquals(joined, AdtsAudio.scan(out))
    }

    @Test
    fun `잇기는 조각마다 잘린 꼬리를 버린다`() {
        val first = file("first.aac", adtsFrames(60) + adtsFrame(100).copyOf(30))
        val second = file("second.aac", adtsFrames(40) + adtsFrame(100).copyOf(3))
        val out = File(tmp.root, "out.aac")

        val joined = AdtsAudio.concat(listOf(first, second), out)

        // 꼬리를 그대로 붙였다면 첫 조각의 반쪽 프레임 때문에 둘째 조각의 프레임에 닿지 못한다.
        assertEquals(100, joined.frames)
        assertArrayEquals(adtsFrames(60) + adtsFrames(40), out.readBytes())
        assertEquals(joined, AdtsAudio.scan(out))
    }

    @Test
    fun `잇기는 없는 조각과 프레임이 없는 조각을 건너뛴다`() {
        val missing = File(tmp.root, "missing.aac")
        val empty = file("empty.aac", ByteArray(0))
        val noise = file("noise.aac", ByteArray(50) { 7 })
        val real = file("real.aac", adtsFrames(20, sfIndex = 3))
        val out = File(tmp.root, "out.aac")

        val joined = AdtsAudio.concat(listOf(missing, empty, noise, real), out)

        // 표본율은 프레임이 있는 첫 조각에서 가져온다(3 = 48kHz).
        assertEquals(AdtsScan(frames = 20, sampleRateHz = 48_000, validBytes = real.length()), joined)
        assertArrayEquals(real.readBytes(), out.readBytes())
    }

    @Test
    fun `조각이 없으면 잇기는 빈 파일을 만든다`() {
        val out = File(tmp.root, "out.aac")

        val joined = AdtsAudio.concat(emptyList(), out)

        assertEquals(nothing, joined)
        assertEquals(0L, out.length())
    }

    @Test
    fun `ADTS가 아닌 파일은 0프레임`() {
        assertEquals(nothing, AdtsAudio.scan(file("text.aac", "ADTS가 아닌 글자 파일".toByteArray())))
        assertEquals(nothing, AdtsAudio.scan(file("empty.aac", ByteArray(0))))
        assertEquals(nothing, AdtsAudio.scan(File(tmp.root, "missing.aac")))
        // 폴더는 파일이 아니다.
        assertEquals(nothing, AdtsAudio.scan(tmp.newFolder("folder")))
        // MP3 프레임 머리(0xFF 0xFB)는 첫 바이트가 같아도 ADTS가 아니다.
        val mp3 = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte()) + ByteArray(200)
        assertEquals(nothing, AdtsAudio.scan(file("mp3.aac", mp3)))
    }

    @Test
    fun `길이를 셀 수 없으면 0이다`() {
        assertEquals(0L, AdtsAudio.durationMs(nothing))
        // 표본율이 0이어도 0으로 나누지 않는다.
        assertEquals(0L, AdtsAudio.durationMs(AdtsScan(frames = 10, sampleRateHz = 0, validBytes = 100)))
        assertEquals(0L, AdtsAudio.durationMs(AdtsScan(frames = 0, sampleRateHz = 44_100, validBytes = 0)))
    }
}
