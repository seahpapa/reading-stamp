package com.syntaxerror.readingstamp.util

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import com.syntaxerror.readingstamp.data.model.ReadingCategory
import com.syntaxerror.readingstamp.data.model.ReadingSession
import com.syntaxerror.readingstamp.data.model.StickerType
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 공유 Intent의 모양(추가 설계 5.1·9.1). 하나면 ACTION_SEND, 여러 개면 ACTION_SEND_MULTIPLE이고, 파일이 있으면
 * 요약 글·제목과 함께 모든 URI를 ClipData에 담아 읽기 권한을 준다.
 */
@RunWith(RobolectricTestRunner::class)
class ShareHelperTest {

    private val audio = Uri.parse("content://com.syntaxerror.readingstamp.fileprovider/share/a.m4a")
    private val photo1 = Uri.parse("content://com.syntaxerror.readingstamp.fileprovider/app_photos/photo_1.jpg")
    private val photo2 = Uri.parse("content://com.syntaxerror.readingstamp.fileprovider/app_photos/photo_2.jpg")

    @Test
    fun `글만 보낼 때는 요약 글과 제목만 담는다`() {
        val intent = ShareHelper.buildShareIntent(
            ShareIntentPlan.Plan(ShareKind.TEXT_ONLY, "text/plain", emptyList()),
            uris = emptyList(),
            subject = "또박리딩 · 제목",
            text = "요약 글"
        )

        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("text/plain", intent.type)
        assertEquals("요약 글", intent.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("또박리딩 · 제목", intent.getStringExtra(Intent.EXTRA_SUBJECT))
        assertFalse(intent.hasExtra(Intent.EXTRA_STREAM))
        assertNull(intent.clipData)
        assertEquals(0, intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    @Test
    fun `하나만 보낼 때는 그 파일을 요약 글과 함께 보내고 읽기 권한을 준다`() {
        val intent = ShareHelper.buildShareIntent(
            ShareIntentPlan.Plan(ShareKind.SINGLE, "audio/mp4", listOf(File("a.m4a"))),
            uris = listOf(audio),
            subject = "또박리딩 · 제목",
            text = "요약 글"
        )

        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("audio/mp4", intent.type)
        assertEquals(audio, IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals("요약 글", intent.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("또박리딩 · 제목", intent.getStringExtra(Intent.EXTRA_SUBJECT))
        assertEquals(listOf(audio), clipUris(intent))
        assertTrue((intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
    }

    @Test
    fun `여러 개를 보낼 때는 모든 파일을 차례대로 담아 요약 글과 함께 보내고 읽기 권한을 준다`() {
        val intent = ShareHelper.buildShareIntent(
            ShareIntentPlan.Plan(
                ShareKind.MULTIPLE,
                "*/*",
                listOf(File("a.m4a"), File("photo_1.jpg"), File("photo_2.jpg"))
            ),
            uris = listOf(audio, photo1, photo2),
            subject = "또박리딩 · 제목",
            text = "요약 글"
        )

        assertEquals(Intent.ACTION_SEND_MULTIPLE, intent.action)
        assertEquals("*/*", intent.type)
        assertEquals(
            listOf(audio, photo1, photo2),
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        )
        assertEquals("요약 글", intent.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("또박리딩 · 제목", intent.getStringExtra(Intent.EXTRA_SUBJECT))
        assertEquals(listOf(audio, photo1, photo2), clipUris(intent))
        assertTrue((intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
    }

    // ---------------------------------------------------------------- 붙일 파일 준비(작업 끝 검토 I8)
    // 파일마다 따로 준비하고 안 되는 파일만 뺀다. 녹음을 붙이지 못하면 요약 글에서 녹음 줄을 빼고 화면에 알린다.

    private val recording = File("audio/reading_1.aac")
    private val m4a = File("share/또박리딩_2026-12-07_Kids Times.m4a")
    private val photoFiles = listOf(File("photos/photo_1.jpg"), File("photos/photo_2.jpg"))

    @Test
    fun `녹음을 m4a로 담지 못하면 원래 녹음을 붙인다`() {
        val prepared = ShareHelper.prepareShare(
            session = session(),
            recording = recording,
            photos = emptyList(),
            toM4a = { null },
            audioUri = ::uriOf,
            photoUri = ::uriOf
        )

        assertEquals(Intent.ACTION_SEND, prepared.intent.action)
        assertEquals("audio/aac", prepared.intent.type)
        assertEquals(uriOf(recording), IntentCompat.getParcelableExtra(prepared.intent, Intent.EXTRA_STREAM, Uri::class.java))
        assertTrue(prepared.intent.getStringExtra(Intent.EXTRA_TEXT)!!.contains("녹음 1:35"))
        assertFalse(prepared.recordingDropped)
    }

    @Test
    fun `사진 하나의 주소를 만들지 못하면 그 사진만 빼고 보낸다`() {
        val prepared = ShareHelper.prepareShare(
            session = session(),
            recording = recording,
            photos = photoFiles,
            toM4a = { m4a },
            audioUri = ::uriOf,
            photoUri = { file -> if (file == photoFiles[0]) throw IllegalArgumentException("시험") else uriOf(file) }
        )

        assertEquals(Intent.ACTION_SEND_MULTIPLE, prepared.intent.action)
        assertEquals(
            listOf(uriOf(m4a), uriOf(photoFiles[1])),
            IntentCompat.getParcelableArrayListExtra(prepared.intent, Intent.EXTRA_STREAM, Uri::class.java)
        )
        assertTrue(prepared.intent.getStringExtra(Intent.EXTRA_TEXT)!!.contains("녹음 1:35"))
        assertFalse(prepared.recordingDropped)
    }

    @Test
    fun `녹음을 붙이지 못하면 사진과 글은 보내고 요약에서 녹음 줄을 빼고 알린다`() {
        val prepared = ShareHelper.prepareShare(
            session = session(),
            recording = recording,
            photos = photoFiles,
            toM4a = { m4a },
            audioUri = { throw IllegalArgumentException("시험") },
            photoUri = ::uriOf
        )

        assertEquals(
            photoFiles.map(::uriOf),
            IntentCompat.getParcelableArrayListExtra(prepared.intent, Intent.EXTRA_STREAM, Uri::class.java)
        )
        assertFalse(prepared.intent.getStringExtra(Intent.EXTRA_TEXT)!!.contains("녹음"))
        assertTrue(prepared.recordingDropped)
    }

    @Test
    fun `녹음 파일을 찾을 수 없는 기록도 녹음 줄 없이 보내고 알린다`() {
        val prepared = ShareHelper.prepareShare(
            session = session(),
            recording = null,
            photos = photoFiles,
            toM4a = { m4a },
            audioUri = ::uriOf,
            photoUri = ::uriOf
        )

        assertEquals(
            photoFiles.map(::uriOf),
            IntentCompat.getParcelableArrayListExtra(prepared.intent, Intent.EXTRA_STREAM, Uri::class.java)
        )
        assertFalse(prepared.intent.getStringExtra(Intent.EXTRA_TEXT)!!.contains("녹음"))
        assertTrue(prepared.recordingDropped)
    }

    @Test
    fun `녹음이 없는 기록은 요약에 녹음 0분 0초를 쓰지 않는다`() {
        val summary = ShareHelper.buildSummary(session(audioPath = null, durationSec = 0))

        assertFalse(summary.contains("녹음"))
        assertTrue(summary.contains("Kids Times"))
    }

    // ---------------------------------------------------------------- 요약 그림 카드(1.3.1)
    // 카드는 공유의 첫 장이다. 카드를 만들지 못하거나 주소를 못 만들어도 녹음·사진·글은 그대로 가고, 녹음을 못 붙였다는 알림은 카드와 무관하다.

    private val cardFile = File("share/또박리딩_2026-12-07_Kids Times_요약.png")

    @Test
    fun `카드가 있으면 첫 파일로 붙는다`() {
        val prepared = ShareHelper.prepareShare(
            session = session(),
            recording = recording,
            photos = photoFiles,
            toM4a = { m4a },
            audioUri = ::uriOf,
            photoUri = ::uriOf,
            makeCard = { cardFile }
        )

        val expected = listOf(uriOf(cardFile), uriOf(m4a)) + photoFiles.map(::uriOf)
        assertEquals(Intent.ACTION_SEND_MULTIPLE, prepared.intent.action)
        assertEquals("*/*", prepared.intent.type)
        assertEquals(
            expected,
            IntentCompat.getParcelableArrayListExtra(prepared.intent, Intent.EXTRA_STREAM, Uri::class.java)
        )
        assertEquals(expected, clipUris(prepared.intent))
        assertTrue(prepared.intent.getStringExtra(Intent.EXTRA_TEXT)!!.contains("녹음 1:35"))
        assertFalse(prepared.recordingDropped)
    }

    @Test
    fun `카드를 만들지 못해도(null) 녹음·사진·글은 그대로 간다`() {
        val prepared = ShareHelper.prepareShare(
            session = session(),
            recording = recording,
            photos = photoFiles,
            toM4a = { m4a },
            audioUri = ::uriOf,
            photoUri = ::uriOf,
            makeCard = { null }
        )

        assertEquals(Intent.ACTION_SEND_MULTIPLE, prepared.intent.action)
        assertEquals(
            listOf(uriOf(m4a)) + photoFiles.map(::uriOf),
            IntentCompat.getParcelableArrayListExtra(prepared.intent, Intent.EXTRA_STREAM, Uri::class.java)
        )
        assertTrue(prepared.intent.getStringExtra(Intent.EXTRA_TEXT)!!.contains("녹음 1:35"))
        assertFalse(prepared.recordingDropped)
    }

    @Test
    fun `카드를 만들다 예외가 나도 나머지는 그대로 가고 녹음을 못 붙인 것으로 알리지 않는다`() {
        val prepared = ShareHelper.prepareShare(
            session = session(),
            recording = recording,
            photos = photoFiles,
            toM4a = { m4a },
            audioUri = ::uriOf,
            photoUri = ::uriOf,
            makeCard = { throw IllegalStateException("시험") }
        )

        assertEquals(Intent.ACTION_SEND_MULTIPLE, prepared.intent.action)
        assertEquals(
            listOf(uriOf(m4a)) + photoFiles.map(::uriOf),
            IntentCompat.getParcelableArrayListExtra(prepared.intent, Intent.EXTRA_STREAM, Uri::class.java)
        )
        assertTrue(prepared.intent.getStringExtra(Intent.EXTRA_TEXT)!!.contains("녹음 1:35"))
        assertFalse(prepared.recordingDropped)
    }

    @Test
    fun `카드 주소를 만들지 못하면 카드만 뺀다`() {
        val prepared = ShareHelper.prepareShare(
            session = session(),
            recording = recording,
            photos = photoFiles,
            toM4a = { m4a },
            audioUri = ::uriOf,
            photoUri = { file -> if (file == cardFile) throw IllegalArgumentException("시험") else uriOf(file) },
            makeCard = { cardFile }
        )

        assertEquals(Intent.ACTION_SEND_MULTIPLE, prepared.intent.action)
        assertEquals(
            listOf(uriOf(m4a)) + photoFiles.map(::uriOf),
            IntentCompat.getParcelableArrayListExtra(prepared.intent, Intent.EXTRA_STREAM, Uri::class.java)
        )
        assertTrue(prepared.intent.getStringExtra(Intent.EXTRA_TEXT)!!.contains("녹음 1:35"))
        assertFalse(prepared.recordingDropped)
    }

    @Test
    fun `makeCard는 녹음을 붙였는지를 받는다`() {
        val given = mutableListOf<Boolean>()
        fun share(recording: File?, toM4a: (File) -> File?, audioUri: (File) -> Uri) = ShareHelper.prepareShare(
            session = session(),
            recording = recording,
            photos = photoFiles,
            toM4a = toM4a,
            audioUri = audioUri,
            photoUri = ::uriOf,
            makeCard = { withRecording -> given += withRecording; null }
        )

        share(recording, toM4a = { m4a }, audioUri = ::uriOf) // .m4a 사본을 붙인다
        share(recording, toM4a = { null }, audioUri = ::uriOf) // 사본을 못 만들어도 원래 녹음을 붙인다
        share(recording, toM4a = { m4a }, audioUri = { throw IllegalArgumentException("시험") }) // 녹음을 붙이지 못한다
        share(null, toM4a = { m4a }, audioUri = ::uriOf) // 녹음 파일을 찾지 못한다

        assertEquals(listOf(true, true, false, false), given)
    }

    @Test
    fun `녹음을 붙이지 못해도 카드는 붙고 녹음을 붙이지 못했다는 알림은 그대로다`() {
        val prepared = ShareHelper.prepareShare(
            session = session(),
            recording = recording,
            photos = emptyList(),
            toM4a = { m4a },
            audioUri = { throw IllegalArgumentException("시험") },
            photoUri = ::uriOf,
            makeCard = { cardFile }
        )

        assertEquals(Intent.ACTION_SEND, prepared.intent.action)
        assertEquals("image/png", prepared.intent.type)
        assertEquals(uriOf(cardFile), IntentCompat.getParcelableExtra(prepared.intent, Intent.EXTRA_STREAM, Uri::class.java))
        assertFalse(prepared.intent.getStringExtra(Intent.EXTRA_TEXT)!!.contains("녹음"))
        assertTrue(prepared.recordingDropped)
    }

    private fun uriOf(file: File): Uri = Uri.parse("content://com.syntaxerror.readingstamp.fileprovider/test/${file.name}")

    private fun session(audioPath: String? = "reading_1.aac", durationSec: Int = 95) = ReadingSession(
        id = "session-1",
        childId = "child-1",
        date = "2026-12-07",
        category = ReadingCategory.NEWS,
        title = "Kids Times",
        audioPath = audioPath,
        durationSec = durationSec,
        photoPaths = listOf("photo_1.jpg", "photo_2.jpg"),
        extractedText = null,
        parentChecked = false,
        stickerType = StickerType.NONE,
        parentNote = null,
        checkedAt = null,
        selfRating = 0,
        createdAt = 1_000L,
        updatedAt = 1_000L
    )

    private fun clipUris(intent: Intent): List<Uri>? =
        intent.clipData?.let { clip -> (0 until clip.itemCount).map { clip.getItemAt(it).uri } }
}
