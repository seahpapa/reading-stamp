package com.syntaxerror.readingstamp.media

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import com.syntaxerror.readingstamp.media.recording.AdtsAudio
import com.syntaxerror.readingstamp.media.recording.adtsFrames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * 새 녹음(ADTS `.aac`)을 재생기가 넘길 수 있고 길이를 아는가. 재생기와 같은 추출기 설정
 * ([AudioPlayerManager.extractorsFactory])으로 재생기가 파일을 열 때처럼 읽는다: 파일 이름에 맞는 순서로 추출기를 받아,
 * 파일을 알아보는 첫 추출기로 끝까지 읽는다.
 */
@RunWith(RobolectricTestRunner::class)
class RecordingSeekTest {

    @get:Rule
    val temp = TemporaryFolder()

    /** 2000프레임, 44.1kHz → 약 46.4초. */
    private fun adtsRecording(): File =
        temp.newFile("take.aac").apply { writeBytes(adtsFrames(2000, payload = 180)) }

    @Test
    fun `새 녹음 ADTS 파일은 넘길 수 있고 길이를 안다`() {
        val file = adtsRecording()

        val seekMap = seekMapOf(file)

        assertTrue("ADTS 녹음은 넘길 수 있어야 한다", seekMap.isSeekable)
        // 앱이 녹음 길이로 저장하는 값(프레임 수로 센 정확한 길이)과 거의 같다.
        val exactMs = AdtsAudio.durationMs(AdtsAudio.scan(file))
        assertEquals(exactMs.toDouble(), seekMap.durationUs / 1000.0, 100.0)
    }

    @Test
    fun `ADTS 녹음 가운데로 넘기면 처음이 아니라 그 자리로 간다`() {
        val file = adtsRecording()

        val target = seekMapOf(file).getSeekPoints(20_000_000L).first

        // 넘길 수 없는 파일은 어디로 넘겨도 0초·0바이트로 간다(±5초가 처음으로 돌아가던 까닭).
        assertEquals(20_000_000.0, target.timeUs.toDouble(), 100_000.0)
        assertTrue("20초 자리는 파일 가운데쯤이다: ${target.position}", target.position in 1 until file.length())
    }

    private fun seekMapOf(file: File): SeekMap {
        val bytes = file.readBytes()
        val extractor = AudioPlayerManager.extractorsFactory()
            .createExtractors(Uri.fromFile(file), emptyMap())
            .first { it.sniff(inputOf(bytes)) }
        var seekMap: SeekMap? = null
        extractor.init(object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput = DiscardingTrackOutput()
            override fun endTracks() = Unit
            override fun seekMap(map: SeekMap) {
                seekMap = map
            }
        })
        var input = inputOf(bytes)
        val position = PositionHolder()
        while (true) {
            when (extractor.read(input, position)) {
                Extractor.RESULT_CONTINUE -> Unit
                Extractor.RESULT_SEEK -> input = inputOf(bytes, from = position.position)
                else -> break
            }
        }
        return checkNotNull(seekMap) { "추출기가 찾기 지도를 내지 않았다" }
    }

    /** [bytes]를 [from]바이트부터 읽는 추출기 입력. */
    private fun inputOf(bytes: ByteArray, from: Long = 0L): ExtractorInput {
        var next = from.toInt()
        val reader = DataReader { buffer, offset, length ->
            if (next >= bytes.size) {
                C.RESULT_END_OF_INPUT
            } else {
                val count = minOf(length, bytes.size - next)
                bytes.copyInto(buffer, destinationOffset = offset, startIndex = next, endIndex = next + count)
                next += count
                count
            }
        }
        return DefaultExtractorInput(reader, from, bytes.size.toLong())
    }
}
