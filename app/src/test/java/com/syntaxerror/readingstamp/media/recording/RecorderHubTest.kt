package com.syntaxerror.readingstamp.media.recording

import android.Manifest
import android.media.AudioManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 녹음 허브 시험. 허브가 녹음 묶음을 열고·저장하고·버리는 길과, 허브가 띄운 녹음 서비스가 허브에 알리는 길을 본다.
 * 마이크는 쓰지 않는다(미리 써 둔 ADTS 조각만 쓴다).
 *
 * 저장은 두 단계다. [RecorderHub.commit]이 녹음을 녹음 보관 폴더에 두고 그 이름을 녹음 묶음에 적으면, 화면이 기록 행을 만들고,
 * 그다음 [RecorderHub.completeCommit]이 묶음을 지운다. 그래서 어느 틈에 앱이 죽어도 녹음은 묶음이나 기록 어느 한쪽이 가리킨다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = RecorderTestApp::class)
class RecorderHubTest {

    private lateinit var app: RecorderTestApp
    private lateinit var takes: TakeStore
    private lateinit var audioDir: File
    private lateinit var hub: RecorderHub

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        takes = TakeStore(File(app.filesDir, "takes"))
        audioDir = File(app.filesDir, "audio")
    }

    @After
    fun tearDown() {
        File(app.filesDir, "takes").deleteRecursively()
        audioDir.deleteRecursively()
    }

    /** 앱이 켜질 때처럼 허브를 만든다. [liveAudio]는 지워지지 않은 녹음 판(기록)이 가리키는 녹음 파일 이름이다. */
    private fun startHub(liveAudio: Set<String> = emptySet()) {
        hub = RecorderHub(app, takes, liveAudioNames = { liveAudio })
        app.recorder = hub
    }

    @Test
    fun `10분을 채운 녹음을 이어서 하면 미리 듣기로 열려 저장할 수 있다`() {
        startHub()
        // 앱이 죽기 전에 이미 10분을 녹음한 다시 녹음 묶음. 25 900프레임 × 1024 / 44.1kHz ≈ 601초.
        val take = takes.create(TakePurpose.RERECORD, "session-9", TakeDraft(title = "긴 책"))
        val (_, segment) = takes.newSegment(take)!!
        segment.writeBytes(adtsFrames(25_900, payload = 0))

        // [이어서 하기]: 허브가 녹음 서비스를 띄우고, 서비스는 더 녹음하지 않고 미리 듣기로 간다.
        hub.resumeRecovered(take.id)
        val intent = eventually { shadowOf(app).nextStartedService }
        assertEquals(RecordingService.ACTION_START, intent.action)
        Robolectric.buildService(RecordingService::class.java, intent).create().startCommand(0, 1)

        val state = eventuallyOnMain { hub.state.value.takeIf { it.phase == RecordingPhase.STOPPED } }
        // 어떤 녹음인지 알아야 저장·버리기를 할 수 있다.
        assertEquals(take.id, state.takeId)
        assertEquals(TakePurpose.RERECORD, state.purpose)
        assertEquals("session-9", state.sessionId)
        assertTrue(state.limitReached)
        assertEquals(25_900, AdtsAudio.scan(state.previewFile!!).frames)

        val saved = runBlocking { hub.commit(take.id) }
        assertNotNull(saved)
    }

    @Test
    fun `저장하면 기록을 만든 뒤에야 녹음 묶음을 지운다`() {
        startHub()
        val take = openStopped()
        val preview = hub.state.value.previewFile!!

        val saved = runBlocking { hub.commit(take.id) }!!

        // 기록을 만들기 전: 녹음은 녹음 보관 폴더에 있고, 묶음은 그 이름을 적은 채 멈춘 상태로 남아 있다.
        val placed = File(audioDir, saved.fileName)
        assertArrayEquals(preview.readBytes(), placed.readBytes())
        assertEquals(placed.length(), saved.sizeBytes)
        assertEquals(sha256Hex(placed.readBytes()), saved.sha256)
        assertEquals(200 * 1024 / 44_100, saved.durationSec)
        assertEquals(saved.fileName, takes.load(take.id)?.committedAudio)
        assertEquals(RecordingPhase.STOPPED, hub.state.value.phase)

        // 화면이 기록을 만들었다.
        hub.completeCommit(take.id)

        assertEquals(RecordingUiState(), hub.state.value)
        eventually { takes.dirOf(take.id).exists().not().takeIf { it } }
        // 기록이 가리키는 녹음은 남는다.
        assertTrue(placed.exists())
    }

    @Test
    fun `기록을 만들지 못하면 녹음 묶음이 멈춘 채 남아 같은 녹음으로 다시 저장한다`() {
        startHub()
        val take = openStopped()

        val first = runBlocking { hub.commit(take.id) }!!
        // 기록 만들기가 실패했다(completeCommit을 부르지 않았다). 아이는 [저장하기]를 다시 누를 수 있다.
        assertEquals(RecordingPhase.STOPPED, hub.state.value.phase)
        assertEquals(take.id, hub.state.value.takeId)
        assertTrue(takes.dirOf(take.id).isDirectory)

        val second = runBlocking { hub.commit(take.id) }

        // 같은 녹음 파일로 다시 저장한다. 녹음을 두 번 두지 않는다.
        assertEquals(first, second)
        assertEquals(listOf(first.fileName), audioDir.list()!!.toList())

        hub.completeCommit(take.id)
        eventually { takes.dirOf(take.id).exists().not().takeIf { it } }
        assertTrue(File(audioDir, first.fileName).exists())
    }

    @Test
    fun `기록까지 만들고 묶음을 지우기 전에 앱이 죽었으면 묻지 않고 지운다`() {
        // 앱이 죽기 전: 두 묶음 모두 녹음을 녹음 보관 폴더에 두었다. saved는 기록까지 만들었고, unsaved는 기록을 못 만들었다.
        val saved = committedOnDisk("reading_saved.aac")
        val unsaved = committedOnDisk("reading_unsaved.aac")

        // 앱을 다시 켰다. 기록이 가리키는 녹음은 reading_saved.aac뿐이다.
        startHub(liveAudio = setOf("reading_saved.aac"))
        val offered = runBlocking { withTimeout(5_000) { hub.recoverable.first { it.isNotEmpty() } } }

        // 이미 저장된 묶음은 다시 묻지 않는다(같은 기록이 두 번 생기지 않게). 기록을 못 만든 묶음은 다시 묻는다.
        assertEquals(listOf(unsaved.id), offered.map { it.id })
        assertFalse(takes.dirOf(saved.id).exists())
        // 기록이 가리키는 녹음 파일은 남는다.
        assertTrue(File(audioDir, "reading_saved.aac").exists())
        assertTrue(File(audioDir, "reading_unsaved.aac").exists())
    }

    @Test
    fun `다른 녹음의 id로는 버리지도 저장하지도 않는다`() {
        startHub()
        val take = openStopped()

        // 다른 화면이 자기 녹음이라 여기고 부른 경우. 허브가 쥔 녹음은 그 화면의 녹음이 아니다.
        hub.discard("another-take")
        assertNull(runBlocking { hub.commit("another-take") })

        assertEquals(RecordingPhase.STOPPED, hub.state.value.phase)
        assertEquals(take.id, hub.state.value.takeId)
        assertTrue(takes.dirOf(take.id).isDirectory)
        assertNull(takes.load(take.id)?.committedAudio)

        // 자기 녹음의 id로는 버린다.
        hub.discard(take.id)

        assertEquals(RecordingUiState(), hub.state.value)
        eventually { takes.dirOf(take.id).exists().not().takeIf { it } }
    }

    @Test
    fun `녹음이 있거나 기다리는 일이 있으면 새 녹음을 받지 않았다고 알린다`() {
        startHub()
        val take = openStopped()

        // 미리 듣는 녹음이 있다. 새 녹음은 받지 않는다(화면은 이 답으로 '이 화면이 시작한 녹음'을 정한다).
        assertFalse(hub.start(TakePurpose.NEW_SESSION, null, TakeDraft(title = "다른 책")))
        assertEquals(take.id, hub.state.value.takeId)

        hub.discard(take.id)
        eventually { takes.dirOf(take.id).exists().not().takeIf { it } }

        // 녹음이 없으면 받는다. 받은 뒤 시작을 기다리는 동안은 또 받지 않는다.
        assertTrue(hub.start(TakePurpose.NEW_SESSION, null, TakeDraft(title = "Kids Times")))
        assertFalse(hub.start(TakePurpose.NEW_SESSION, null, TakeDraft(title = "Kids Times")))
        // 받은 시작은 서비스를 하나만 띄운다. 일꾼이 띄우기를 마칠 때까지 기다린다(다음 시험으로 새지 않게).
        assertEquals(RecordingService.ACTION_START, eventually { shadowOf(app).nextStartedService }.action)
    }

    @Test
    fun `녹음 중일 때만 원어민 읽기 전에 일시정지를 부탁한다`() {
        startHub()
        hub.dispatch(RecordingEvent.Started("take-1", TakePurpose.NEW_SESSION, sessionId = null, baseMs = 0L))
        shadowOf(app).clearStartedServices()

        assertTrue(hub.pauseIfRecording())
        assertEquals(RecordingService.ACTION_PAUSE, shadowOf(app).nextStartedService?.action)

        // 이미 멈췄거나 녹음이 없으면 아무것도 보내지 않는다.
        hub.dispatch(RecordingEvent.Paused)
        assertFalse(hub.pauseIfRecording())
        hub.dispatch(RecordingEvent.Cleared)
        assertFalse(hub.pauseIfRecording())
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test
    fun `통화 중에 녹음을 시작하면 녹음기를 켜지 않고 일시정지로 두고 까닭을 보인다`() {
        startHub()
        assertTrue(hub.start(TakePurpose.NEW_SESSION, null, TakeDraft(title = "Kids Times")))
        val intent = eventually { shadowOf(app).nextStartedService }
        val controller = Robolectric.buildService(RecordingService::class.java, intent).create()
        val service = controller.get()
        val audio = shadowOf(service.getSystemService(AudioManager::class.java))
        // 통화 중이라 오디오 포커스를 받지 못한다(API 26-28에서는 이대로 녹음하면 통화 소리가 녹음된다).
        audio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)

        controller.startCommand(0, 1)

        val held = eventuallyOnMain { hub.state.value.takeIf { it.phase == RecordingPhase.PAUSED } }
        assertEquals(InterruptReason.FOCUS_LOSS, held.interrupted)
        val takeId = held.takeId!!
        assertEquals(emptyList<String>(), takes.load(takeId)?.segments)

        // 통화가 끝나기 전에 [이어서]를 눌렀다. 녹음은 이어지지 않고 안내가 남는다.
        service.onStartCommand(RecordingService.intent(app, RecordingService.ACTION_RESUME), 0, 2)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(RecordingPhase.PAUSED, hub.state.value.phase)
        assertEquals(InterruptReason.FOCUS_LOSS, hub.state.value.interrupted)
        assertEquals(emptyList<String>(), takes.load(takeId)?.segments)

        // 통화가 끝나 포커스를 받으면 [이어서]로 새 조각을 열어 녹음한다.
        audio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        service.onStartCommand(RecordingService.intent(app, RecordingService.ACTION_RESUME), 0, 3)
        val resumed = eventuallyOnMain { hub.state.value.takeIf { it.phase == RecordingPhase.RECORDING } }
        assertNull(resumed.interrupted)
        assertEquals(1, takes.load(takeId)?.segments?.size)

        service.onStartCommand(RecordingService.intent(app, RecordingService.ACTION_DISCARD, takeId), 0, 4)
        eventuallyOnMain { hub.state.value.takeIf { it.phase == RecordingPhase.IDLE } }
    }

    @Test
    fun `녹음기를 만들다 던져도 허브가 기다림에 묶이지 않는다`() {
        startHub()
        // 앱이 죽기 전에 녹음한 소리가 있는 묶음. [이어서 하기]를 누른다.
        val take = takes.create(TakePurpose.NEW_SESSION, null, TakeDraft(title = "Kids Times"))
        val (_, segment) = takes.newSegment(take)!!
        segment.writeBytes(adtsFrames(200))
        hub.resumeRecovered(take.id)
        val intent = eventually { shadowOf(app).nextStartedService }
        val controller = Robolectric.buildService(RecordingService::class.java, intent).create()
        // 기기 녹음기가 다른 앱에 묶여 있어 만들자마자 던진다.
        controller.get().newRecorder = { throw IllegalStateException("녹음기를 만들 수 없다(시험)") }

        controller.startCommand(0, 1)

        // 시작하지 못했다고 알리고, 앞 조각의 소리는 '저장 안 된 녹음'으로 다시 묻는다.
        val failed = eventuallyOnMain { hub.state.value.takeIf { it.error != null } }
        assertEquals(RecorderHub.MESSAGE_START_FAILED, failed.error)
        val offered = eventuallyOnMain { hub.recoverable.value.takeIf { it.isNotEmpty() } }
        assertEquals(listOf(take.id), offered.map { it.id })
    }

    /** 200프레임을 녹음한 새 기록 묶음을 디스크에 두고 허브로 열어(미리 듣기) 돌려준다. */
    private fun openStopped(): Take {
        val take = takes.create(TakePurpose.NEW_SESSION, null, TakeDraft(title = "Kids Times"))
        val (_, segment) = takes.newSegment(take)!!
        segment.writeBytes(adtsFrames(200))
        hub.openRecovered(take.id)
        runBlocking {
            withTimeout(5_000) { hub.state.first { it.phase == RecordingPhase.STOPPED && it.takeId == take.id } }
        }
        return take
    }

    /** 녹음을 마치고 녹음 보관 폴더에 [audioName]으로 둔 묶음(기록을 만들기 전 단계까지 한 것). */
    private fun committedOnDisk(audioName: String): Take {
        val take = takes.create(TakePurpose.NEW_SESSION, null, TakeDraft(title = audioName))
        val (withSegment, segment) = takes.newSegment(take)!!
        segment.writeBytes(adtsFrames(50))
        val merged = takes.finalize(withSegment)!!
        audioDir.mkdirs()
        merged.copyTo(File(audioDir, audioName))
        takes.update(take.id) { it.copy(committedAudio = audioName) }
        return take
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    // 다른 스레드(허브의 일꾼)가 끝내기를 기다린다.
    private fun <T : Any> eventually(timeoutMs: Long = 5_000, probe: () -> T?): T {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            probe()?.let { return it }
            if (System.currentTimeMillis() > deadline) throw AssertionError("${timeoutMs}ms 안에 되지 않았다")
            Thread.sleep(10)
        }
    }

    // 서비스는 메인 스레드에서 일하고 디스크 일은 IO에서 한 뒤 메인으로 돌아온다. 메인 루퍼를 돌리며 기다린다.
    private fun <T : Any> eventuallyOnMain(timeoutMs: Long = 10_000, probe: () -> T?): T =
        eventually(timeoutMs) {
            shadowOf(Looper.getMainLooper()).idle()
            probe()
        }
}
