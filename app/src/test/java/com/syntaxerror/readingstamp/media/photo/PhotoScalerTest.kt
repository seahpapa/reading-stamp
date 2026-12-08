package com.syntaxerror.readingstamp.media.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * 사진 축소 시험. 크기 계산은 계산만 보고, 실제 축소는 Robolectric의 진짜 그림 엔진(NATIVE)으로 만든 JPEG·PNG로 본다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoScalerTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "scaler").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    // ---------------------------------------------------------------- 크기 계산

    @Test
    fun `가로 4000×3000은 1600×1200`() {
        assertEquals(1600 to 1200, PhotoScaler.targetSize(4000, 3000))
    }

    @Test
    fun `세로 3000×4000은 1200×1600`() {
        assertEquals(1200 to 1600, PhotoScaler.targetSize(3000, 4000))
    }

    @Test
    fun `작은 사진 1000×800은 그대로`() {
        assertEquals(1000 to 800, PhotoScaler.targetSize(1000, 800))
        // 긴 변이 꼭 1600이어도 그대로다.
        assertEquals(1600 to 900, PhotoScaler.targetSize(1600, 900))
    }

    @Test
    fun `표본 크기는 긴 변이 1600 아래로 내려가지 않는 2의 거듭제곱`() {
        assertEquals(2, PhotoScaler.sampleSizeFor(4000, 3000))
        assertEquals(2, PhotoScaler.sampleSizeFor(3000, 4000))
        // 표본으로 줄여 꼭 1600이 되면 그 표본을 쓴다.
        assertEquals(2, PhotoScaler.sampleSizeFor(3200, 2400))
        assertEquals(4, PhotoScaler.sampleSizeFor(8000, 6000))
        assertEquals(1, PhotoScaler.sampleSizeFor(3000, 2000))
        assertEquals(1, PhotoScaler.sampleSizeFor(1000, 800))
    }

    // ---------------------------------------------------------------- 실제 축소

    @Test
    fun `큰 사진은 긴 변 1600의 JPEG로 줄인다`() {
        // 표본(2)으로 1700×850을 읽은 뒤 1600×800으로 줄인다.
        val source = image("big.jpg", 3400, 1700, Bitmap.CompressFormat.JPEG)
        val target = File(dir, "out.jpg")

        assertTrue(PhotoScaler.scaleToJpeg(source, target))

        val bounds = boundsOf(target)
        assertEquals("image/jpeg", bounds.outMimeType)
        assertEquals(1600, bounds.outWidth)
        assertEquals(800, bounds.outHeight)
    }

    @Test
    fun `작은 PNG는 크기 그대로 JPEG로 바꾼다`() {
        val source = image("small.png", 1000, 800, Bitmap.CompressFormat.PNG)
        val target = File(dir, "out.jpg")

        assertTrue(PhotoScaler.scaleToJpeg(source, target))

        val bounds = boundsOf(target)
        assertEquals("image/jpeg", bounds.outMimeType)
        assertEquals(1000, bounds.outWidth)
        assertEquals(800, bounds.outHeight)
    }

    @Test
    fun `EXIF 방향대로 돌려 세운다`() {
        // 가로로 누운 2000×1000 사진. 왼쪽 절반이 빨강, 오른쪽 절반이 파랑이고 EXIF는 '시계 방향으로 90도 돌려 보라'다.
        val source = image("lying.jpg", 2000, 1000, Bitmap.CompressFormat.JPEG)
        ExifInterface(source.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        val target = File(dir, "out.jpg")

        assertTrue(PhotoScaler.scaleToJpeg(source, target))

        // 세워서(1000×2000) 줄인다(800×1600). 시계 방향으로 돌렸으므로 왼쪽의 빨강이 위로 간다.
        val result = BitmapFactory.decodeFile(target.path)
        assertEquals(800, result.width)
        assertEquals(1600, result.height)
        assertColor("위", Color.RED, result.getPixel(400, 300))
        assertColor("아래", Color.BLUE, result.getPixel(400, 1300))
        // 이미 세운 사진이라 방향 표시를 남기지 않는다. 남기면 보는 쪽이 한 번 더 돌린다.
        val orientation = ExifInterface(target.path)
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
        assertTrue("$orientation", orientation in listOf(ExifInterface.ORIENTATION_UNDEFINED, ExifInterface.ORIENTATION_NORMAL))
    }

    @Test
    fun `사진이 아니면 false이고 아무것도 쓰지 않는다`() {
        val source = File(dir, "note.jpg").apply { writeBytes("사진이 아니다".toByteArray()) }
        val target = File(dir, "out.jpg")

        assertFalse(PhotoScaler.scaleToJpeg(source, target))

        assertFalse(target.exists())
    }

    // ---------------------------------------------------------------- 도우미

    /** 왼쪽 절반이 빨강, 오른쪽 절반이 파랑인 [width]×[height] 그림을 [format]으로 저장한다. */
    private fun image(name: String, width: Int, height: Int, format: Bitmap.CompressFormat): File {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawRect(0f, 0f, width / 2f, height.toFloat(), Paint().apply { color = Color.RED })
            drawRect(width / 2f, 0f, width.toFloat(), height.toFloat(), Paint().apply { color = Color.BLUE })
        }
        val file = File(dir, name)
        file.outputStream().use { assertTrue(bitmap.compress(format, 90, it)) }
        bitmap.recycle()
        return file
    }

    private fun boundsOf(file: File): BitmapFactory.Options =
        BitmapFactory.Options().apply {
            inJustDecodeBounds = true
            BitmapFactory.decodeFile(file.path, this)
        }

    /** JPEG라 색이 조금 번진다. 그 색 성분이 크고 나머지 두 성분은 작으면 같은 색으로 본다. */
    private fun assertColor(where: String, expected: Int, actual: Int) {
        val channels = listOf(Color.red(actual), Color.green(actual), Color.blue(actual))
        val wanted = listOf(Color.red(expected), Color.green(expected), Color.blue(expected))
        val close = channels.zip(wanted).all { (got, want) -> if (want == 255) got > 200 else got < 60 }
        assertTrue("$where: ${Integer.toHexString(actual)}", close)
    }
}
