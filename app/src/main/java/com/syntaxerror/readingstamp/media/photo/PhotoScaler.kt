package com.syntaxerror.readingstamp.media.photo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 사진 축소본을 만든다: 긴 변 [MAX_LONG_EDGE]px, JPEG [JPEG_QUALITY], EXIF 회전 반영(설계 7장).
 * 축소본은 백업에 담고 화면·공유에 쓴다. 원본은 이 기기에만 둔다(FileStore).
 */
object PhotoScaler {

    const val MAX_LONG_EDGE = 1600
    const val JPEG_QUALITY = 85

    /**
     * 긴 변이 [maxLongEdge]가 되도록 비율대로 줄인 크기. 이미 긴 변이 [maxLongEdge] 이하면 그대로다.
     * 짧은 변은 반올림하고 1보다 작아지지 않는다.
     */
    fun targetSize(width: Int, height: Int, maxLongEdge: Int = MAX_LONG_EDGE): Pair<Int, Int> {
        val longEdge = max(width, height)
        if (longEdge <= maxLongEdge) return width to height
        val scale = maxLongEdge.toDouble() / longEdge
        fun shrink(edge: Int): Int = (edge * scale).roundToInt().coerceAtLeast(1)
        return if (width >= height) maxLongEdge to shrink(height) else shrink(width) to maxLongEdge
    }

    /**
     * 사진을 읽을 때 쓸 표본 크기(`inSampleSize`). 2의 거듭제곱이고, 표본으로 줄인 긴 변이 [maxLongEdge]보다 작아지지 않는
     * 가장 큰 값이다. 큰 사진을 처음부터 줄여 읽어 메모리를 아끼고, 마지막 크기는 [targetSize]로 맞춘다.
     */
    fun sampleSizeFor(width: Int, height: Int, maxLongEdge: Int = MAX_LONG_EDGE): Int {
        require(maxLongEdge > 0) { "maxLongEdge는 0보다 커야 한다: $maxLongEdge" }
        val longEdge = max(width, height)
        var sample = 1
        while (longEdge / (sample * 2) >= maxLongEdge) sample *= 2
        return sample
    }

    /**
     * [source] 사진을 읽어 EXIF 방향대로 세우고([PhotoOrientation]) [targetSize]로 줄여 JPEG([JPEG_QUALITY])로 [target]에 쓴다.
     * 사진으로 읽을 수 없거나(형식을 모름) 쓰지 못하면 false이고 [target] 자리에는 아무것도 생기지 않는다.
     * 사진을 풀고 줄이는 데 시간이 걸리므로 화면 스레드에서 부르지 않는다.
     */
    fun scaleToJpeg(source: File, target: File): Boolean = try {
        writeScaledJpeg(source, target)
    } catch (e: Exception) {
        false
    } catch (e: OutOfMemoryError) {
        false
    }

    private fun writeScaledJpeg(source: File, target: File): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, bounds)
        // BitmapFactory가 형식을 알아보지 못하면(outMimeType이 null) 풀 수 없는 파일이다.
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outMimeType == null) return false

        val options = BitmapFactory.Options().apply { inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight) }
        val decoded = BitmapFactory.decodeFile(source.path, options) ?: return false
        val upright = PhotoOrientation.uprightMatrix(PhotoOrientation.of(source))
            ?.let { matrix -> Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true) }
            ?: decoded
        if (upright !== decoded) decoded.recycle()
        val (width, height) = targetSize(upright.width, upright.height)
        val scaled = if (width == upright.width && height == upright.height) {
            upright
        } else {
            Bitmap.createScaledBitmap(upright, width, height, true)
        }
        if (scaled !== upright) upright.recycle()
        // 다른 이름으로 다 쓴 뒤 [target]으로 바꾼다. 쓰다가 멈춰도 [target] 자리에 잘린 JPEG가 남지 않는다.
        val partial = File(target.path + PARTIAL_SUFFIX)
        try {
            val compressed = partial.outputStream().use { output ->
                scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)
            }
            return compressed && partial.renameTo(target)
        } finally {
            scaled.recycle()
            partial.delete()
        }
    }

    private const val PARTIAL_SUFFIX = ".part"
}
