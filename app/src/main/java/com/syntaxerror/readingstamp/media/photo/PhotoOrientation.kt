package com.syntaxerror.readingstamp.media.photo

import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.File

/**
 * 사진의 EXIF 방향과 그 방향대로 그림을 바로 세우는 변환. 줄인 사진을 만들 때([PhotoScaler])와 화면에 사진을 보일 때
 * 같은 규칙을 쓴다. 규칙을 고치면 저장하는 사진과 보이는 사진이 함께 바뀐다.
 */
object PhotoOrientation {

    /**
     * [file]의 EXIF 방향(`ExifInterface.ORIENTATION_*`). 방향 표시가 없으면 ORIENTATION_UNDEFINED이고(ExifInterface가 채우는 값),
     * 파일을 열 수 없으면 ORIENTATION_NORMAL이다. 둘 다 돌리지 않는 방향이다([uprightMatrix]가 null).
     */
    fun of(file: File): Int = runCatching {
        ExifInterface(file.absolutePath)
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    /**
     * EXIF [orientation]대로 그림을 돌리거나 뒤집어 바로 세우는 변환. 그대로 두면 되는 방향(바로 섬, 표시 없음)이면 null.
     * `Bitmap.createBitmap(bitmap, 0, 0, width, height, matrix, true)`에 넘기면 바로 선 그림이 된다.
     */
    fun uprightMatrix(orientation: Int): Matrix? {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }

            else -> return null
        }
        return matrix
    }
}
