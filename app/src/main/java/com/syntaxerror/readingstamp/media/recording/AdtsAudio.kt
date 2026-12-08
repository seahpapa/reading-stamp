package com.syntaxerror.readingstamp.media.recording

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * ADTS 파일을 앞에서부터 훑어 센 결과.
 *
 * @property frames AAC 프레임 수. 머리가 알려 주는 원시 블록 수를 더한 값이고, 블록 하나는 1024표본이다.
 * @property sampleRateHz 첫 프레임의 표본율(Hz). 프레임이 없으면 0.
 * @property validBytes 온전한 프레임이 처음부터 이어지는 앞부분의 길이(바이트). 그 뒤는 잘린 꼬리이거나 ADTS가 아니다.
 */
data class AdtsScan(val frames: Int, val sampleRateHz: Int, val validBytes: Long)

/**
 * ADTS(.aac) 읽기와 잇기.
 *
 * 녹음 중에 앱이 죽으면 파일 끝의 프레임이 반만 써져 있을 수 있다. ADTS는 프레임마다 7바이트 머리가 있어서, 앞에서부터
 * 프레임을 하나씩 따라가다 온전하지 않은 곳에서 멈추면 "끊긴 곳까지"의 소리를 살릴 수 있다. 한 번 멈추면 그 뒤에서 프레임을
 * 다시 찾지 않는다. 그래야 [validBytes]가 처음부터 이어진 앞부분이 되고, 조각을 이을 때 그만큼만 복사하면 된다.
 */
object AdtsAudio {

    /** 머리의 표본율 번호 → Hz. 번호 13 이상(예약값·머리 밖 표본율)은 읽지 않는다. */
    private val SAMPLE_RATES_HZ = intArrayOf(
        96_000, 88_200, 64_000, 48_000, 44_100, 32_000, 24_000, 22_050, 16_000, 12_000, 11_025, 8_000, 7_350
    )

    private const val HEADER_BYTES = 7

    // 프레임 길이 칸은 13비트라 프레임은 8191바이트를 넘지 못한다.
    private const val MAX_FRAME_BYTES = 0x1FFF

    private const val SAMPLES_PER_BLOCK = 1024L
    private const val COPY_BUFFER_BYTES = 16 * 1024

    /**
     * [file]의 온전한 프레임을 센다. 파일이 없거나 비었거나 ADTS가 아니면 `AdtsScan(0, 0, 0)`이다.
     *
     * 위치 i에서 7바이트 이상 남아 있고, 머리가 ADTS 동기(첫 바이트 0xFF, 둘째 바이트 `(b1 & 0xF6) == 0xF0`)이고, 표본율
     * 번호가 표 안이며, 프레임 길이가 7 이상이고 파일 끝을 넘지 않을 때만 프레임으로 센다. 하나라도 어긋나면 거기서 멈춘다.
     */
    fun scan(file: File): AdtsScan {
        val size = if (file.isFile) file.length() else 0L
        var frames = 0
        var sampleRateHz = 0
        var validBytes = 0L
        if (size >= HEADER_BYTES) {
            DataInputStream(BufferedInputStream(FileInputStream(file))).use { input ->
                val header = ByteArray(HEADER_BYTES)
                val body = ByteArray(MAX_FRAME_BYTES - HEADER_BYTES)
                while (size - validBytes >= HEADER_BYTES) {
                    input.readFully(header)
                    // 코틀린 바이트는 부호가 있어서, 마스크를 쓰기 전에 0..255로 바꾼다.
                    val b0 = header[0].toInt() and 0xFF
                    val b1 = header[1].toInt() and 0xFF
                    val b2 = header[2].toInt() and 0xFF
                    val b3 = header[3].toInt() and 0xFF
                    val b4 = header[4].toInt() and 0xFF
                    val b5 = header[5].toInt() and 0xFF
                    val b6 = header[6].toInt() and 0xFF
                    if (b0 != 0xFF || (b1 and 0xF6) != 0xF0) break
                    val rateIndex = (b2 shr 2) and 0xF
                    if (rateIndex >= SAMPLE_RATES_HZ.size) break
                    val length = ((b3 and 0x3) shl 11) or (b4 shl 3) or ((b5 shr 5) and 0x7)
                    if (length < HEADER_BYTES || size - validBytes < length) break
                    input.readFully(body, 0, length - HEADER_BYTES)
                    if (sampleRateHz == 0) sampleRateHz = SAMPLE_RATES_HZ[rateIndex]
                    frames += (b6 and 0x3) + 1
                    validBytes += length
                }
            }
        }
        return AdtsScan(frames = frames, sampleRateHz = sampleRateHz, validBytes = validBytes)
    }

    /**
     * [segments]를 차례로 이어 [out]에 쓴다. 조각마다 온전한 앞부분([AdtsScan.validBytes])만 복사하므로, 꼬리가 잘린
     * 조각이 끼어 있어도 이은 결과는 처음부터 끝까지 온전한 프레임이다. 프레임이 없는(없거나 비었거나 ADTS가 아닌) 조각은
     * 건너뛴다. 돌려주는 값의 표본율은 프레임이 있는 첫 조각의 것이고, 프레임 수와 바이트 수는 더한 값이다.
     */
    fun concat(segments: List<File>, out: File): AdtsScan {
        var frames = 0
        var sampleRateHz = 0
        var validBytes = 0L
        FileOutputStream(out).use { sink ->
            val buffer = ByteArray(COPY_BUFFER_BYTES)
            for (segment in segments) {
                val part = scan(segment)
                if (part.frames == 0) continue
                copyPrefix(segment, part.validBytes, sink, buffer)
                frames += part.frames
                validBytes += part.validBytes
                if (sampleRateHz == 0) sampleRateHz = part.sampleRateHz
            }
        }
        return AdtsScan(frames = frames, sampleRateHz = sampleRateHz, validBytes = validBytes)
    }

    /** 소리의 길이(ms, 소수는 버림). 프레임이나 표본율이 0이면 0이다. */
    fun durationMs(scan: AdtsScan): Long {
        if (scan.frames <= 0 || scan.sampleRateHz <= 0) return 0L
        return scan.frames.toLong() * SAMPLES_PER_BLOCK * 1000L / scan.sampleRateHz
    }

    private fun copyPrefix(source: File, byteCount: Long, sink: OutputStream, buffer: ByteArray) {
        FileInputStream(source).use { input ->
            var left = byteCount
            while (left > 0) {
                val read = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                // 훑은 뒤에 파일이 줄었다. 모자란 채로 이어 붙이지 않고 알린다.
                if (read < 0) throw EOFException("${source.name}이 훑은 뒤에 줄어들었다")
                sink.write(buffer, 0, read)
                left -= read
            }
        }
    }
}
