package com.syntaxerror.readingstamp.media.photo

import android.content.Context
import android.graphics.Bitmap
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * EXIF 방향 규칙 시험. 줄인 사진을 만들 때(PhotoScaler)와 화면에 사진을 보일 때(Common.kt) 같은 규칙을 쓴다.
 * 화면 좌표는 아래가 +y이고, 변환은 Robolectric의 진짜 그림 엔진(NATIVE)의 Matrix로 본다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoOrientationTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "orientation").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun `바로 선 사진과 방향 표시가 없는 사진은 돌리지 않는다`() {
        assertNull(PhotoOrientation.uprightMatrix(ExifInterface.ORIENTATION_NORMAL))
        assertNull(PhotoOrientation.uprightMatrix(ExifInterface.ORIENTATION_UNDEFINED))
    }

    @Test
    fun `시계 방향 90도 표시는 시계 방향으로 90도 돌린다`() {
        // 오른쪽이 아래로, 아래가 왼쪽으로 간다.
        assertMaps(ExifInterface.ORIENTATION_ROTATE_90, right = 0f to 1f, down = -1f to 0f)
    }

    @Test
    fun `좌우 뒤집힘 표시는 좌우로 뒤집는다`() {
        assertMaps(ExifInterface.ORIENTATION_FLIP_HORIZONTAL, right = -1f to 0f, down = 0f to 1f)
    }

    @Test
    fun `나머지 방향도 EXIF 규칙대로 돌리거나 뒤집는다`() {
        assertMaps(ExifInterface.ORIENTATION_ROTATE_180, right = -1f to 0f, down = 0f to -1f)
        assertMaps(ExifInterface.ORIENTATION_ROTATE_270, right = 0f to -1f, down = 1f to 0f)
        assertMaps(ExifInterface.ORIENTATION_FLIP_VERTICAL, right = 1f to 0f, down = 0f to -1f)
        // 대각선 뒤집기. TRANSPOSE는 왼쪽 위에서 오른쪽 아래로 가는 대각선, TRANSVERSE는 오른쪽 위에서 왼쪽 아래로 가는 대각선이 축이다.
        assertMaps(ExifInterface.ORIENTATION_TRANSPOSE, right = 0f to 1f, down = 1f to 0f)
        assertMaps(ExifInterface.ORIENTATION_TRANSVERSE, right = 0f to -1f, down = -1f to 0f)
    }

    @Test
    fun `사진의 EXIF 방향을 읽고 표시가 없거나 읽을 수 없으면 돌리지 않는다`() {
        val photo = File(dir, "lying.jpg")
        val bitmap = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
        photo.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
        bitmap.recycle()
        ExifInterface(photo.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }

        assertEquals(ExifInterface.ORIENTATION_ROTATE_90, PhotoOrientation.of(photo))
        // 방향 표시가 없는 파일(사진이 아닌 파일도)은 돌리지 않는다.
        val note = File(dir, "note.jpg").apply { writeBytes("사진이 아니다".toByteArray()) }
        assertNull(PhotoOrientation.uprightMatrix(PhotoOrientation.of(note)))
        // 열 수 없는 파일은 바로 선 것(NORMAL)으로 보고 돌리지 않는다.
        val missing = File(dir, "missing.jpg")
        assertEquals(ExifInterface.ORIENTATION_NORMAL, PhotoOrientation.of(missing))
        assertNull(PhotoOrientation.uprightMatrix(PhotoOrientation.of(missing)))
    }

    /** [orientation]의 변환이 원점은 그대로 두고, 오른쪽 (1, 0)과 아래 (0, 1)를 [right]와 [down]으로 옮기는지 본다. */
    private fun assertMaps(orientation: Int, right: Pair<Float, Float>, down: Pair<Float, Float>) {
        val matrix = PhotoOrientation.uprightMatrix(orientation)
        assertNotNull("방향 $orientation", matrix)
        val points = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f)
        matrix!!.mapPoints(points)
        val expected = floatArrayOf(0f, 0f, right.first, right.second, down.first, down.second)
        assertArrayEquals("방향 $orientation", expected, points, 1e-5f)
    }
}
