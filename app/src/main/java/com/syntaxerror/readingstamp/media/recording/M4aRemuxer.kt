package com.syntaxerror.readingstamp.media.recording

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * 녹음을 아이폰에서도 열리는 .m4a(MPEG-4 오디오)로 담는다. 공유할 때 쓴다(추가 설계 5.1).
 *
 * 1.2까지 만든 .m4a는 그대로 복사한다. 새 녹음(ADTS .aac, 작업 9·10)은 [MediaExtractor]로 AAC 프레임을 꺼내 [MediaMuxer]
 * (MPEG_4)로 다시 담는다. 소리를 다시 인코딩하지 않으므로 음질이 그대로이고 빠르다.
 * 안드로이드의 미디어 엔진이 있어야 해서 JVM 시험으로는 돌릴 수 없다(작업 15에서 기기로 본다).
 */
class M4aRemuxer {

    /**
     * [source] 녹음을 .m4a로 [target]에 쓴다. 쓰면 true이고, 실패하면 [target]을 지우고 false다.
     * 파일을 읽고 쓰므로 화면 스레드에서 부르지 않는다.
     */
    fun toM4a(source: File, target: File): Boolean {
        val written = runCatching {
            if (source.extension.equals(M4A_EXTENSION, ignoreCase = true)) copy(source, target) else remux(source, target)
        }.getOrDefault(false)
        if (!written) target.delete()
        return written
    }

    private fun copy(source: File, target: File): Boolean {
        source.copyTo(target, overwrite = true)
        return target.length() > 0
    }

    /** [source]의 소리 트랙을 프레임 그대로 MPEG-4 파일 [target]에 옮긴다. 소리 프레임이 하나도 없으면 false. */
    private fun remux(source: File, target: File): Boolean {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(source.path)
            val track = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return false
            extractor.selectTrack(track)
            val buffer = ByteBuffer.allocate(SAMPLE_BUFFER_BYTES)
            var size = extractor.readSampleData(buffer, 0)
            // 첫 프레임을 먼저 읽어 본다. 담을 소리가 없으면 빈 MP4를 만들지 않는다(빈 채로 멈추면 MediaMuxer가 실패한다).
            if (size < 0) return false
            val muxer = MediaMuxer(target.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                val outputTrack = muxer.addTrack(extractor.getTrackFormat(track))
                muxer.start()
                val info = MediaCodec.BufferInfo()
                while (size >= 0) {
                    info.set(0, size, extractor.sampleTime, sampleFlags(extractor))
                    muxer.writeSampleData(outputTrack, buffer, info)
                    extractor.advance()
                    size = extractor.readSampleData(buffer, 0)
                }
                muxer.stop()
            } finally {
                runCatching { muxer.release() }
            }
            return true
        } finally {
            extractor.release()
        }
    }

    // MediaExtractor의 표시와 MediaCodec의 표시는 값이 겹친다(SAMPLE_FLAG_PARTIAL_FRAME과 BUFFER_FLAG_END_OF_STREAM이 둘 다 4).
    // 그대로 넘기지 않고 동기 프레임 표시만 옮긴다.
    private fun sampleFlags(extractor: MediaExtractor): Int =
        if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0

    private companion object {
        const val M4A_EXTENSION = "m4a"

        // ADTS 프레임은 머리를 합쳐도 8191바이트를 넘지 못한다(길이 칸이 13비트). 넉넉히 잡는다.
        const val SAMPLE_BUFFER_BYTES = 64 * 1024
    }
}
