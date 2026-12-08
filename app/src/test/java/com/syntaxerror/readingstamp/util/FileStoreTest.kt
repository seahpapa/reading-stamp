package com.syntaxerror.readingstamp.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * 사진을 둘 때의 시험. 찍거나 고른 사진은 원본을 `files/photos_orig/<바탕>.<확장자>`에 두고 줄인 사진
 * `files/photos/<바탕>.jpg`의 이름을 돌려준다. 백업에서 온 사진은 줄인 사진만 만든다.
 * 사진을 실제로 읽고 줄이므로 Robolectric의 진짜 그림 엔진(NATIVE)을 쓴다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FileStoreTest {

    private lateinit var context: Context
    private lateinit var files: FileStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        files = FileStore(context)
    }

    @After
    fun tearDown() {
        listOf(files.photoDir, files.originalPhotoDir, files.shareDir).forEach { dir ->
            dir.listFiles()?.forEach { it.delete() }
        }
    }

    @Test
    fun `찍은 사진은 원본을 원본 폴더에 두고 줄인 사진 이름을 돌려준다`() {
        val temp = files.newCameraTempFile().apply { writeBytes(imageBytes(2000, 1000, Bitmap.CompressFormat.JPEG)) }
        val taken = temp.readBytes()

        val name = files.commitCameraPhoto(temp)

        assertNotNull(name)
        name!!
        assertTrue(name, name.endsWith(".jpg"))
        val scaled = boundsOf(files.resolvePhoto(name)!!)
        assertEquals("image/jpeg", scaled.outMimeType)
        assertEquals(1600, scaled.outWidth)
        assertEquals(800, scaled.outHeight)
        // 원본은 찍은 그대로, 바탕이 같은 이름으로 원본 폴더에 있다.
        val original = files.findOriginal(name)!!
        assertEquals(files.originalPhotoDir, original.parentFile)
        assertEquals(name.substringBeforeLast('.') + ".jpg", original.name)
        assertArrayEquals(taken, original.readBytes())
        assertFalse(temp.exists())
    }

    @Test
    fun `고른 PNG 사진은 원본을 png로 두고 줄인 사진은 JPEG다`() {
        val picked = File(context.cacheDir, "picked.png").apply { writeBytes(imageBytes(1200, 900, Bitmap.CompressFormat.PNG)) }

        val name = files.importPhoto(Uri.fromFile(picked))

        assertNotNull(name)
        name!!
        val original = files.findOriginal(name)!!
        assertEquals(name.substringBeforeLast('.') + ".png", original.name)
        assertArrayEquals(picked.readBytes(), original.readBytes())
        val scaled = boundsOf(files.resolvePhoto(name)!!)
        assertEquals("image/jpeg", scaled.outMimeType)
        assertEquals(1200, scaled.outWidth)
        assertEquals(900, scaled.outHeight)
        picked.delete()
    }

    @Test
    fun `사진으로 읽을 수 없는 카메라 파일은 넣지 않는다`() {
        val temp = files.newCameraTempFile().apply { writeBytes("깨진 사진".toByteArray()) }

        assertNull(files.commitCameraPhoto(temp))

        // 줄인 사진도 원본도 남기지 않는다.
        assertTrue(files.photoDir.list().isNullOrEmpty())
        assertTrue(files.originalPhotoDir.list().isNullOrEmpty())
        temp.delete()
    }

    @Test
    fun `백업의 사진은 줄인 사진만 만들고 원본은 두지 않는다`() {
        val name = files.importPhoto(ByteArrayInputStream(imageBytes(2000, 1000, Bitmap.CompressFormat.JPEG)), "page_1.jpg")

        assertEquals("page_1.jpg", name)
        val scaled = boundsOf(File(files.photoDir, "page_1.jpg"))
        assertEquals("image/jpeg", scaled.outMimeType)
        assertEquals(1600, scaled.outWidth)
        assertEquals(800, scaled.outHeight)
        assertNull(files.findOriginal("page_1.jpg"))
        assertTrue(files.originalPhotoDir.list().isNullOrEmpty())
    }

    @Test
    fun `사진으로 읽을 수 없는 백업 파일은 받은 그대로 둔다`() {
        val content = "그림으로 읽을 수 없는 1.2 백업 파일".toByteArray()

        val name = files.importPhoto(ByteArrayInputStream(content), "page_1.jpg")

        // 백업에 든 것을 버리지 않는다.
        assertEquals("page_1.jpg", name)
        assertArrayEquals(content, File(files.photoDir, "page_1.jpg").readBytes())
    }

    @Test
    fun `원본을 지워도 줄인 사진은 남는다`() {
        val temp = files.newCameraTempFile().apply { writeBytes(imageBytes(800, 600, Bitmap.CompressFormat.JPEG)) }
        val name = files.commitCameraPhoto(temp)!!
        assertNotNull(files.findOriginal(name))

        assertTrue(files.deleteOriginal(name))

        assertNull(files.findOriginal(name))
        assertNotNull(files.resolvePhoto(name))
        // 이미 없는 원본을 지워도 성공이다.
        assertTrue(files.deleteOriginal(name))
    }

    @Test
    fun `사진 용량에는 원본도 든다`() {
        val temp = files.newCameraTempFile().apply { writeBytes(imageBytes(2000, 1000, Bitmap.CompressFormat.JPEG)) }
        val name = files.commitCameraPhoto(temp)!!

        val expected = files.resolvePhoto(name)!!.length() + files.findOriginal(name)!!.length()
        assertEquals(expected, files.photoUsageBytes())
    }

    @Test
    fun `공유 폴더를 비우면 공유하려고 만든 사본만 지운다`() {
        File(files.shareDir, "또박리딩_2026-12-07_The Spider That.m4a").writeBytes(byteArrayOf(1, 2, 3))
        File(files.shareDir, "또박리딩_2026-12-06.m4a").writeBytes(byteArrayOf(4))
        val temp = files.newCameraTempFile().apply { writeBytes(imageBytes(800, 600, Bitmap.CompressFormat.JPEG)) }
        val photo = files.commitCameraPhoto(temp)!!

        files.clearShareDir()

        assertEquals(File(context.cacheDir, "share"), files.shareDir)
        assertTrue(files.shareDir.list().isNullOrEmpty())
        // 보관한 사진과 원본은 그대로다.
        assertNotNull(files.resolvePhoto(photo))
        assertNotNull(files.findOriginal(photo))
    }

    @Test
    fun `앱을 켤 때는 1시간이 지난 공유 사본만 지운다`() {
        // 받는 앱이 아직 읽지 않은 방금 공유한 사본은 남아야 한다. 그 앱이 읽으려고 이 앱을 다시 켤 수 있어서다.
        val now = System.currentTimeMillis()
        val fresh = File(files.shareDir, "또박리딩_2026-12-07_The Spider That.m4a").apply { writeBytes(byteArrayOf(1)) }
        val recent = File(files.shareDir, "또박리딩_2026-12-07.m4a").apply { writeBytes(byteArrayOf(2)) }
        val stale = File(files.shareDir, "또박리딩_2026-12-06.m4a").apply { writeBytes(byteArrayOf(3)) }
        assertTrue(recent.setLastModified(now - 59 * MINUTE_MS))
        assertTrue(stale.setLastModified(now - 61 * MINUTE_MS))

        files.deleteOldShareFiles(nowMs = now)

        assertTrue(fresh.exists())
        assertTrue(recent.exists())
        assertFalse(stale.exists())
    }

    // ---------------------------------------------------------------- 도우미

    private companion object {
        const val MINUTE_MS = 60_000L
    }

    /** 흰 바탕 가운데에 검은 가로줄 하나를 그은 [width]×[height] 그림을 [format]으로 만든 바이트. */
    private fun imageBytes(width: Int, height: Int, format: Bitmap.CompressFormat): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        for (x in 0 until width) bitmap.setPixel(x, height / 2, Color.BLACK)
        val bytes = ByteArrayOutputStream().also { assertTrue(bitmap.compress(format, 90, it)) }.toByteArray()
        bitmap.recycle()
        return bytes
    }

    private fun boundsOf(file: File): BitmapFactory.Options =
        BitmapFactory.Options().apply {
            inJustDecodeBounds = true
            BitmapFactory.decodeFile(file.path, this)
        }
}
